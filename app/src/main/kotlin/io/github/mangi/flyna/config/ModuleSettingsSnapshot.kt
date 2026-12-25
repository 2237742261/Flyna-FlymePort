package io.github.mangi.flyna.config

import android.content.SharedPreferences

internal data class ModuleSettingsSnapshot(
    val enabled: Boolean = ModulePreferences.DEFAULT_ENABLED,
    val leftCornerEnabled: Boolean = ModulePreferences.DEFAULT_CORNER_ENABLED,
    val rightCornerEnabled: Boolean = ModulePreferences.DEFAULT_CORNER_ENABLED,
    val cornerArcLengthDp: Int = ModulePreferences.DEFAULT_CORNER_ARC_LENGTH_DP,
    val cornerArcWidthDp: Int = ModulePreferences.DEFAULT_CORNER_ARC_WIDTH_DP,
    val pinsSaved: Boolean = false,
    val pinnedTargets: List<PinnedTarget> = emptyList(),
    val innerPinsSaved: Boolean = false,
    val innerPinnedTargets: List<PinnedTarget> = emptyList(),
    val outsideTapCloseMode: OutsideTapCloseMode =
        ModulePreferences.DEFAULT_OUTSIDE_TAP_CLOSE_MODE,
    val handleSwipeUpToMiniEnabled: Boolean =
        ModulePreferences.DEFAULT_HANDLE_SWIPE_UP_TO_MINI_ENABLED,
    val pauseInLandscape: Boolean = ModulePreferences.DEFAULT_PAUSE_IN_LANDSCAPE,
    val pauseInGameMode: Boolean = ModulePreferences.DEFAULT_PAUSE_IN_GAME_MODE,
    val longPressMuteEnabled: Boolean = ModulePreferences.DEFAULT_LONG_PRESS_MUTE,
    val radialVibrateEnabled: Boolean = ModulePreferences.DEFAULT_RADIAL_VIBRATE_ENABLED,
    val radialVibrateStrength: Int = ModulePreferences.DEFAULT_RADIAL_VIBRATE_STRENGTH,
    val diagnosticLogging: Boolean = ModulePreferences.DEFAULT_DIAGNOSTIC_LOGGING,
    val floatKeepAliveEnabled: Boolean = ModulePreferences.DEFAULT_FLOAT_KEEP_ALIVE,
    val keepAwakeEnabled: Boolean = ModulePreferences.DEFAULT_KEEP_AWAKE_ENABLED,
) {
    /** 长按迷你窗静音要求模块与功能都开着。 */
    val longPressMuteEffective: Boolean
        get() = enabled && longPressMuteEnabled

    /** 贴边挂机要求模块与功能都开着。 */
    val floatKeepAliveEffective: Boolean
        get() = enabled && floatKeepAliveEnabled

    fun isPausedByEnvironment(landscape: Boolean, gameMode: Boolean): Boolean =
        (pauseInLandscape && landscape) || (pauseInGameMode && gameMode)

    fun writeTo(editor: SharedPreferences.Editor): SharedPreferences.Editor {
        editor
            .putBoolean(ModulePreferences.KEY_MODULE_ENABLED, enabled)
            .putBoolean(ModulePreferences.KEY_LEFT_CORNER_ENABLED, leftCornerEnabled)
            .putBoolean(ModulePreferences.KEY_RIGHT_CORNER_ENABLED, rightCornerEnabled)
            .putBoolean(ModulePreferences.KEY_PAUSE_IN_LANDSCAPE, pauseInLandscape)
            .putBoolean(ModulePreferences.KEY_PAUSE_IN_GAME_MODE, pauseInGameMode)
            .putInt(
                ModulePreferences.KEY_CORNER_ARC_LENGTH_DP,
                ModulePreferences.coerceCornerArcLengthDp(cornerArcLengthDp),
            )
            .putInt(
                ModulePreferences.KEY_CORNER_ARC_WIDTH_DP,
                ModulePreferences.coerceCornerArcWidthDp(cornerArcWidthDp),
            )
            .putInt(
                ModulePreferences.KEY_OUTSIDE_TAP_CLOSE_MODE,
                outsideTapCloseMode.storedValue,
            )
            .putBoolean(
                ModulePreferences.KEY_HANDLE_SWIPE_UP_TO_MINI_ENABLED,
                handleSwipeUpToMiniEnabled,
            )
            .putBoolean(ModulePreferences.KEY_LONG_PRESS_MUTE, longPressMuteEnabled)
            .putBoolean(ModulePreferences.KEY_RADIAL_VIBRATE_ENABLED, radialVibrateEnabled)
            .putInt(
                ModulePreferences.KEY_RADIAL_VIBRATE_STRENGTH,
                ModulePreferences.coerceRadialVibrateStrength(radialVibrateStrength),
            )
            .putBoolean(ModulePreferences.KEY_DIAGNOSTIC_LOGGING, diagnosticLogging)
            .putBoolean(ModulePreferences.KEY_FLOAT_KEEP_ALIVE, floatKeepAliveEnabled)
            .putBoolean(ModulePreferences.KEY_KEEP_AWAKE_ENABLED, keepAwakeEnabled)
        if (pinsSaved) {
            editor.putString(
                ModulePreferences.KEY_PINNED_TARGETS,
                PinnedTargetCodec.encodeList(pinnedTargets, ModulePreferences.MAX_OUTER_PINNED_STORED),
            )
        } else {
            editor.remove(ModulePreferences.KEY_PINNED_TARGETS)
        }
        if (innerPinsSaved) {
            editor.putString(
                ModulePreferences.KEY_INNER_PINNED_TARGETS,
                PinnedTargetCodec.encodeList(innerPinnedTargets, ModulePreferences.MAX_INNER_PINNED_STORED),
            )
        } else if (innerPinnedTargets.isEmpty()) {
            editor.remove(ModulePreferences.KEY_INNER_PINNED_TARGETS)
        }
        // 旧版曾写过 favorite_targets_v1（已废弃并入固定列表溢出），清掉避免残留。
        editor.remove("favorite_targets_v1")
        editor.remove(ModulePreferences.KEY_CORNER_PINS)
        return editor
    }

    companion object {
        fun readFrom(preferences: SharedPreferences): ModuleSettingsSnapshot {
            val enabled =
                preferences.getBoolean(
                    ModulePreferences.KEY_MODULE_ENABLED,
                    ModulePreferences.DEFAULT_ENABLED,
                )
            val leftEnabled =
                preferences.getBoolean(
                    ModulePreferences.KEY_LEFT_CORNER_ENABLED,
                    ModulePreferences.DEFAULT_CORNER_ENABLED,
                )
            val rightEnabled =
                preferences.getBoolean(
                    ModulePreferences.KEY_RIGHT_CORNER_ENABLED,
                    ModulePreferences.DEFAULT_CORNER_ENABLED,
                )
            val cornerArcLengthDp =
                ModulePreferences.coerceCornerArcLengthDp(
                    preferences.getInt(
                        ModulePreferences.KEY_CORNER_ARC_LENGTH_DP,
                        ModulePreferences.DEFAULT_CORNER_ARC_LENGTH_DP,
                    ),
                )
            val outsideTapCloseMode =
                OutsideTapCloseMode.fromStoredValue(
                    preferences.getInt(
                        ModulePreferences.KEY_OUTSIDE_TAP_CLOSE_MODE,
                        ModulePreferences.DEFAULT_OUTSIDE_TAP_CLOSE_MODE.storedValue,
                    ),
                )
            val handleSwipeUpToMiniEnabled =
                preferences.getBoolean(
                    ModulePreferences.KEY_HANDLE_SWIPE_UP_TO_MINI_ENABLED,
                    ModulePreferences.DEFAULT_HANDLE_SWIPE_UP_TO_MINI_ENABLED,
                )
            val hasTargets = preferences.contains(ModulePreferences.KEY_PINNED_TARGETS)
            val pinsSaved = hasTargets || preferences.contains(ModulePreferences.KEY_CORNER_PINS)
            val pins = if (hasTargets) {
                PinnedTargetCodec.decodeList(
                    preferences.getString(ModulePreferences.KEY_PINNED_TARGETS, "").orEmpty(),
                    ModulePreferences.MAX_OUTER_PINNED_STORED,
                )
            } else {
                PinnedTargetCodec.decodeLegacy(preferences.getString(ModulePreferences.KEY_CORNER_PINS, "").orEmpty())
            }
            val innerPinsSaved = preferences.contains(ModulePreferences.KEY_INNER_PINNED_TARGETS)
            val innerPins =
                if (innerPinsSaved) {
                    PinnedTargetCodec.decodeList(
                        preferences.getString(ModulePreferences.KEY_INNER_PINNED_TARGETS, "").orEmpty(),
                        ModulePreferences.MAX_INNER_PINNED_STORED,
                    )
                } else {
                    emptyList()
                }
            val bothCornersDisabled = !leftEnabled && !rightEnabled
            return ModuleSettingsSnapshot(
                enabled = enabled,
                leftCornerEnabled = if (bothCornersDisabled) true else leftEnabled,
                rightCornerEnabled = if (bothCornersDisabled) true else rightEnabled,
                cornerArcLengthDp = cornerArcLengthDp,
                cornerArcWidthDp = ModulePreferences.coerceCornerArcWidthDp(
                    preferences.getInt(ModulePreferences.KEY_CORNER_ARC_WIDTH_DP, ModulePreferences.DEFAULT_CORNER_ARC_WIDTH_DP),
                ),
                pinsSaved = pinsSaved,
                pinnedTargets = pins,
                innerPinsSaved = innerPinsSaved,
                innerPinnedTargets = innerPins,
                outsideTapCloseMode = outsideTapCloseMode,
                handleSwipeUpToMiniEnabled = handleSwipeUpToMiniEnabled,
                pauseInLandscape = preferences.getBoolean(
                    ModulePreferences.KEY_PAUSE_IN_LANDSCAPE,
                    ModulePreferences.DEFAULT_PAUSE_IN_LANDSCAPE,
                ),
                pauseInGameMode = preferences.getBoolean(
                    ModulePreferences.KEY_PAUSE_IN_GAME_MODE,
                    ModulePreferences.DEFAULT_PAUSE_IN_GAME_MODE,
                ),
                longPressMuteEnabled = preferences.getBoolean(
                    ModulePreferences.KEY_LONG_PRESS_MUTE,
                    ModulePreferences.DEFAULT_LONG_PRESS_MUTE,
                ),
                radialVibrateEnabled = preferences.getBoolean(
                    ModulePreferences.KEY_RADIAL_VIBRATE_ENABLED,
                    ModulePreferences.DEFAULT_RADIAL_VIBRATE_ENABLED,
                ),
                radialVibrateStrength = ModulePreferences.coerceRadialVibrateStrength(
                    preferences.getInt(
                        ModulePreferences.KEY_RADIAL_VIBRATE_STRENGTH,
                        ModulePreferences.DEFAULT_RADIAL_VIBRATE_STRENGTH,
                    ),
                ),
                diagnosticLogging = preferences.getBoolean(
                    ModulePreferences.KEY_DIAGNOSTIC_LOGGING,
                    ModulePreferences.DEFAULT_DIAGNOSTIC_LOGGING,
                ),
                floatKeepAliveEnabled = preferences.getBoolean(
                    ModulePreferences.KEY_FLOAT_KEEP_ALIVE,
                    ModulePreferences.DEFAULT_FLOAT_KEEP_ALIVE,
                ),
                keepAwakeEnabled = preferences.getBoolean(
                    ModulePreferences.KEY_KEEP_AWAKE_ENABLED,
                    ModulePreferences.DEFAULT_KEEP_AWAKE_ENABLED,
                ),
            )
        }
    }
}
