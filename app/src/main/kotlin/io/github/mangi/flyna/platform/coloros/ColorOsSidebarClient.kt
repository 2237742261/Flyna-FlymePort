package io.github.mangi.flyna.platform.coloros

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings
import android.util.Log
import android.view.Display
import io.github.mangi.flyna.framework.PinCommandReceiver
import io.github.mangi.flyna.window.MorePanelSession
import java.util.UUID
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** system_server 只持有一次交接；包查询、绑定和 Binder 发送均在有界工作队列执行。 */
@SuppressLint("PrivateApi")
internal class ColorOsSidebarClient(
    private val context: Context,
    private val handler: Handler,
    private val log: (Int, String, Throwable?) -> Unit,
) {
    enum class Outcome { Shown, Fallback, Abandoned }

    private val worker =
        ThreadPoolExecutor(
            1, 1, 10L, TimeUnit.SECONDS, ArrayBlockingQueue(4),
            { task -> Thread(task, "Flyna-Sidebar") },
            ThreadPoolExecutor.AbortPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }
    private val displayManager = context.getSystemService(DisplayManager::class.java)
    private var current: Request? = null
    private val reply = Messenger(Handler(handler.looper, ::receive))
    private var lastFailureAt = -5_000L

    /** 「管理」模式保活：由 system_server 绑定 Flyna 的 PinSessionService（静默拉起 App 并保活）。 */
    private var pinSessionConnection: ServiceConnection? = null
    private var pinSessionContext: Context? = null
    @Volatile private var sidebarUid: Int = -1

    val isPending: Boolean get() = current?.committed == false

    fun open(
        panelLeft: Boolean,
        panelRing: Int = SidebarProtocol.RING_OUTER,
        beforeOpen: () -> Boolean, onResult: (Outcome) -> Unit,
        onExitStarted: () -> Unit, onHideBackdrop: (() -> Unit) -> Unit, onClosed: () -> Unit,
    ): Boolean {
        if (current != null) return false
        val request =
            Request(
                MorePanelSession(UUID.randomUUID().toString(), SystemClock.uptimeMillis() + SidebarProtocol.PREPARE_TIMEOUT_MS),
                panelLeft,
                panelRing,
                beforeOpen, onResult, onExitStarted, onHideBackdrop, onClosed,
            )
        current = request
        try {
            request.watch()
            scheduleTimeout(request)
            execute(request) { prepareAndBind(request) }
        } catch (exception: RuntimeException) {
            logFailure("SIDEBAR_BIND_FAILED", exception)
            apply(request, request.session.cleaned(request.session.id))
        }
        return true
    }

    fun cancel() {
        val request = current ?: return
        if (request.committed) {
            if (request.closing) return
            request.closing = true
            request.session.deadline = SystemClock.uptimeMillis() + SidebarProtocol.CLEANUP_TIMEOUT_MS
            send(request, SidebarProtocol.CANCEL)
            scheduleTimeout(request)
            return
        }
        apply(request, request.session.cancel(allowFallback = false))
    }

    private fun prepareAndBind(request: Request) {
        val userId = ActivityManager::class.java.getMethod("getCurrentUser").invoke(null) as Int
        val user = UserHandle::class.java.getMethod("of", Int::class.javaPrimitiveType).invoke(null, userId) as UserHandle
        val userContext =
            Context::class.java.getMethod("createContextAsUser", UserHandle::class.java, Int::class.javaPrimitiveType)
                .invoke(context, user, 0) as Context
        request.userContext = userContext
        val uid = ColorOsSidebarTarget.supportedUid(userContext)
        if (userContext.getSystemService(UserManager::class.java)?.isUserForeground != true) {
            handler.post { apply(request, request.session.abort(request.session.id)) }
            return
        }
        if (uid == null) {
            handler.post { apply(request, request.session.cleaned(request.session.id)) }
            return
        }
        request.targetUid = uid
        sidebarUid = uid
        if (!request.active.get() || SystemClock.uptimeMillis() >= request.session.deadline) return
        if (Settings.Secure.getInt(userContext.contentResolver, "edge_panel_toggle", -1) == 1) {
            // 系统侧边栏开启时优先同步常驻端握手，关闭或不可用时直接绑定 UI 服务。
            try {
                userContext.contentResolver.acquireUnstableContentProviderClient(ColorOsSidebarTarget.PROVIDER_AUTHORITY)
                    ?.use { it.call(ColorOsSidebarTarget.PREPARE_METHOD, null, null) }
            } catch (_: RuntimeException) {
            }
        }
        if (!request.active.get() || SystemClock.uptimeMillis() >= request.session.deadline) return
        val intent = Intent(ColorOsSidebarTarget.BIND_ACTION).setComponent(COMPONENT).setIdentifier(request.session.id)
        val bound = userContext.bindService(intent, Context.BIND_AUTO_CREATE, { task -> handler.post(task) }, request.connection)
        request.bound.set(bound)
        handler.post {
            if (!request.active.get()) unbind(request)
            else if (!bound) apply(request, request.session.cleaned(request.session.id))
        }
    }

    private fun receive(message: Message): Boolean {
        val what = message.what
        if (what == SidebarProtocol.PIN_SESSION_START || what == SidebarProtocol.PIN_SESSION_END) {
            val expectedUid = current?.targetUid ?: sidebarUid
            if (expectedUid < 0 ||
                !SidebarProtocol.isTrustedPeer(message.sendingUid, expectedUid, message.arg1)
            ) return true
            if (what == SidebarProtocol.PIN_SESSION_START) startPinSession() else stopPinSession()
            return true
        }
        val request = current ?: return true
        if (!SidebarProtocol.isTrustedPeer(message.sendingUid, request.targetUid, message.arg1)) return true
        try {
            val id = message.peekData()?.getString(SidebarProtocol.REQUEST_ID) ?: return true
            if (id == request.session.id && message.what == SidebarProtocol.EXIT_STARTED) {
                request.onExitStarted?.invoke()
                return true
            }
            if (request.committed && id == request.session.id && message.what == SidebarProtocol.HIDE_BACKDROP) {
                request.onHideBackdrop?.invoke {
                    if (current === request && !request.closing) send(request, SidebarProtocol.BACKDROP_HIDDEN)
                }
                return true
            }
            if (request.committed && id == request.session.id &&
                message.what in setOf(SidebarProtocol.CLEANED, SidebarProtocol.ABORTED)
            ) {
                finish(request, Outcome.Abandoned)
                return true
            }
            val now = SystemClock.uptimeMillis()
            val effect =
                when (message.what) {
                    SidebarProtocol.READY -> request.session.ready(id, now, now + SidebarProtocol.OPEN_TIMEOUT_MS)
                    SidebarProtocol.SHOWN -> request.session.shown(id, now)
                    SidebarProtocol.COMMITTED -> request.session.committed(id)
                    SidebarProtocol.CLEANED -> request.session.cleaned(id)
                    SidebarProtocol.ABORTED -> request.session.abort(id)
                    else -> MorePanelSession.Effect.None
                }
            apply(request, effect)
        } catch (exception: RuntimeException) {
            logFailure("SIDEBAR_REPLY_INVALID", exception)
            apply(request, request.session.cancel(allowFallback = true))
        }
        return true
    }

    private fun apply(request: Request, effect: MorePanelSession.Effect) {
        if (current !== request) return
        when (effect) {
            MorePanelSession.Effect.None -> Unit
            MorePanelSession.Effect.Open -> {
                if (request.beforeOpen?.invoke() == true) {
                    send(request, SidebarProtocol.OPEN)
                    scheduleTimeout(request)
                } else {
                    apply(request, request.session.cancel(allowFallback = false))
                }
            }
            MorePanelSession.Effect.Confirm -> send(request, SidebarProtocol.CONFIRM)
            MorePanelSession.Effect.Cancel -> {
                send(request, SidebarProtocol.CANCEL)
                request.session.deadline = SystemClock.uptimeMillis() + SidebarProtocol.CLEANUP_TIMEOUT_MS
                scheduleTimeout(request)
            }
            MorePanelSession.Effect.Fallback -> finish(request, Outcome.Fallback)
            MorePanelSession.Effect.Shown -> {
                // 窗口存活期间保留服务绑定，避免原生常驻端 stopService 后 UIService 被销毁。
                request.committed = true
                handler.removeCallbacks(request.timeout)
                val result = request.onResult
                request.beforeOpen = null
                request.onResult = null
                cleanup("SIDEBAR_RESULT_HANDLING_FAILED") { result?.invoke(Outcome.Shown) }
            }
            MorePanelSession.Effect.Abandon -> finish(request, Outcome.Abandoned)
        }
    }

    private fun send(request: Request, what: Int) {
        val remote = request.remote ?: return
        val deadline = request.session.deadline
        execute(request) {
            if (request.active.get()) {
                remote.send(
                    SidebarProtocol.message(
                        what,
                        request.session.id,
                        deadline,
                        request.targetUid,
                        reply,
                        panelLeft = request.panelLeft,
                        panelRing = request.panelRing,
                    ),
                )
            }
        }
    }

    private fun scheduleTimeout(request: Request) {
        handler.removeCallbacks(request.timeout)
        handler.postAtTime(request.timeout, request.session.deadline)
    }

    private fun execute(request: Request, block: () -> Unit) {
        try {
            worker.execute {
                if (!request.active.get()) return@execute
                try {
                    block()
                } catch (exception: ReflectiveOperationException) {
                    if (exception is InvocationTargetException && exception.cause is Error) throw exception.cause as Error
                    transportFailure(request, exception)
                } catch (exception: RemoteException) {
                    transportFailure(request, exception)
                } catch (exception: RuntimeException) {
                    transportFailure(request, exception)
                }
            }
        } catch (exception: RejectedExecutionException) {
            transportFailure(request, exception)
        }
    }

    private fun transportFailure(request: Request, exception: Exception) {
        handler.post {
            if (current !== request) return@post
            logFailure("SIDEBAR_TRANSPORT_FAILED", exception)
            if (request.committed) finish(request, Outcome.Abandoned)
            else apply(request, request.session.cancel(allowFallback = true))
        }
    }

    private fun startPinSession() {
        if (pinSessionConnection != null) return
        val userContext = current?.userContext ?: runCatching {
            val userId = ActivityManager::class.java.getMethod("getCurrentUser").invoke(null) as Int
            val user = UserHandle::class.java.getMethod("of", Int::class.javaPrimitiveType)
                .invoke(null, userId) as UserHandle
            Context::class.java.getMethod(
                "createContextAsUser", UserHandle::class.java, Int::class.javaPrimitiveType,
            ).invoke(context, user, 0) as Context
        }.getOrNull()
        if (userContext == null) {
            log(Log.WARN, "PIN_SESSION_NO_USER_CONTEXT", null)
            return
        }
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                log(Log.INFO, "PIN_SESSION_CONNECTED", null)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                if (pinSessionConnection === this) {
                    pinSessionConnection = null
                    pinSessionContext = null
                }
                log(Log.WARN, "PIN_SESSION_DISCONNECTED", null)
            }

            override fun onBindingDied(name: ComponentName?) {
                if (pinSessionConnection === this) stopPinSession()
                log(Log.WARN, "PIN_SESSION_BINDING_DIED", null)
            }

            override fun onNullBinding(name: ComponentName?) {
                if (pinSessionConnection === this) stopPinSession()
                log(Log.WARN, "PIN_SESSION_NULL_BINDING", null)
            }
        }
        val intent = Intent().setComponent(
            ComponentName(PIN_SESSION_PACKAGE, PIN_SESSION_SERVICE_CLASS),
        )
        val bound = try {
            userContext.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        } catch (exception: RuntimeException) {
            log(Log.WARN, "PIN_SESSION_BIND_FAILED", exception)
            false
        }
        if (bound) {
            pinSessionConnection = connection
            pinSessionContext = userContext
            log(Log.INFO, "PIN_SESSION_BIND", null)
        } else {
            log(Log.WARN, "PIN_SESSION_BIND_REFUSED", null)
        }
        // 兜底：绑定之外再发一次显式唤醒广播（system UID 发送不受后台广播限制）。
        try {
            val wake = Intent(PinCommandReceiver.ACTION_PIN_WAKE)
                .setComponent(ComponentName(PIN_SESSION_PACKAGE, PinCommandReceiver.COMPONENT_CLASS))
                .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND)
            userContext.sendBroadcast(wake)
        } catch (exception: RuntimeException) {
            log(Log.WARN, "PIN_SESSION_WAKE_SEND_FAILED", exception)
        }
    }

    private fun stopPinSession() {
        val connection = pinSessionConnection ?: return
        val userContext = pinSessionContext
        pinSessionConnection = null
        pinSessionContext = null
        try {
            userContext?.unbindService(connection)
        } catch (exception: RuntimeException) {
            log(Log.WARN, "PIN_SESSION_UNBIND_FAILED", exception)
        }
        log(Log.INFO, "PIN_SESSION_RELEASE", null)
    }

    private fun finish(request: Request, outcome: Outcome) {
        if (current !== request) return
        current = null
        request.active.set(false)
        stopPinSession()
        val onResult = request.onResult
        val onClosed = request.onClosed.takeIf { request.committed }
        request.beforeOpen = null
        request.onResult = null
        request.onClosed = null
        request.onExitStarted = null
        request.onHideBackdrop = null
        handler.removeCallbacks(request.timeout)
        request.stopWatching()
        cleanup("SIDEBAR_DEATH_LISTENER_REMOVE_FAILED") {
            request.remote?.binder?.unlinkToDeath(request.death, 0)
        }
        request.remote = null
        unbind(request)
        cleanup("SIDEBAR_RESULT_HANDLING_FAILED") { onResult?.invoke(outcome) }
        cleanup("SIDEBAR_CLOSE_HANDLING_FAILED") { onClosed?.invoke() }
    }

    private fun unbind(request: Request) {
        val userContext = request.userContext ?: return
        if (!request.bound.compareAndSet(true, false)) return
        try {
            worker.execute {
                try {
                    userContext.unbindService(request.connection)
                } catch (exception: RuntimeException) {
                    handler.post { logFailure("SIDEBAR_UNBIND_FAILED", exception) }
                }
            }
        } catch (exception: RejectedExecutionException) {
            // 队列满时仍需释放已建立的连接；此处没有等待远端 Binder 返回结果。
            cleanup("SIDEBAR_UNBIND_FAILED") { userContext.unbindService(request.connection) }
            logFailure("SIDEBAR_UNBIND_QUEUE_FULL", exception)
        }
    }

    private fun cleanup(code: String, action: () -> Unit) {
        try {
            action()
        } catch (exception: RuntimeException) {
            logFailure(code, exception)
        }
    }

    private fun logFailure(code: String, exception: Exception? = null) {
        val now = SystemClock.uptimeMillis()
        if (now - lastFailureAt >= 5_000L) {
            lastFailureAt = now
            log(Log.WARN, code, exception)
        }
    }

    private inner class Request(
        val session: MorePanelSession,
        val panelLeft: Boolean,
        val panelRing: Int,
        var beforeOpen: (() -> Boolean)?,
        var onResult: ((Outcome) -> Unit)?,
        var onExitStarted: (() -> Unit)?,
        var onHideBackdrop: ((() -> Unit) -> Unit)?,
        var onClosed: (() -> Unit)?,
    ) : ComponentCallbacks, DisplayManager.DisplayListener {
        val active = AtomicBoolean(true)
        val bound = AtomicBoolean(false)
        @Volatile var userContext: Context? = null
        @Volatile var targetUid = -1
        var remote: Messenger? = null
        var committed = false
        var closing = false
        private var receiverRegistered = false
        private var componentsRegistered = false
        private var displayRegistered = false
        private val rotation = displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.rotation
        val timeout = Runnable {
            if (current === this) {
                if (committed) {
                    logFailure("SIDEBAR_CLEANUP_TIMEOUT")
                    finish(this, Outcome.Abandoned)
                    return@Runnable
                }
                logFailure(
                    when (session.phase) {
                        MorePanelSession.Phase.Preparing -> "SIDEBAR_PREPARE_TIMEOUT"
                        MorePanelSession.Phase.Cancelling -> "SIDEBAR_CLEANUP_TIMEOUT"
                        else -> "SIDEBAR_OPEN_TIMEOUT"
                    },
                )
                apply(this, session.timeout())
            }
        }
        val death = IBinder.DeathRecipient {
            handler.post {
                // Messenger Binder 随侧边栏进程死亡，原进程的窗口也由系统回收。
                if (current === this) {
                    if (committed) finish(this, Outcome.Abandoned)
                    else apply(this, session.cleaned(session.id))
                }
            }
        }
        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) = invalidate()
        }
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (current !== this@Request) return
                if (name != COMPONENT) {
                    apply(this@Request, session.cleaned(session.id))
                    return
                }
                execute(this@Request) {
                    if (service.interfaceDescriptor != SidebarProtocol.DESCRIPTOR) {
                        handler.post { apply(this@Request, session.cleaned(session.id)) }
                        return@execute
                    }
                    service.linkToDeath(death, 0)
                    handler.post {
                        if (current !== this@Request) {
                            service.unlinkToDeath(death, 0)
                        } else {
                            remote = Messenger(service)
                            send(this@Request, SidebarProtocol.PREPARE)
                        }
                    }
                }
            }

            override fun onServiceDisconnected(name: ComponentName) {
                if (current === this@Request) {
                    if (committed) finish(this@Request, Outcome.Abandoned)
                    else apply(this@Request, session.cancel(allowFallback = true))
                }
            }

            override fun onBindingDied(name: ComponentName) {
                if (current === this@Request) {
                    if (committed) finish(this@Request, Outcome.Abandoned)
                    else apply(this@Request, session.cancel(allowFallback = true))
                }
            }

            override fun onNullBinding(name: ComponentName) {
                if (current === this@Request) apply(this@Request, session.cleaned(session.id))
            }
        }

        fun watch() {
            context.registerReceiver(
                receiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(SidebarProtocol.ACTION_USER_SWITCHED)
                },
                Context.RECEIVER_NOT_EXPORTED,
            )
            receiverRegistered = true
            context.registerComponentCallbacks(this)
            componentsRegistered = true
            displayManager.registerDisplayListener(this, handler)
            displayRegistered = true
        }

        fun stopWatching() {
            if (receiverRegistered) {
                receiverRegistered = false
                cleanup("SIDEBAR_RECEIVER_REMOVE_FAILED") { context.unregisterReceiver(receiver) }
            }
            if (componentsRegistered) {
                componentsRegistered = false
                cleanup("SIDEBAR_CONFIGURATION_LISTENER_REMOVE_FAILED") { context.unregisterComponentCallbacks(this) }
            }
            if (displayRegistered) {
                displayRegistered = false
                cleanup("SIDEBAR_DISPLAY_LISTENER_REMOVE_FAILED") { displayManager.unregisterDisplayListener(this) }
            }
        }

        private fun invalidate() {
            if (current === this) cancel()
        }

        override fun onConfigurationChanged(newConfig: Configuration) = invalidate()
        @Suppress("OVERRIDE_DEPRECATION")
        override fun onLowMemory() = Unit
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) invalidate()
        }
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY && displayManager.getDisplay(displayId)?.rotation != rotation) invalidate()
        }
    }

    private companion object {
        val COMPONENT = ComponentName(ColorOsSidebarTarget.PACKAGE_NAME, ColorOsSidebarTarget.SERVICE_CLASS)
        const val PIN_SESSION_PACKAGE = "io.github.mangi.flyna"
        const val PIN_SESSION_SERVICE_CLASS = "io.github.mangi.flyna.framework.PinSessionService"
    }
}
