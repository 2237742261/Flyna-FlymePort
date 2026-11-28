package io.github.mangi.flyna.ui.theme

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeConfigTest {
    @Test
    fun resolveIsDarkRespectsForcedModesAndSystemMode() {
        assertFalse(ThemeConfig(colorMode = ThemeColorMode.Light).resolveIsDark(systemDark = true))
        assertTrue(ThemeConfig(colorMode = ThemeColorMode.Dark).resolveIsDark(systemDark = false))
        assertTrue(ThemeConfig(colorMode = ThemeColorMode.System).resolveIsDark(systemDark = true))
        assertFalse(ThemeConfig(colorMode = ThemeColorMode.System).resolveIsDark(systemDark = false))
    }
}
