package io.github.mangi.flyna.log

import android.util.Log

/**
 * 从 Flyme 小窗移植过来的系统级 hook 共用的日志桥。
 *
 * 只有明确写在代码里的关键节点才打日志（安装成功/失败、状态切换），不记录普通触摸，
 * 避免在 system_server 热路径上刷屏；诊断开关关闭时只保留 WARN 以上。
 */
internal object ModuleLog {
    @Volatile private var sink: ((priority: Int, code: String, throwable: Throwable?) -> Unit)? = null
    @Volatile private var verbose = false

    fun configure(enabled: Boolean) {
        verbose = enabled
    }

    fun attach(next: ((priority: Int, code: String, throwable: Throwable?) -> Unit)?) {
        sink = next
    }

    fun info(code: String) {
        if (!verbose) return
        sink?.invoke(Log.INFO, code, null)
    }

    fun install(code: String) {
        sink?.invoke(Log.INFO, code, null)
    }

    fun warn(code: String, throwable: Throwable? = null) {
        sink?.invoke(Log.WARN, code, throwable)
    }
}
