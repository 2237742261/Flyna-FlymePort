package io.github.mangi.flyna.ui.navigation

import kotlinx.serialization.Serializable
import top.yukonga.miuix.kmp.nav.core.NavKey

@Serializable
internal sealed interface AppRoute : NavKey {
    @Serializable
    data object Main : AppRoute

    @Serializable
    data object ThemeSettings : AppRoute

    @Serializable
    data object About : AppRoute
}
