package io.github.mangi.flyna.apps

internal object AppSelectionPolicy {
    fun <T> radialItems(
        availablePins: List<T>,
        identity: (T) -> Any,
        limit: Int,
    ): List<T> = availablePins.distinctBy(identity).take(limit)

    fun <T> panelItems(
        all: List<T>,
        excluded: Set<Any>,
        identity: (T) -> Any,
    ): List<T> = all.distinctBy(identity).filterNot { identity(it) in excluded }
}
