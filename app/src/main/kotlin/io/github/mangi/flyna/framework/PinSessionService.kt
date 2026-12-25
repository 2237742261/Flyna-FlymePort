package io.github.mangi.flyna.framework

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import io.github.mangi.flyna.FlynaApplication

/**
 * 更多面板「管理」模式的保活/回收服务（exported，无敏感行为）。
 *
 * 面板（smartsidebar:ui 进程）进入「管理」时 bindService 绑定本服务：
 * 绑定会静默拉起 Flyna App 进程并保持存活 —— 之后面板点的 ±/排序广播直接送达 App，
 * 不用用户先把 App 放后台。面板点「完成」或关闭时 unbindService；这里延迟片刻后检查
 * App 是否仍在前台（有 resumed Activity），不在就结束自己的进程（用户要求：完成后杀掉 App）。
 */
class PinSessionService : Service() {
    private val binder = Binder()
    private val handler = Handler(Looper.getMainLooper())
    private val killRunnable = Runnable {
        val resumed = FlynaApplication.foregroundActivityCount
        if (resumed == 0) {
            Log.i(TAG, "PIN_SESSION_KILL pid=" + Process.myPid())
            Process.killProcess(Process.myPid())
        } else {
            Log.i(TAG, "PIN_SESSION_KEEP resumed=" + resumed)
        }
    }

    override fun onBind(intent: Intent?): IBinder {
        handler.removeCallbacks(killRunnable)
        Log.i(TAG, "PIN_SESSION_BIND")
        return binder
    }

    override fun onRebind(intent: Intent?) {
        handler.removeCallbacks(killRunnable)
        Log.i(TAG, "PIN_SESSION_REBIND")
        super.onRebind(intent)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.i(TAG, "PIN_SESSION_UNBIND")
        handler.removeCallbacks(killRunnable)
        handler.postDelayed(killRunnable, KILL_DELAY_MS)
        return true
    }

    override fun onDestroy() {
        handler.removeCallbacks(killRunnable)
        super.onDestroy()
    }

    private companion object {
        const val TAG = "FlynaPin"
        const val KILL_DELAY_MS = 1_500L
    }
}
