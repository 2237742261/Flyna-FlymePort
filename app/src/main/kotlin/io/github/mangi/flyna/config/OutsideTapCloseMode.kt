package io.github.mangi.flyna.config

/** 窗外短点击关闭协议；存储值属于已发布配置格式，不得改作其他含义。 */
internal enum class OutsideTapCloseMode(val storedValue: Int) {
    Disabled(0),
    SingleTap(1),
    DoubleTap(2),

    /**
     * 轻击横条：只认「点小窗底部横条」关闭，与单击/双击三选一。
     * 这一档不扩展触摸区（不做防穿透），窗外点击照常落到下层应用。
     */
    BottomTap(3),
    ;

    companion object {
        fun fromStoredValue(value: Int): OutsideTapCloseMode =
            entries.firstOrNull { it.storedValue == value } ?: Disabled
    }
}
