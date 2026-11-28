package io.github.mangi.flyna.di

import android.content.Context
import io.github.mangi.flyna.apps.LauncherAppRepository
import io.github.mangi.flyna.apps.SidebarEntryRepository
import io.github.mangi.flyna.data.AppearancePreferences
import io.github.mangi.flyna.framework.FrameworkConnectionRepository

internal class AppContainer(context: Context) {
    val applicationContext: Context = context.applicationContext
    val frameworkConnectionRepository = FrameworkConnectionRepository(applicationContext)
    val launcherAppRepository = LauncherAppRepository(applicationContext)
    val sidebarEntryRepository = SidebarEntryRepository(applicationContext)
    val appearancePreferences = AppearancePreferences(applicationContext)

    fun start() {
        frameworkConnectionRepository.start()
        launcherAppRepository.refresh()
    }
}
