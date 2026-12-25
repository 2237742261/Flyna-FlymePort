package io.github.mangi.flyna.platform.coloros


import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.config.ModuleSettingsSnapshot
import io.github.mangi.flyna.config.PinnedTarget
import io.github.mangi.flyna.config.PinnedTargetCodec
import io.github.mangi.flyna.gesture.CornerSide
import io.github.mangi.flyna.platform.DisplayCornerGeometry
import io.github.mangi.flyna.hook.ModuleEnvironmentState
import io.github.mangi.flyna.hook.ProcessConfiguration
import io.github.mangi.flyna.window.CornerRadialOverlayView
import java.lang.reflect.Proxy
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** 系统层接手角落手势前留给 SystemUI 跨进程会话的抢占窗口。 */
private const val SYSTEM_CORNER_HANDOFF_DELAY_MS = 100L

/** system_server 负责菜单、目录与启动；输入识别和抢占由 SystemUI 单独持有。 */
internal class ColorOsFreeformCoordinator(
    private val controller: Any,
    private val classLoader: ClassLoader,
    private val configuration: ProcessConfiguration,
    private val environmentState: ModuleEnvironmentState,
    private val logger: (priority: Int, code: String, throwable: Throwable?) -> Unit,
) : CornerRadialOverlayView.Listener {
    private val context = readField(controller, "mContext") as Context
    private val handler = Handler(Looper.getMainLooper())
    private val catalogExecutor =
        ThreadPoolExecutor(
            1,
            1,
            0L,
            TimeUnit.MILLISECONDS,
            ArrayBlockingQueue<Runnable>(1),
            { task -> Thread(task, CATALOG_THREAD_NAME) },
            ThreadPoolExecutor.DiscardOldestPolicy(),
        )
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val launcher = ColorOsFreeformLauncher(context)
    private val windowGestures =
        ColorOsWindowGestures(context, controller, configuration, handler, logger)
    private val keepAwakeDimWatcher = KeepAwakeDimWatcher(context, configuration, logger)
    private val sidebar = ColorOsSidebarClient(context, handler, logger)
    private val appCatalog =
        ColorOsAppCatalog(context, catalogExecutor, logger) { snapshot ->
            handler.post {
                // 后台任务完成时配置可能已再次变化，旧结果不得覆盖新外观。
                if (snapshot.matches(lastSettings)) {
                    catalogSnapshot = snapshot
                    overlay?.updateRadialAppearance(snapshot)
                }
            }
        }
    @Volatile private var sidebarEntryCount = 0
    private var sidebarCatalogRetryCount = 0

    /**
     * 开机后智能侧边栏往往比 system_server 起得晚，模块自己拉目录会连续失败；
     * 以前只能靠用户打开一次 Flyna 请求目录来“点火”。这里按固定间隔补齐，
     * 成功后由 onCatalog 回调停掉。
     */
    private val sidebarCatalogHeal: Runnable =
        object : Runnable {
            override fun run() {
                if (!inputEnabled) return
                val hasSidebarPin =
                    (lastSettings.pinnedTargets + lastSettings.innerPinnedTargets).any { it is PinnedTarget.Sidebar }
                if (!hasSidebarPin || sidebarEntryCount > 0) return
                if (sidebarCatalogRetryCount >= MAX_SIDEBAR_CATALOG_RETRIES) return
                sidebarCatalogRetryCount++
                logger(Log.DEBUG, "SIDEBAR_CATALOG_HEAL attempt=$sidebarCatalogRetryCount", null)
                entryCatalog.refresh()
                handler.postDelayed(this, SIDEBAR_CATALOG_HEAL_INTERVAL_MS)
            }
        }

    private val entryCatalog: ColorOsEntryCatalogBroker = ColorOsEntryCatalogBroker(context, handler, logger) { entries ->
        // 空目录只可能是“侧边栏暂时不可用”，不代表用户删光了钉住的条目：
        // 此时保留上一次成功的目录，否则轮盘里的工具图标会跟着一起消失。
        if (entries.isEmpty() && (lastSettings.pinnedTargets + lastSettings.innerPinnedTargets)
                .any { it is PinnedTarget.Sidebar }
        ) {
            logger(Log.DEBUG, "SIDEBAR_ENTRIES_EMPTY_KEPT", null)
        } else {
            logger(Log.DEBUG, "SIDEBAR_ENTRIES_UPDATED count=${entries.size}", null)
            sidebarEntryCount = entries.size
            sidebarCatalogRetryCount = 0
            handler.removeCallbacks(sidebarCatalogHeal)
            appCatalog.updateSidebarEntries(entries, lastSettings)
        }
    }
    private var entryLaunchGeneration = 0L
    private val packageReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                entryCatalog.invalidate()
                if (lastSettings.enabled) {
                    appCatalog.refresh(lastSettings)
                    if (lastSettings.pinnedTargets.any { it is PinnedTarget.Sidebar }) entryCatalog.refresh()
                }
            }
        }
    private val pinnedTargetsReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != ModulePreferences.ACTION_PINNED_TARGETS_CHANGED ||
                    sentFromUid != moduleUid()
                ) return
                val encoded = intent.getStringExtra(ModulePreferences.EXTRA_PINNED_TARGETS) ?: return
                val targets = PinnedTargetCodec.decodeList(
                    encoded,
                    ModulePreferences.MAX_OUTER_PINNED_STORED,
                )
                val innerEncoded = intent.getStringExtra(ModulePreferences.EXTRA_INNER_PINNED_TARGETS)
                val innerTargets = innerEncoded?.let {
                    PinnedTargetCodec.decodeList(it, ModulePreferences.MAX_INNER_PINNED_STORED)
                }
                configuration.override(
                    configuration.snapshot.copy(
                        enabled = intent.getBooleanExtra(
                            ModulePreferences.EXTRA_MODULE_ENABLED,
                            configuration.snapshot.enabled,
                        ),
                        pinsSaved = intent.getBooleanExtra(
                            ModulePreferences.EXTRA_PINS_SAVED,
                            configuration.snapshot.pinsSaved,
                        ),
                        pinnedTargets = targets,
                        innerPinsSaved = intent.getBooleanExtra(
                            ModulePreferences.EXTRA_INNER_PINS_SAVED,
                            configuration.snapshot.innerPinsSaved,
                        ),
                        innerPinnedTargets = innerTargets ?: configuration.snapshot.innerPinnedTargets,
                    ),
                )
            }
        }

    @Volatile
    private var catalogSnapshot = AppCatalogSnapshot()
    private var pointerListener: Any? = null
    @Volatile
    private var pointerRegistered = false
    private val windowGestureQueueLock = Any()
    private var pendingWindowGestureMove: MotionEvent? = null
    private var windowGestureMovePosted = false
    private var windowGestureStreamActive = false
    @Volatile
    private var pointerGeneration = 0L
    private var overlay: CornerRadialOverlayView? = null
    @Volatile private var morePanelActive = false
    private var panelGuardPosted = false
    private var launcherPackage: String? = null
    private var panelAnchorPackage: String? = null
    @Volatile private var panelSwipeArmed = false
    private var panelSwipeDownX = 0f
    private var panelSwipeDownY = 0f
    private var panelStatusPullArmed = false
    private var panelStatusPullDownX = 0f
    private var panelStatusPullDownY = 0f
    private val panelGuard =
        object : Runnable {
            override fun run() {
                if (!morePanelActive) {
                    panelGuardPosted = false
                    return
                }
                if (shouldCloseForHome()) {
                    closeMorePanelOnMain("MORE_PANEL_CLOSED_BY_HOME")
                    return
                }
                handler.postDelayed(this, PANEL_GUARD_INTERVAL_MS)
            }
        }
    private var lastSettings = ModuleSettingsSnapshot(enabled = false)
    private var inputEnabled = false
    private val inputEndpoint = ColorOsCornerInputEndpoint(
        context, handler, ::prepareCornerInput, ::handleCornerInput,
        cancel = { overlay?.cancelGesture() }, log = logger,
    )
    private var lastOverlayFailureLogAt = -OVERLAY_FAILURE_LOG_INTERVAL_MS

    fun start() {
        handler.post {
            // 每一步独立兜底：新增功能启动失败也不能打断呼出轮盘的主流程。
            safely("COORDINATOR_ENTRY_CATALOG_FAILED") { entryCatalog.start() }
            safely("COORDINATOR_INPUT_ENDPOINT_FAILED") { inputEndpoint.start() }
            safely("COORDINATOR_ENV_START_FAILED") { environmentState.start(context) }
            safely("COORDINATOR_ENV_OBSERVE_FAILED") {
                environmentState.observe { applySettings(configuration.snapshot) }
            }
            safely("COORDINATOR_PACKAGE_OBSERVER_FAILED") { registerPackageObserver() }
            safely("COORDINATOR_PINNED_OBSERVER_FAILED") { registerPinnedTargetsObserver() }
            safely("COORDINATOR_PANEL_OBSERVER_FAILED") { registerPanelScaleObserver() }
            safely("COORDINATOR_CONFIG_OBSERVE_FAILED") {
                configuration.observe { handler.post { applySettings(configuration.snapshot) } }
            }
            safely("COORDINATOR_KEEP_AWAKE_FAILED") { keepAwakeDimWatcher.start() }
            safely("COORDINATOR_OVERLAY_CLEANUP_FAILED") { removeLeakedOverlays() }
        }
        logger(Log.INFO, "SYSTEM_GESTURE_COORDINATOR_READY", null)
    }

    private inline fun safely(code: String, action: () -> Unit) {
        try {
            action()
        } catch (exception: RuntimeException) {
            logger(Log.WARN, code, exception)
        } catch (error: LinkageError) {
            logger(Log.WARN, code, error)
        }
    }

    private fun registerPackageObserver() {
        try {
            val filter =
                IntentFilter().apply {
                    addAction(Intent.ACTION_PACKAGE_ADDED)
                    addAction(Intent.ACTION_PACKAGE_CHANGED)
                    addAction(Intent.ACTION_PACKAGE_REMOVED)
                    addAction(Intent.ACTION_PACKAGE_REPLACED)
                    addDataScheme("package")
                }
            // Coordinator 与 system_server 同生命周期；热重载被拒绝，因此只注册一次。
            context.registerReceiver(packageReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "PACKAGE_OBSERVER_UNAVAILABLE", exception)
        }
    }

    /** 设置页的面板缩放滑块通过广播交给 system_server 写入 Settings.Global；面板进程只读该值。 */
    private val panelScaleReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                val percent = intent?.getIntExtra(ModulePreferences.EXTRA_PANEL_SCALE, -1) ?: return
                if (percent !in ModulePreferences.MIN_PANEL_SCALE..ModulePreferences.MAX_PANEL_SCALE) return
                try {
                    android.provider.Settings.Global.putInt(
                        context.contentResolver,
                        ModulePreferences.KEY_PANEL_SCALE,
                        percent,
                    )
                    logger(Log.INFO, "PANEL_SCALE_SET " + percent, null)
                } catch (exception: RuntimeException) {
                    logger(Log.WARN, "PANEL_SCALE_WRITE_FAILED", exception)
                }
            }
        }

    private fun registerPanelScaleObserver() {
        try {
            context.registerReceiver(
                panelScaleReceiver,
                IntentFilter(ModulePreferences.ACTION_PANEL_SCALE),
                Context.RECEIVER_EXPORTED,
            )
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "PANEL_SCALE_OBSERVER_UNAVAILABLE", exception)
        }
    }

    private fun registerPinnedTargetsObserver() {
        try {
            context.registerReceiver(
                pinnedTargetsReceiver,
                IntentFilter(ModulePreferences.ACTION_PINNED_TARGETS_CHANGED),
                Context.RECEIVER_EXPORTED,
            )
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "PINNED_TARGETS_OBSERVER_UNAVAILABLE", exception)
        }
    }

    private fun moduleUid(): Int = try {
        context.packageManager.getApplicationInfo(
            SidebarEntryProtocol.MODULE_PACKAGE,
            android.content.pm.PackageManager.ApplicationInfoFlags.of(0),
        ).uid
    } catch (_: RuntimeException) {
        -1
    }

    private fun applySettings(settings: ModuleSettingsSnapshot) {
        val selectionChanged =
            settings.pinsSaved != lastSettings.pinsSaved ||
                settings.pinnedTargets != lastSettings.pinnedTargets ||
                settings.innerPinsSaved != lastSettings.innerPinsSaved ||
                settings.innerPinnedTargets != lastSettings.innerPinnedTargets
        if (settings != lastSettings) inputEndpoint.invalidate()
        if (!settings.longPressMuteEffective) windowGestures.releaseAll()
        lastSettings = settings
        if (environmentState.isGestureAllowed(refreshKeyguard = true) && (settings.leftCornerEnabled || settings.rightCornerEnabled)) {
            val resuming = !inputEnabled
            inputEnabled = true
            val sidebarPins = settings.pinnedTargets + settings.innerPinnedTargets
            val hasSidebarPin = sidebarPins.any { it is PinnedTarget.Sidebar }
            // 目录为空但确实钉着侧边栏/工具条目时，任何一次设置变化都顺手再拉一次：
            // 侧边栏被系统清理后服务拉起较慢，不能只靠“打开 Flyna”来恢复工具图标。
            if (hasSidebarPin && (resuming || selectionChanged || sidebarEntryCount == 0)) {
                entryCatalog.refresh()
                if (sidebarEntryCount == 0) {
                    sidebarCatalogRetryCount = 0
                    handler.removeCallbacks(sidebarCatalogHeal)
                    handler.postDelayed(sidebarCatalogHeal, SIDEBAR_CATALOG_HEAL_INTERVAL_MS)
                }
            }
            registerPointerListener()
            val catalogEmpty =
                catalogSnapshot.radialApps.isEmpty() && catalogSnapshot.innerApps.isEmpty()
            if (resuming || selectionChanged || !catalogSnapshot.matches(settings) || catalogEmpty) {
                appCatalog.refresh(settings, reloadApps = resuming || selectionChanged || catalogEmpty)
            }
        } else {
            sidebar.cancel()
            entryLaunchGeneration++
            entryCatalog.cancel()
            unregisterPointerListener()
            inputEnabled = false
            inputEndpoint.invalidate()
            removeOverlay()
        }
    }

    // 只取消等待中的启动动作，不在 WMS 的副本输入流上再次识别角落手势。
    @SuppressLint("PrivateApi")
    /** 迷你窗长按静音要独立于角落手势的输入流，只转发系统指针事件。 */
    private fun enqueueWindowGestureEvent(event: MotionEvent) {
        val action = event.actionMasked
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                windowGestureStreamActive = configuration.snapshot.longPressMuteEffective
                clearPendingWindowGestureMove()
                if (!windowGestureStreamActive) return
            }
            MotionEvent.ACTION_MOVE -> if (!windowGestureStreamActive) return
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                if (!windowGestureStreamActive) return
                windowGestureStreamActive = false
            }
            else -> return
        }
        val copy = MotionEvent.obtain(event)
        if (action != MotionEvent.ACTION_MOVE) {
            val precedingMove =
                synchronized(windowGestureQueueLock) {
                    pendingWindowGestureMove.also {
                        pendingWindowGestureMove = null
                        windowGestureMovePosted = false
                    }
                }
            handler.post {
                try {
                    precedingMove?.let(::safeWindowGestureEvent)
                    safeWindowGestureEvent(copy)
                } finally {
                    precedingMove?.recycle()
                    copy.recycle()
                }
            }
            return
        }
        var shouldPost = false
        synchronized(windowGestureQueueLock) {
            pendingWindowGestureMove?.recycle()
            pendingWindowGestureMove = copy
            if (!windowGestureMovePosted) {
                windowGestureMovePosted = true
                shouldPost = true
            }
        }
        if (shouldPost) handler.post(::drainWindowGestureMove)
    }

    private fun drainWindowGestureMove() {
        val event =
            synchronized(windowGestureQueueLock) {
                windowGestureMovePosted = false
                pendingWindowGestureMove.also { pendingWindowGestureMove = null }
            } ?: return
        try {
            if (windowGestureStreamActive || windowGestures.isTracking) safeWindowGestureEvent(event)
        } finally {
            event.recycle()
        }
    }

    /** 迷你窗长按识别异常只影响这一项功能，不能逃逸到 system_server 主线程。 */
    private fun safeWindowGestureEvent(event: MotionEvent) {
        try {
            windowGestures.onEvent(event)
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "WINDOW_GESTURE_EVENT_FAILED", exception)
        }
    }

    private fun clearPendingWindowGestureMove() {
        synchronized(windowGestureQueueLock) {
            pendingWindowGestureMove?.recycle()
            pendingWindowGestureMove = null
            windowGestureMovePosted = false
        }
    }

    private fun registerPointerListener() {
        if (pointerRegistered) return
        try {
            val type = Class.forName("android.view.WindowManagerPolicyConstants\$PointerEventListener", false, classLoader)
            val listener = Proxy.newProxyInstance(classLoader, arrayOf(type)) { proxy, method, args ->
                when (method.name) {
                    "onPointerEvent" -> {
                        val event = args?.firstOrNull() as? MotionEvent
                        if (event != null) {
                            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                                probeSystemCorner(event)
                                trackSystemCornerDown(event)
                            } else {
                                trackSystemCornerMove(event)
                                if (event.actionMasked == MotionEvent.ACTION_UP ||
                                    event.actionMasked == MotionEvent.ACTION_CANCEL) {
                                    finishSystemCorner()
                                }
                            }
                            if (event.actionMasked == MotionEvent.ACTION_DOWN) handler.post {
                                entryLaunchGeneration++
                                entryCatalog.cancelLaunch()
                            }
                            enqueueWindowGestureEvent(event)
                            handlePanelHomeGesture(event)
                            handlePanelStatusBarPull(event)
                        }
                        null
                    }
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.firstOrNull()
                    "toString" -> "FlynaLaunchCancellationListener"
                    else -> null
                }
            }
            val service = readWindowManagerService()
            findMethod(service.javaClass, "registerPointerEventListener", 2).invoke(service, listener, Display.DEFAULT_DISPLAY)
            pointerListener = listener
            pointerRegistered = true
        } catch (exception: ReflectiveOperationException) {
            logger(Log.WARN, "SYSTEM_POINTER_LISTENER_UNAVAILABLE", exception)
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "SYSTEM_POINTER_LISTENER_FAILED", exception)
        }
    }

    private fun unregisterPointerListener() {
        pointerGeneration++
        val listener = pointerListener ?: return
        pointerListener = null
        pointerRegistered = false
        try {
            val service = readWindowManagerService()
            findMethod(service.javaClass, "unregisterPointerEventListener", 2).invoke(service, listener, Display.DEFAULT_DISPLAY)
        } catch (exception: ReflectiveOperationException) {
            logger(Log.WARN, "SYSTEM_POINTER_LISTENER_REMOVE_FAILED", exception)
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "SYSTEM_POINTER_LISTENER_REMOVE_FAILED", exception)
        }
    }

    private var lastSystemProbeAt = 0L
    private var systemCornerSide: CornerSide? = null
    private var systemCornerPointerId = -1
    private var systemCornerX = 0f
    private var systemCornerY = 0f
    private var systemCornerStarted = false
    private var systemCornerPending = false
    private var lastSystemCornerMoveAt = 0L
    private val systemCornerStart = Runnable {
        if (!systemCornerPending) return@Runnable
        systemCornerPending = false
        val side = systemCornerSide ?: return@Runnable
        // SystemUI 的窗口已经接管（或已经有菜单在显示）时让给它，避免两份菜单同时出现。
        if (inputEndpoint.isActive || overlay != null) {
            resetSystemCorner()
            return@Runnable
        }
        systemCornerStarted = true
        handleCornerInput(CornerInputProtocol.ACTIVATE, side, systemCornerX, systemCornerY)
    }

    /**
     * 系统层探针：WMS 的 pointer 监听拿到的是分发前的触摸。这里只记日志，
     * 用来区分“窗口层没收到”和“系统更底层就把触摸丢了”。
     */
    private fun probeSystemCorner(event: MotionEvent) {
        val now = SystemClock.uptimeMillis()
        if (now - lastSystemProbeAt < 250L) return
        lastSystemProbeAt = now
        val region = try {
            DisplayCornerGeometry.read(context, lastSettings.cornerArcLengthDp, lastSettings.cornerArcWidthDp)
        } catch (exception: RuntimeException) {
            null
        }
        val side = region?.detectSide(event.rawX, event.rawY, lastSettings.leftCornerEnabled, lastSettings.rightCornerEnabled)
        logger(
            Log.DEBUG,
            "CORNER_SYS_PROBE x=${event.rawX.toInt()} y=${event.rawY.toInt()} hit=$side " +
                "display=${region?.displayWidth?.toInt()}x${region?.displayHeight?.toInt()} r=${region?.arcLength?.toInt()}",
            null,
        )
    }

    /**
     * 系统层接管：横屏游戏里 SystemUI 的角落 spy 窗口会被游戏窗口挡住收不到触摸，
     * 但 WMS 的 pointer 监听拿到的是分发前的事件（实测角落点会命中）。
     * 这里在 SystemUI 没有接管时自行驱动菜单，延迟一小段是为了先让跨进程会话抢先。
     */
    private fun trackSystemCornerDown(event: MotionEvent) {
        if (!inputEnabled || morePanelActive || !isGestureEnvironmentAllowed()) return
        val region = try {
            DisplayCornerGeometry.read(context, lastSettings.cornerArcLengthDp, lastSettings.cornerArcWidthDp)
        } catch (exception: RuntimeException) {
            null
        } ?: return
        val side = region.detectSide(event.rawX, event.rawY, lastSettings.leftCornerEnabled, lastSettings.rightCornerEnabled) ?: return
        resetSystemCorner()
        systemCornerSide = side
        systemCornerPointerId = event.getPointerId(0)
        systemCornerX = event.rawX
        systemCornerY = event.rawY
        systemCornerPending = true
        handler.postDelayed(systemCornerStart, SYSTEM_CORNER_HANDOFF_DELAY_MS)
    }

    private fun trackSystemCornerMove(event: MotionEvent) {
        val side = systemCornerSide ?: return
        if (event.getPointerId(0) != systemCornerPointerId || event.pointerCount != 1) {
            abortSystemCorner()
            return
        }
        val x = event.getRawX(0)
        val y = event.getRawY(0)
        systemCornerX = x
        systemCornerY = y
        if (!systemCornerStarted) return
        // 滑动事件很密，按 60Hz 节流后再交给主线程，避免 system_server 主线程积压。
        val now = SystemClock.uptimeMillis()
        if (now - lastSystemCornerMoveAt < 16L) return
        lastSystemCornerMoveAt = now
        handler.post { handleCornerInput(CornerInputProtocol.MOVE, side, x, y) }
    }

    private fun finishSystemCorner() {
        val side = systemCornerSide ?: return
        handler.removeCallbacks(systemCornerStart)
        val started = systemCornerStarted
        val x = systemCornerX
        val y = systemCornerY
        resetSystemCorner()
        if (started) handler.post { handleCornerInput(CornerInputProtocol.UP, side, x, y) }
    }

    private fun abortSystemCorner() {
        val wasStarted = systemCornerStarted
        resetSystemCorner()
        if (wasStarted) handler.post { removeOverlay() }
    }

    private fun resetSystemCorner() {
        handler.removeCallbacks(systemCornerStart)
        systemCornerSide = null
        systemCornerPointerId = -1
        systemCornerStarted = false
        systemCornerPending = false
    }

    private fun prepareCornerInput(x: Float, y: Float): CornerSide? {
        if (!inputEnabled || morePanelActive || !isGestureEnvironmentAllowed()) {
            logger(
                Log.DEBUG,
                "CORNER_PREPARE_REJECT inputEnabled=$inputEnabled morePanel=$morePanelActive " +
                    "env=${isGestureEnvironmentAllowed()} landscape=${lastSettings.pauseInLandscape} game=${lastSettings.pauseInGameMode}",
                null,
            )
            return null
        }
        val region = DisplayCornerGeometry.read(context, lastSettings.cornerArcLengthDp, lastSettings.cornerArcWidthDp) ?: return null
        val side = region.detectSide(x, y, lastSettings.leftCornerEnabled, lastSettings.rightCornerEnabled)
        if (side == null) {
            logger(Log.DEBUG, "CORNER_PREPARE_MISS x=$x y=$y display=${region.displayWidth}x${region.displayHeight} r=${region.arcLength}", null)
            return null
        }
        pointerGeneration++
        entryLaunchGeneration++
        entryCatalog.cancelLaunch()
        removeOverlay()
        removeLeakedOverlays()
        return side
    }

    private fun handleCornerInput(what: Int, side: CornerSide, x: Float, y: Float) {
        if (!inputEnabled || !isGestureEnvironmentAllowed()) {
            inputEndpoint.invalidate()
            removeOverlay()
            return
        }
        when (what) {
            CornerInputProtocol.ACTIVATE -> {
                showOverlay(side, x, y)
                if (overlay == null) inputEndpoint.invalidate()
            }
            CornerInputProtocol.MOVE -> overlay?.updateGesture(x, y)
            CornerInputProtocol.UP -> {
                overlay?.updateGesture(x, y)
                overlay?.finishGesture()
            }
        }
    }

    private fun showOverlay(
        side: io.github.mangi.flyna.gesture.CornerSide,
        x: Float,
        y: Float,
    ) {
        entryLaunchGeneration++
        entryCatalog.cancelLaunch()
        removeOverlay()
        removeLeakedOverlays()
        morePanelActive = false
        val params = createOverlayParams(focusable = false)
        var view: CornerRadialOverlayView? = null
        try {
            view = CornerRadialOverlayView(context, this)
            view.begin(
                side = side,
                catalog = catalogSnapshot,
                x = x,
                y = y,
            )
            overlay = view
            windowManager.addView(view, params)
        } catch (exception: RuntimeException) {
            handleOverlayFailure(view, "SYSTEM_OVERLAY_ADD_FAILED", exception)
        } catch (error: LinkageError) {
            handleOverlayFailure(view, "SYSTEM_OVERLAY_ADD_FAILED", error)
        }
    }

    private fun handleOverlayFailure(
        view: CornerRadialOverlayView?,
        diagnosticCode: String,
        throwable: Throwable,
    ) {
        if (view != null) {
            overlay = view
            removeOverlay()
        } else {
            overlay = null
        }
        logOverlayFailure(diagnosticCode, throwable)
    }

    private fun logOverlayFailure(
        diagnosticCode: String,
        throwable: Throwable,
    ) {
        val now = SystemClock.uptimeMillis()
        if (now - lastOverlayFailureLogAt >= OVERLAY_FAILURE_LOG_INTERVAL_MS) {
            lastOverlayFailureLogAt = now
            logger(Log.WARN, diagnosticCode, throwable)
        }
    }

    override fun onEntryCommitted(entry: RadialEntry, side: CornerSide) {
        entryLaunchGeneration++
        entryCatalog.cancelLaunch()
        if (entry.target is PinnedTarget.App) {
            inputEndpoint.release()
            launchCommittedEntry(entry, side)
            return
        }
        val generation = pointerGeneration
        removeOverlay()
        handler.post {
            if (generation == pointerGeneration) launchCommittedEntry(entry, side)
        }
    }

    private fun launchCommittedEntry(entry: RadialEntry, side: CornerSide) {
        if (!isGestureEnvironmentAllowed()) return
        val target = entry.target
        if (target is PinnedTarget.Sidebar) {
            val focus = focusedWindow() ?: return
            val rotation = context.getSystemService(android.hardware.display.DisplayManager::class.java)
                .getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: return
            val generation = ++entryLaunchGeneration
            // removeViewImmediate 后等待两次合成帧，再把执行权交给取屏类工具。
            android.view.Choreographer.getInstance().postFrameCallback {
                android.view.Choreographer.getInstance().postFrameCallback {
                    if (generation == entryLaunchGeneration && overlay == null && isGestureEnvironmentAllowed()) {
                        entryCatalog.launch(target) {
                            generation == entryLaunchGeneration && overlay == null && isGestureEnvironmentAllowed() &&
                                target in lastSettings.pinnedTargets + lastSettings.innerPinnedTargets && focusedWindow() === focus &&
                                context.getSystemService(android.hardware.display.DisplayManager::class.java)
                                    .getDisplay(Display.DEFAULT_DISPLAY)?.rotation == rotation
                        }
                    }
                }
            }
            return
        }
        target as PinnedTarget.App
        when (val result = launcher.launch(android.content.ComponentName(target.packageName, target.className), side)) {
            FreeformLaunchResult.Started -> Unit
            FreeformLaunchResult.TargetUnavailable ->
                logger(Log.WARN, "FREEFORM_LAUNCH_TARGET_UNAVAILABLE", null)
            is FreeformLaunchResult.Failed ->
                logger(Log.WARN, result.diagnosticCode, result.cause)
        }
    }

    override fun onMorePanelRequested(side: CornerSide, ring: Int) {
        if (!isGestureEnvironmentAllowed()) {
            removeOverlay()
            return
        }
        val view = overlay ?: return
        morePanelActive = true
        inputEndpoint.release()
        startPanelGuard()
        if (!sidebar.open(
                panelLeft = side == CornerSide.Left,
                panelRing = ring,
                beforeOpen = {
                    if (overlay === view && lastSettings.enabled && isGestureEnvironmentAllowed()) {
                        view.retainBackdropForPanel()
                        true
                    } else false
                },
                onResult = { result ->
                    if (overlay === view) {
                        if (result == ColorOsSidebarClient.Outcome.Fallback && lastSettings.enabled && isGestureEnvironmentAllowed() &&
                            context.getSystemService(android.os.UserManager::class.java)?.isUserForeground == true
                        ) {
                            view.visibility = android.view.View.VISIBLE
                            appCatalog.ensurePanelApps(lastSettings) { snapshot ->
                                handler.post {
                                    if (overlay === view) view.updatePanelApps(snapshot)
                                }
                            }
                            showBuiltInMorePanel(view)
                        } else if (result != ColorOsSidebarClient.Outcome.Shown) removeOverlay()
                    }
                },
                onExitStarted = { if (overlay === view) view.beginBackdropExit() },
                onHideBackdrop = { hidden ->
                    if (overlay === view) view.hideBackdropAfterFrame(hidden) else hidden()
                },
                onClosed = { if (overlay === view) removeOverlay() },
            )
        ) removeOverlay()
    }

    private fun startPanelGuard() {
        if (panelGuardPosted) return
        // 面板可能就在桌面呼出；只有「从别的应用回到桌面」才算该收起。
        panelAnchorPackage = foregroundPackage()
        panelGuardPosted = true
        handler.removeCallbacks(panelGuard)
        handler.postDelayed(panelGuard, PANEL_GUARD_INTERVAL_MS)
    }

    /**
     * 面板打开时，底部上滑（回桌面/上滑手势）立即收起面板。
     * 桌面本身就在前台，靠前台包名分不出「上滑回桌面」，所以按手势轨迹判断。
     */
    private fun handlePanelHomeGesture(event: MotionEvent) {
        if (!morePanelActive) {
            panelSwipeArmed = false
            return
        }
        val density = context.resources.displayMetrics.density
        val screenHeight = context.resources.displayMetrics.heightPixels
        val bottomZone = screenHeight - (HOME_GESTURE_ZONE_DP * density)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                panelSwipeArmed = event.y >= bottomZone
                panelSwipeDownX = event.x
                panelSwipeDownY = event.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (!panelSwipeArmed) return
                val upward = panelSwipeDownY - event.y
                val horizontal = kotlin.math.abs(event.x - panelSwipeDownX)
                if (upward >= HOME_GESTURE_DISTANCE_DP * density &&
                    horizontal <= HOME_GESTURE_MAX_DRIFT_DP * density
                ) {
                    panelSwipeArmed = false
                    // PointerEventListener 在 Oplus UI 线程回调；Window/View 操作必须回主线程。
                    handler.post { closeMorePanelOnMain("MORE_PANEL_CLOSED_BY_HOME_GESTURE") }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> panelSwipeArmed = false
        }
    }

    /**
     * 面板打开时从屏幕顶部（状态栏/控制中心区域）向下拉：收起更多面板，并主动展开通知中心/控制中心。
     * 面板窗口是全屏 overlay，会吃掉顶部下拉手势；所以在系统层识别后收起面板并代为展开状态栏。
     */
    private fun handlePanelStatusBarPull(event: MotionEvent) {
        if (!morePanelActive) {
            panelStatusPullArmed = false
            return
        }
        val density = context.resources.displayMetrics.density
        val zoneBottom = statusBarHeightPx() + STATUS_PULL_ZONE_EXTRA_DP * density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                panelStatusPullArmed = event.rawY <= zoneBottom
                panelStatusPullDownX = event.rawX
                panelStatusPullDownY = event.rawY
            }
            MotionEvent.ACTION_MOVE -> {
                if (!panelStatusPullArmed) return
                val downward = event.rawY - panelStatusPullDownY
                val horizontal = kotlin.math.abs(event.rawX - panelStatusPullDownX)
                if (downward >= STATUS_PULL_DISTANCE_DP * density &&
                    horizontal <= STATUS_PULL_MAX_DRIFT_DP * density
                ) {
                    panelStatusPullArmed = false
                    val startX = panelStatusPullDownX
                    val screenWidth = context.resources.displayMetrics.widthPixels
                    handler.post {
                        closeMorePanelOnMain("MORE_PANEL_CLOSED_BY_STATUS_PULL")
                        val controlCenter = startX >= screenWidth * 0.55f
                        handler.postDelayed({ expandStatusBar(controlCenter) }, STATUS_EXPAND_DELAY_MS)
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> panelStatusPullArmed = false
        }
    }

    private fun statusBarHeightPx(): Int {
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id)
        else (24f * context.resources.displayMetrics.density).toInt()
    }

    private fun expandStatusBar(controlCenter: Boolean) {
        try {
            val manager = context.getSystemService(Context.STATUS_BAR_SERVICE) ?: return
            val controlCenterMethod =
                if (controlCenter) runCatching { manager.javaClass.getMethod("expandSettingsPanel") }.getOrNull() else null
            if (controlCenterMethod != null) {
                controlCenterMethod.invoke(manager)
            } else {
                manager.javaClass.getMethod("expandNotificationsPanel").invoke(manager)
            }
            logger(Log.INFO, "STATUS_BAR_EXPANDED controlCenter=$controlCenter", null)
        } catch (exception: ReflectiveOperationException) {
            logger(Log.WARN, "STATUS_BAR_EXPAND_FAILED", exception)
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "STATUS_BAR_EXPAND_FAILED", exception)
        }
    }

    /** 收起更多面板的唯一出口；必须运行在主线程。 */
    private fun closeMorePanelOnMain(code: String) {
        if (!morePanelActive) return
        panelGuardPosted = false
        morePanelActive = false
        handler.removeCallbacks(panelGuard)
        logger(Log.INFO, code, null)
        sidebar.cancel()
        removeOverlay()
    }

    /** 面板打开期间盯住前台任务：从别的应用回到桌面时才把面板收起。 */
    private fun shouldCloseForHome(): Boolean {
        val home = homePackage() ?: return false
        val current = foregroundPackage() ?: return false
        val anchor = panelAnchorPackage
        if (anchor == null || anchor == home) return false
        return current == home
    }

    private fun foregroundPackage(): String? =
        try {
            val service =
                Class.forName("android.app.ActivityTaskManager")
                    .getMethod("getService")
                    .invoke(null) ?: return null
            val info =
                service.javaClass
                    .getMethod("getFocusedRootTaskInfo")
                    .invoke(service) ?: return null
            val component =
                runCatching { info.javaClass.getField("topActivity").get(info) }.getOrNull()
                    ?: runCatching { info.javaClass.getField("baseActivity").get(info) }.getOrNull()
                    ?: return null
            component.javaClass.getMethod("getPackageName").invoke(component) as? String
        } catch (exception: ReflectiveOperationException) {
            null
        } catch (exception: RuntimeException) {
            null
        }

    private fun homePackage(): String? {
        launcherPackage?.let { return it }
        val intent =
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val resolved =
            runCatching {
                context.packageManager.resolveActivity(
                    intent,
                    android.content.pm.PackageManager.MATCH_DEFAULT_ONLY,
                )
            }.getOrNull() ?: return null
        return resolved.activityInfo?.packageName?.also { launcherPackage = it }
    }

    private fun showBuiltInMorePanel(view: CornerRadialOverlayView) {
        val params = createOverlayParams(focusable = true)
        try {
            windowManager.updateViewLayout(view, params)
            view.showBuiltInMorePanel()
            view.requestFocus()
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "SYSTEM_OVERLAY_FOCUS_FAILED", exception)
            removeOverlay()
        }
    }

    override fun onDismissRequested() {
        inputEndpoint.release()
        removeOverlay()
    }

    override fun onCleanupFailed(throwable: Throwable) {
        logOverlayFailure("SYSTEM_OVERLAY_DISPOSE_FAILED", throwable)
    }

    /** 历史版本里移除失败的轮盘窗口会留在系统里持续压暗屏幕；新建前先清掉同类残留。 */
    private fun removeLeakedOverlays() {
        try {
            val global =
                windowManager.javaClass
                    .getDeclaredField("mGlobal")
                    .apply { isAccessible = true }
                    .get(windowManager) ?: return
            @Suppress("UNCHECKED_CAST")
            val views =
                global.javaClass
                    .getDeclaredField("mViews")
                    .apply { isAccessible = true }
                    .get(global) as? MutableList<android.view.View> ?: return
            val leaks = views.filterIsInstance<CornerRadialOverlayView>()
            if (leaks.isEmpty()) return
            leaks.forEach { view ->
                try {
                    windowManager.removeViewImmediate(view)
                } catch (_: RuntimeException) {
                    // 已经被系统回收
                }
            }
            logger(Log.WARN, "OVERLAY_LEAKS_REMOVED " + leaks.size, null)
        } catch (_: ReflectiveOperationException) {
        } catch (_: RuntimeException) {
        }
    }

    private fun createOverlayParams(focusable: Boolean): WindowManager.LayoutParams {
        // 非聚焦窗不带 ALT 时位于输入法上方；聚焦面板则需要 ALT 保持相同层级。
        val inputFlags =
            if (focusable) {
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM
            } else {
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            }
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                inputFlags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.FILL
            layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            setFitInsetsTypes(0)
            title = "FlynaCornerOverlay"
        }
    }

    private fun removeOverlay() {
        handler.removeCallbacks(panelGuard)
        panelGuardPosted = false
        val view = overlay ?: return
        overlay = null
        if (sidebar.isPending) sidebar.cancel()
        morePanelActive = false
        val cleanupFailure = view.disposeOverlay()
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
            // 已被系统移除；本地所有权仍需清空。
        } catch (exception: RuntimeException) {
            logger(Log.WARN, "SYSTEM_OVERLAY_REMOVE_FAILED", exception)
        }
        cleanupFailure?.let { throwable ->
            logOverlayFailure("SYSTEM_OVERLAY_DISPOSE_FAILED", throwable)
        }
    }

    private fun isGestureEnvironmentAllowed(): Boolean {
        if (!environmentState.isGestureAllowed(refreshKeyguard = true)) return false
        return !isCriticalSystemUiForeground()
    }

    private fun isCriticalSystemUiForeground(): Boolean {
        focusedWindowPackage()?.let { packageName ->
            if (packageName in CRITICAL_PACKAGES) return true
        }
        return try {
            val atms = readField(controller, "mAtms") ?: return false
            val root = readField(atms, "mRootWindowContainer") ?: return false
            val task = findMethod(root.javaClass, "getTopDisplayFocusedRootTask", 0).invoke(root) ?: return false
            val activity =
                findMethod(task.javaClass, "topRunningActivity", 0).invoke(task) ?: return false
            val packageName = readField(activity, "packageName") as? String ?: return false
            packageName in CRITICAL_PACKAGES
        } catch (_: ReflectiveOperationException) {
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun focusedWindowPackage(): String? = try {
        focusedWindow()?.let { findMethod(it.javaClass, "getOwningPackage", 0).invoke(it) as? String }
    } catch (_: ReflectiveOperationException) { null }
      catch (_: RuntimeException) { null }

    private fun focusedWindow(): Any? = try {
        val root = readField(readWindowManagerService(), "mRoot") ?: return null
        val display = findMethod(root.javaClass, "getTopFocusedDisplayContent", 0).invoke(root) ?: return null
        readField(display, "mCurrentFocus")
    } catch (_: ReflectiveOperationException) { null }
      catch (_: RuntimeException) { null }

    private fun readWindowManagerService(): Any {
        val atms = readField(controller, "mAtms") ?: throw NoSuchFieldException("mAtms")
        return readField(atms, "mWindowManager") ?: throw NoSuchFieldException("mWindowManager")
    }

    private fun readField(instance: Any, name: String): Any? {
        var current: Class<*>? = instance.javaClass
        while (current != null) {
            try {
                return current.getDeclaredField(name).also { it.isAccessible = true }.get(instance)
            } catch (_: NoSuchFieldException) {
                current = current.superclass
            }
        }
        return null
    }

    private fun findMethod(type: Class<*>, name: String, parameterCount: Int): java.lang.reflect.Method {
        var current: Class<*>? = type
        while (current != null) {
            current.declaredMethods.firstOrNull { method ->
                method.name == name && method.parameterCount == parameterCount
            }?.let { method ->
                method.isAccessible = true
                return method
            }
            current = current.superclass
        }
        throw NoSuchMethodException(name)
    }


    private companion object {
        const val PANEL_GUARD_INTERVAL_MS = 250L
        const val SIDEBAR_CATALOG_HEAL_INTERVAL_MS = 5_000L
        const val MAX_SIDEBAR_CATALOG_RETRIES = 36
        // 只有从底部手势条本身起手、基本垂直的上滑才算“回桌面关面板”。
        // 旧值 120/60/220dp 在横屏下覆盖了屏幕下方三分之一，面板里正常滚动就会被误判关掉。
        const val HOME_GESTURE_ZONE_DP = 24f
        const val HOME_GESTURE_DISTANCE_DP = 40f
        const val HOME_GESTURE_MAX_DRIFT_DP = 40f
        const val STATUS_PULL_ZONE_EXTRA_DP = 16f
        const val STATUS_PULL_DISTANCE_DP = 20f
        const val STATUS_PULL_MAX_DRIFT_DP = 80f
        const val STATUS_EXPAND_DELAY_MS = 80L
        const val CATALOG_THREAD_NAME = "Flyna-Catalog"
        const val OVERLAY_FAILURE_LOG_INTERVAL_MS = 10_000L
        val CRITICAL_PACKAGES =
            setOf(
                "com.android.systemui",
                "com.android.permissioncontroller",
                "com.google.android.permissioncontroller",
                "com.android.packageinstaller",
            )
    }
}
