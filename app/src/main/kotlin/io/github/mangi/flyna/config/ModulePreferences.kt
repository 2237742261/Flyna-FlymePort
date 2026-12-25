package io.github.mangi.flyna.config

import io.github.mangi.flyna.BuildConfig

/** App 与 Hook 进程共享的框架配置协议；已发布的名称和类型不可随意复用。 */
internal object ModulePreferences {
    const val GROUP = "module_runtime"
    const val ACTION_PINNED_TARGETS_CHANGED =
        "${BuildConfig.APPLICATION_ID}.action.PINNED_TARGETS_CHANGED"
    const val EXTRA_PINNED_TARGETS = "pinned_targets"
    const val EXTRA_PINS_SAVED = "pins_saved"
    const val EXTRA_INNER_PINNED_TARGETS = "inner_pinned_targets"
    const val EXTRA_INNER_PINS_SAVED = "inner_pins_saved"
    const val EXTRA_MODULE_ENABLED = "module_enabled"
    /** system_server 侧检测到「压暗后又被点亮」，通知 SystemUI 弹常亮气泡。 */
    const val ACTION_KEEP_AWAKE_DIM_LIT = "${BuildConfig.APPLICATION_ID}.action.KEEP_AWAKE_DIM_LIT"
    const val ACTION_PANEL_SCALE = "${BuildConfig.APPLICATION_ID}.action.PANEL_SCALE"
    const val EXTRA_PANEL_SCALE = "panel_scale"
    const val KEY_PANEL_SCALE = "flyna_panel_scale"
    const val KEY_LONG_PRESS_MUTE = "mini_long_press_v1"
    const val KEY_RADIAL_VIBRATE_ENABLED = "radial_vibrate_enabled_v1"
    const val KEY_RADIAL_VIBRATE_STRENGTH = "radial_vibrate_strength_v1"
    const val KEY_DIAGNOSTIC_LOGGING = "diagnostic_logging_v1"
    const val KEY_FLOAT_KEEP_ALIVE = "float_keep_alive_v1"
    const val KEY_KEEP_AWAKE_ENABLED = "keep_awake_enabled_v1"
    const val DEFAULT_KEEP_AWAKE_ENABLED = false
    const val DEFAULT_FLOAT_KEEP_ALIVE = false
    const val DEFAULT_LONG_PRESS_MUTE = false
    const val DEFAULT_RADIAL_VIBRATE_ENABLED = false
    const val DEFAULT_RADIAL_VIBRATE_STRENGTH = 60
    const val MIN_RADIAL_VIBRATE_STRENGTH = 10
    const val MAX_RADIAL_VIBRATE_STRENGTH = 100
    const val DEFAULT_DIAGNOSTIC_LOGGING = false

    fun coerceRadialVibrateStrength(value: Int): Int =
        value.coerceIn(MIN_RADIAL_VIBRATE_STRENGTH, MAX_RADIAL_VIBRATE_STRENGTH)
    const val DEFAULT_PANEL_SCALE = 85
    const val MIN_PANEL_SCALE = 50
    const val MAX_PANEL_SCALE = 100
    const val KEY_MODULE_ENABLED = "enabled"
    const val KEY_LEFT_CORNER_ENABLED = "corner_left_enabled"
    const val KEY_RIGHT_CORNER_ENABLED = "corner_right_enabled"
    // 保留已发布的弧长存储名，升级不丢失用户设置。
    const val KEY_CORNER_ARC_LENGTH_DP = "corner_trigger_range_dp"
    const val KEY_CORNER_ARC_WIDTH_DP = "corner_arc_width_dp"
    const val KEY_PINNED_TARGETS = "corner_targets_v2"
    /** 内圈固定项（与外圈相互独立）。 */
    const val KEY_INNER_PINNED_TARGETS = "corner_inner_targets_v1"
    const val KEY_CORNER_PINS = "corner_pins_v1"
    const val KEY_OUTSIDE_TAP_CLOSE_MODE = "outside_tap_close_mode_v1"
    const val KEY_HANDLE_SWIPE_UP_TO_MINI_ENABLED = "handle_swipe_up_to_mini_enabled"
    const val KEY_PAUSE_IN_LANDSCAPE = "pause_in_landscape"
    const val KEY_PAUSE_IN_GAME_MODE = "pause_in_game_mode"
    const val DEFAULT_ENABLED = false
    const val DEFAULT_CORNER_ENABLED = true
    const val DEFAULT_CORNER_ARC_LENGTH_DP = 84
    const val DEFAULT_CORNER_ARC_WIDTH_DP = 12
    val DEFAULT_OUTSIDE_TAP_CLOSE_MODE = OutsideTapCloseMode.Disabled
    const val DEFAULT_HANDLE_SWIPE_UP_TO_MINI_ENABLED = true
    const val DEFAULT_PAUSE_IN_LANDSCAPE = true
    const val DEFAULT_PAUSE_IN_GAME_MODE = true
    const val MIN_CORNER_ARC_LENGTH_DP = 24
    const val MAX_CORNER_ARC_LENGTH_DP = 160
    const val MIN_CORNER_ARC_WIDTH_DP = 4
    const val MAX_CORNER_ARC_WIDTH_DP = 24
    /** 轮盘外圈显示上限。 */
    const val MAX_OUTER_PINNED_APPS = 6
    /** 轮盘内圈显示上限。 */
    const val MAX_INNER_PINNED_APPS = 5
    const val MAX_PINNED_APPS = MAX_OUTER_PINNED_APPS + MAX_INNER_PINNED_APPS
    /** 常用栏常驻：仅维护外圈轮盘溢出队列，上限 40。 */
    const val MAX_OUTER_COMMON_APPS = 40
    /** 外圈固定列表存储上限 = 轮盘前缀 + 常用队列。 */
    const val MAX_OUTER_PINNED_STORED = MAX_OUTER_PINNED_APPS + MAX_OUTER_COMMON_APPS
    /** 内圈只维护轮盘（常驻常用栏共用外圈队列）。 */
    const val MAX_INNER_PINNED_STORED = MAX_INNER_PINNED_APPS

    fun coerceCornerArcLengthDp(value: Int): Int =
        value.coerceIn(MIN_CORNER_ARC_LENGTH_DP, MAX_CORNER_ARC_LENGTH_DP)

    fun coerceCornerArcWidthDp(value: Int): Int =
        value.coerceIn(MIN_CORNER_ARC_WIDTH_DP, MAX_CORNER_ARC_WIDTH_DP)
}
