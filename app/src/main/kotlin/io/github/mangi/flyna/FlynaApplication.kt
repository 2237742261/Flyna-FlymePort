package io.github.mangi.flyna

import android.app.Activity
import android.app.Application
import android.os.Bundle
import io.github.mangi.flyna.di.AppContainer

class FlynaApplication : Application() {
    internal lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) {
                foregroundActivityCount += 1
            }
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) {
                foregroundActivityCount = (foregroundActivityCount - 1).coerceAtLeast(0)
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        container = AppContainer(this).also { it.start() }
    }

    companion object {
        /** 本进程处于 started 状态的 Activity 数；0 表示 App 界面不在前台。 */
        @Volatile
        var foregroundActivityCount: Int = 0
            internal set
    }
}
