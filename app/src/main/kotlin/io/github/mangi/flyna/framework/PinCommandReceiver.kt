package io.github.mangi.flyna.framework

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.github.mangi.flyna.FlynaApplication
import io.github.mangi.flyna.apps.togglePinnedTarget
import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.config.ModuleSettingsSnapshot
import io.github.mangi.flyna.config.PinnedTarget
import io.github.mangi.flyna.config.PinnedTargetCodec

/**
 * 接收更多面板「管理」模式里的 ± 增删 / 长按拖动排序请求（来自 smartsidebar:ui 进程），
 * 经 App 进程的 Xposed 服务把固定列表写回配置。面板所在进程只能读配置，写必须回到 App 进程。
 *
 * 面板在进入「管理」时会绑定 [PinSessionService] 把 App 进程拉起并保活；
 * 因此 ± 时 App 已在运行，显式组件广播能直接送到。
 */
class PinCommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == ACTION_PIN_WAKE) {
            Log.i(TAG, "PIN_WAKE_RECV fromUid=" + runCatching { sentFromUid }.getOrDefault(-1))
            return
        }
        if (action != ACTION_PIN_TOGGLE && action != ACTION_PIN_REORDER) return
        // Android 17：跨进程广播的 getSentFromUid() 在接收端经常拿到 -1（未填充），
        // 按 UID 白名单校验会把合法广播也拒掉；UID 未知时退回 sentFromPackage，再拿不到就接受
        // （目标仍要过 PinnedTargetCodec 编码校验，影响面仅为固定列表变更）。
        val fromUid = runCatching { sentFromUid }.getOrDefault(-1)
        val fromPkg = runCatching { sentFromPackage }.getOrNull()
        val ownUid = android.os.Process.myUid()
        val allowed = when {
            fromUid >= 0 -> fromUid == ownUid ||
                context.packageManager.getPackagesForUid(fromUid)?.contains(SIDEBAR_PACKAGE) == true
            fromPkg != null -> fromPkg == SIDEBAR_PACKAGE || fromPkg == "android" || fromPkg == context.packageName
            else -> true
        }
        if (!allowed) {
            Log.w(TAG, "PIN_CMD_REJECTED fromUid=" + fromUid + " fromPkg=" + fromPkg)
            return
        }
        val ring = intent.getIntExtra(EXTRA_RING, RING_OUTER)
        val app = context.applicationContext as? FlynaApplication ?: return
        val repository = app.container.frameworkConnectionRepository
        val pending = goAsync()
        val handler = Handler(Looper.getMainLooper())
        val deadline = SystemClock.uptimeMillis() + WAIT_MS

        val operation: ((ModuleSettingsSnapshot) -> Unit) = if (action == ACTION_PIN_REORDER) {
            val orderEncoded = intent.getStringExtra(EXTRA_ORDER)
            if (orderEncoded == null) {
                pending.finish()
                return
            }
            val limit =
                if (ring == RING_INNER) ModulePreferences.MAX_INNER_PINNED_STORED
                else ModulePreferences.MAX_OUTER_PINNED_STORED
            val order = PinnedTargetCodec.decodeList(orderEncoded, limit)
            Log.i(TAG, "PIN_REORDER_RECV fromUid=" + fromUid + " ring=" + ring + " n=" + order.size)
            fun(snapshot: ModuleSettingsSnapshot) {
                if (ring == RING_INNER) repository.setInnerPinnedTargets(order)
                else repository.setPinnedTargets(order)
                Log.i(TAG, "PIN_REORDER_APPLIED ring=" + ring + " n=" + order.size)
            }
        } else {
            val encoded = intent.getStringExtra(EXTRA_TARGET)
            val target = encoded?.let { PinnedTargetCodec.decode(it) }
            if (encoded == null || target == null) {
                pending.finish()
                return
            }
            Log.i(TAG, "PIN_TOGGLE_RECV fromUid=" + fromUid + " fromPkg=" + fromPkg + " ring=" + ring)
            fun(settings: ModuleSettingsSnapshot) {
                applyToggle(repository, settings, ring, target, encoded)
            }
        }

        // 等 Xposed 服务连接可写后执行一次；超时只记日志不写入。
        val finished = booleanArrayOf(false)
        lateinit var attempt: Runnable
        attempt = Runnable {
            if (finished[0]) return@Runnable
            val state = repository.state.value
            if (state.canChangeSettings) {
                finished[0] = true
                try {
                    operation(state.settings)
                } catch (exception: RuntimeException) {
                    Log.w(TAG, "PIN_CMD_FAILED", exception)
                } finally {
                    pending.finish()
                }
                return@Runnable
            }
            if (SystemClock.uptimeMillis() < deadline) {
                handler.postDelayed(attempt, POLL_MS)
            } else {
                finished[0] = true
                Log.w(TAG, "PIN_CMD_TIMEOUT status=" + state.status + " issue=" + state.issue)
                pending.finish()
            }
        }
        handler.post(attempt)
    }

    private fun applyToggle(
        repository: FrameworkConnectionRepository,
        settings: ModuleSettingsSnapshot,
        ring: Int,
        target: PinnedTarget,
        encoded: String,
    ) {
        if (ring == RING_INNER) {
            if (target in settings.pinnedTargets) {
                Log.i(TAG, "PIN_WHEEL_BLOCKED_OTHER_RING target=" + encoded)
                return
            }
            val result = togglePinnedTarget(
                settings.innerPinnedTargets, target, ModulePreferences.MAX_INNER_PINNED_APPS,
            ) 
            Log.i(TAG, "PIN_TOGGLE inner target=" + encoded + " result=" + result.targets.size +
                " limit=" + result.reachedLimit)
            if (!result.reachedLimit) repository.setInnerPinnedTargets(result.targets)
        } else {
            if (target in settings.innerPinnedTargets) {
                Log.i(TAG, "PIN_WHEEL_BLOCKED_OTHER_RING target=" + encoded)
                return
            }
            val result = togglePinnedTarget(
                settings.pinnedTargets, target, ModulePreferences.MAX_OUTER_PINNED_STORED,
            )
            Log.i(TAG, "PIN_TOGGLE outer target=" + encoded + " result=" + result.targets.size +
                " limit=" + result.reachedLimit)
            if (!result.reachedLimit) repository.setPinnedTargets(result.targets)
        }
    }

    companion object {
        private const val TAG = "FlynaPin"
        private const val SIDEBAR_PACKAGE = "com.coloros.smartsidebar"
        private const val WAIT_MS = 12_000L
        private const val POLL_MS = 100L
        /** 模块广播协议：更多面板「管理」增删固定项。 */
        const val ACTION_PIN_TOGGLE = "io.github.mangi.flyna.action.PIN_TOGGLE"
        /** 长按拖动排序后的新固定列表（pin_order 为多行编码）。 */
        const val ACTION_PIN_REORDER = "io.github.mangi.flyna.action.PIN_REORDER"
        /** system_server 发来的显式唤醒广播：仅用于拉起 App 进程，不携带数据。 */
        const val ACTION_PIN_WAKE = "io.github.mangi.flyna.action.PIN_WAKE"
        const val COMPONENT_CLASS = "io.github.mangi.flyna.framework.PinCommandReceiver"
        const val EXTRA_TARGET = "pin_target"
        const val EXTRA_RING = "pin_ring"
        const val EXTRA_ORDER = "pin_order"
        const val RING_OUTER = 1
        const val RING_INNER = 2
    }
}
