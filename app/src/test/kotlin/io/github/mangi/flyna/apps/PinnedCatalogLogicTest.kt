package io.github.mangi.flyna.apps

import io.github.mangi.flyna.config.PinnedTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinnedCatalogLogicTest {
    private data class FakeEntry(
        val target: PinnedTarget,
        val label: String,
        val packageName: String,
    )

    private fun appEntry(pkg: String, label: String) = FakeEntry(
        target = PinnedTarget.App(pkg, "$pkg.MainActivity"),
        label = label,
        packageName = pkg,
    )

    private fun sidebarEntry(
        kind: PinnedTarget.Kind,
        alias: String,
        label: String,
        pkg: String = "com.coloros.smartsidebar",
    ) = FakeEntry(
        target = PinnedTarget.Sidebar(kind, alias, 0),
        label = label,
        packageName = pkg,
    )

    @Test
    fun partitionEntriesGroupsClonedAppsWithAppsAndToolsWithShortcuts() {
        val wechat = appEntry("com.tencent.mm", "微信")
        val wechatClone = sidebarEntry(PinnedTarget.Kind.CloneApp, "clone_wechat", "微信(分身)", "com.tencent.mm")
        val screenshot = sidebarEntry(PinnedTarget.Kind.Tool, "screenshot", "截屏")
        val scan = sidebarEntry(PinnedTarget.Kind.Shortcut, "scan", "扫一扫")
        val note = sidebarEntry(PinnedTarget.Kind.AppEntry, "note", "便签")

        val sidebar = listOf(wechatClone, screenshot, scan, note)

        val appsTab = partitionByTarget(listOf(wechat), sidebar, PinnedCategoryTab.Apps, FakeEntry::target)
        assertEquals(listOf(wechat, wechatClone), appsTab)

        val shortcutsTab = partitionByTarget(listOf(wechat), sidebar, PinnedCategoryTab.Shortcuts, FakeEntry::target)
        assertEquals(listOf(screenshot, scan, note), shortcutsTab)
    }

    @Test
    fun filterEntriesMatchesLabelAndPackageCaseInsensitively() {
        val entries = listOf(
            appEntry("com.tencent.mobileqq", "QQ"),
            appEntry("com.tencent.mm", "微信"),
            sidebarEntry(PinnedTarget.Kind.Tool, "screenshot", "截屏"),
        )

        assertEquals(entries, filterByQuery(entries, "   ", FakeEntry::label, FakeEntry::packageName))
        assertEquals(listOf(entries[0]), filterByQuery(entries, "qq", FakeEntry::label, FakeEntry::packageName))
        assertEquals(listOf(entries[1]), filterByQuery(entries, "tencent.MM", FakeEntry::label, FakeEntry::packageName))
        assertEquals(listOf(entries[2]), filterByQuery(entries, "截", FakeEntry::label, FakeEntry::packageName))
        assertTrue(filterByQuery(entries, "nonexistent", FakeEntry::label, FakeEntry::packageName).isEmpty())
    }

    @Test
    fun splitPinnedForPanelShowsOuterOverflowAsCommonAndPromotesAfterRemoval() {
        val pins = (1..8).map { PinnedTarget.App("pkg.$it", "pkg.$it.Main") }
        val split = splitPinnedForPanel(pins, wheelLimit = 6, showCommon = true)
        assertEquals(pins.take(6), split.wheel)
        assertEquals(pins.drop(6), split.common)

        // 从轮盘移除第 3 个后，原常用首项自动补进轮盘前缀。
        val afterRemoval = pins.filterNot { it == pins[2] }
        val promoted = splitPinnedForPanel(afterRemoval, wheelLimit = 6, showCommon = true)
        assertEquals(listOf(pins[0], pins[1], pins[3], pins[4], pins[5], pins[6]), promoted.wheel)
        assertEquals(listOf(pins[7]), promoted.common)
    }

    @Test
    fun splitPinnedForPanelCanHideInnerOverflow() {
        val pins = (1..8).map { PinnedTarget.App("pkg.$it", "pkg.$it.Main") }
        val split = splitPinnedForPanel(pins, wheelLimit = 5, showCommon = false)
        assertEquals(pins.take(5), split.wheel)
        assertTrue(split.common.isEmpty())
    }

    @Test
    fun togglePinnedTargetAddsRemovesAndEnforcesLimit() {
        val targets = (1..6).map { PinnedTarget.App("pkg.$it", "pkg.$it.Main") }
        val seventh = PinnedTarget.App("pkg.7", "pkg.7.Main")

        val added = togglePinnedTarget(emptyList(), targets[0], maxCount = 6)
        assertFalse(added.reachedLimit)
        assertEquals(listOf(targets[0]), added.targets)

        val removed = togglePinnedTarget(added.targets, targets[0], maxCount = 6)
        assertFalse(removed.reachedLimit)
        assertTrue(removed.targets.isEmpty())

        val blocked = togglePinnedTarget(targets, seventh, maxCount = 6)
        assertTrue(blocked.reachedLimit)
        assertEquals(targets, blocked.targets)

        val removeWhenFull = togglePinnedTarget(targets, targets[2], maxCount = 6)
        assertFalse(removeWhenFull.reachedLimit)
        assertEquals(5, removeWhenFull.targets.size)
        assertFalse(targets[2] in removeWhenFull.targets)
    }

    @Test
    fun reorderPinnedTargetMovesItemSafelyAndIgnoresInvalidIndices() {
        val a = PinnedTarget.App("pkg.a", "Main")
        val b = PinnedTarget.App("pkg.b", "Main")
        val c = PinnedTarget.App("pkg.c", "Main")
        val d = PinnedTarget.App("pkg.d", "Main")
        val list = listOf(a, b, c, d)

        assertEquals(listOf(b, c, a, d), reorderPinnedTarget(list, 0, 2))
        assertEquals(listOf(d, a, b, c), reorderPinnedTarget(list, 3, 0))
        assertEquals(list, reorderPinnedTarget(list, 1, 1))
        assertEquals(list, reorderPinnedTarget(list, -1, 2))
        assertEquals(list, reorderPinnedTarget(list, 1, 9))
    }
}
