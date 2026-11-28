package io.github.mangi.flyna.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSelectionPolicyTest {
    @Test
    fun radialItemsReflectOnlyConfiguredPinnedEntriesWithoutRecentFallback() {
        assertTrue(AppSelectionPolicy.radialItems<String>(emptyList(), { it }, 6).isEmpty())
        assertEquals(
            listOf("a", "b"),
            AppSelectionPolicy.radialItems(listOf("a", "b", "a"), { it }, 6),
        )
        val many = (1..8).map { "pin-$it" }
        assertEquals(many.take(6), AppSelectionPolicy.radialItems(many, { it }, 6))
    }

    @Test
    fun panelItemsExcludeRadialItemsInOrder() {
        assertEquals(
            listOf("b", "c"),
            AppSelectionPolicy.panelItems(listOf("a", "b", "c", "b"), setOf("a"), { it }),
        )
    }
}
