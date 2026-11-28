package io.github.mangi.flyna

import android.app.Application
import io.github.mangi.flyna.di.AppContainer

class FlynaApplication : Application() {
    internal lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this).also { it.start() }
    }
}
