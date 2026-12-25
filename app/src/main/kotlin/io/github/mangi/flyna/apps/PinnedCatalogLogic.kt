package io.github.mangi.flyna.apps

import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.config.PinnedTarget

internal enum class PinnedCategoryTab {
    Apps,
    Shortcuts,
}

internal data class PinnedPanelSections<T>(
    val wheel: List<T>,
    val common: List<T>,
)

/**
 * 固定列表按顺序分成轮盘前缀与溢出常用队列。删除轮盘项后，下一项自然从 common 提升到 wheel。
 * 内圈可传 showCommon=false：只管理轮盘，不暴露溢出栏。
 */
internal fun <T> splitPinnedForPanel(
    orderedPins: List<T>,
    wheelLimit: Int,
    showCommon: Boolean,
): PinnedPanelSections<T> {
    val safeLimit = wheelLimit.coerceAtLeast(0)
    return PinnedPanelSections(
        wheel = orderedPins.take(safeLimit),
        common = if (showCommon) orderedPins.drop(safeLimit) else emptyList(),
    )
}

internal data class PinnedToggleResult(
    val targets: List<PinnedTarget>,
    val reachedLimit: Boolean = false,
)

/**
 * 将装机应用与侧边栏条目分为「应用（含分身）」与「工具与快捷」两类。
 * 分身应用在用户心智上属于应用，因此归入 [PinnedCategoryTab.Apps] 并在图标上保留分身角标。
 */
internal fun partitionEntries(
    apps: List<SelectableEntry>,
    sidebarEntries: List<SelectableEntry>,
    tab: PinnedCategoryTab,
): List<SelectableEntry> = partitionByTarget(apps, sidebarEntries, tab, SelectableEntry::target)

internal fun <T> partitionByTarget(
    apps: List<T>,
    sidebarEntries: List<T>,
    tab: PinnedCategoryTab,
    targetOf: (T) -> PinnedTarget,
): List<T> = when (tab) {
    PinnedCategoryTab.Apps -> {
        val clonedApps = sidebarEntries.filter {
            (targetOf(it) as? PinnedTarget.Sidebar)?.kind == PinnedTarget.Kind.CloneApp
        }
        apps + clonedApps
    }
    PinnedCategoryTab.Shortcuts -> sidebarEntries.filter {
        val kind = (targetOf(it) as? PinnedTarget.Sidebar)?.kind
        kind == PinnedTarget.Kind.Tool ||
            kind == PinnedTarget.Kind.Shortcut ||
            kind == PinnedTarget.Kind.AppEntry
    }
}

internal fun filterSelectableEntries(
    entries: List<SelectableEntry>,
    query: String,
): List<SelectableEntry> = filterByQuery(entries, query, SelectableEntry::label, SelectableEntry::packageName)

internal fun <T> filterByQuery(
    entries: List<T>,
    query: String,
    labelOf: (T) -> String,
    packageOf: (T) -> String,
): List<T> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return entries
    return entries.filter { entry ->
        labelOf(entry).contains(trimmed, ignoreCase = true) ||
            packageOf(entry).contains(trimmed, ignoreCase = true)
    }
}

internal fun togglePinnedTarget(
    current: List<PinnedTarget>,
    target: PinnedTarget,
    maxCount: Int = ModulePreferences.MAX_PINNED_APPS,
): PinnedToggleResult {
    if (target in current) {
        return PinnedToggleResult(targets = current.filterNot { it == target })
    }
    if (current.size >= maxCount) {
        return PinnedToggleResult(targets = current, reachedLimit = true)
    }
    return PinnedToggleResult(targets = current + target)
}

internal fun reorderPinnedTarget(
    current: List<PinnedTarget>,
    fromIndex: Int,
    toIndex: Int,
): List<PinnedTarget> {
    if (fromIndex == toIndex) return current
    if (fromIndex !in current.indices || toIndex !in current.indices) return current
    val mutable = current.toMutableList()
    mutable.add(toIndex, mutable.removeAt(fromIndex))
    return mutable
}
