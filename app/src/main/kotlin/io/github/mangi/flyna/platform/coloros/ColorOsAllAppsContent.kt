package io.github.mangi.flyna.platform.coloros

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.drawable.toBitmap
import io.github.mangi.flyna.BuildConfig
import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.config.ModuleSettingsSnapshot
import io.github.mangi.flyna.config.PinnedTarget
import io.github.mangi.flyna.config.PinnedTargetCodec
import io.github.mangi.flyna.apps.splitPinnedForPanel
import io.github.mangi.flyna.framework.PinCommandReceiver
import io.github.mangi.flyna.gesture.CornerSide
import io.github.mangi.flyna.hook.ProcessConfiguration
import io.github.mangi.flyna.platform.Haptics
import io.github.mangi.flyna.window.AllAppsPanelGeometry
import java.lang.reflect.InvocationTargetException
import java.text.Collator
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 更多面板内容，排版/交互对齐 oupao-window 的 MorePanel：
 * - 顶部一行：标题「更多应用」 + 原地展开搜索框 + 搜索图标 + 管理/完成按钮；
 * - 滚动区：管理态显示「已添加（轮盘）」；内外圈都显示「常用」溢出队列；常态隐藏轮盘项目，只显示「常用」。
 * - 管理态可用顶栏「外圈/内圈」切换按钮选择编辑哪一圈；两圈各有自己的轮盘与常用。
 * - 应用 / 工具页按拼音首字母分组（# 置底），右侧竖直字母索引条可点/可拖。
 * - 管理模式下列表格右上角显示徽标：已在当前轮盘/常用红 −，可添加绿 +；互锁另一圈的条目灰化。
 *
 * 数据来源：工具/快捷方式来自智能侧边栏目录（唯一来源），应用来自 PackageManager。
 * 内外圈列表都是有序列：前 6/5 个上轮盘，余项为常用（上限 40）；轮盘移除一个时常用首项自然补位。
 */
internal class ColorOsAllAppsContent(
    context: Context,
    private val loader: ClassLoader,
    target: ColorOsSidebarVisualTarget?,
    private val configuration: ProcessConfiguration,
    private val panelLeft: Boolean? = null,
    panelRing: Int = ColorOsSidebarTarget.RING_OUTER,
) {
    private val context = context.applicationContext
    private val target = target

    /** 点击任何条目（工具/应用/最近）都先走这里：端点接到窗口的 beginItemClick，
     *  先收起面板再执行启动。0.4.39 曾只对工具走这条，导致点应用后更多面板不关闭。 */
    @Volatile
    var toolLaunchHook: (() -> Unit) -> Unit = { it() }

    // ---- 原生侧栏单例：仅用于就绪/显隐/贴边判断（17.13 把 INSTANCE 改为字段 a，主视图改为字段 b）
    private val handlerClass = loader.loadClass(HANDLER_CLASS)
    private val mainField = handlerClass.getFieldOrNull("b")
    private val mainClass = loader.loadClass(MAIN_CLASS)
    private val userClass = loader.loadClass(USER_CLASS)
    private val getState = mainClass.getMethod("getMState")
    private val getLeft = mainClass.getMethod("getMIsLeft")
    private val getUser = mainClass.getMethod("getMPanel")
    private val getColor = userClass.getMethod("getUserPanelBgColor")
    private val cardClass = loader.loadClass(CARD_CLASS)
    private val sidebarBlur = ColorOsSidebarBlur(target?.blur)

    private val entries = ColorOsSidebarEntries(context, loader)
    private val freeformLauncher by lazy { ColorOsFreeformLauncher(context) }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Flyna-PanelCatalog").apply { isDaemon = true }
    }

    private var closed = false
    private var loading = false
    private var appDataLoaded = false
    private var closeAction: (() -> Unit)? = null
    private var card: FrameLayout? = null
    private var blur: ColorOsSidebarBlur.Session? = null
    private var blurView: View? = null
    private var blurPrepared = false

    /** 卡片底色：深色模式跟随轮盘深色配色；浅色模式沿用原厂用户面板色，拿不到用主题属性兜底。 */
    private val panelBgColor: Int by lazy {
        if (isNightMode()) {
            // 与轮盘深色「更多」按钮同色系（RadialOverlayColors.Dark.panelSurface）。
            0xFF242427.toInt()
        } else {
            val user = mainField?.get(null)?.let { runCatching { getUser.invoke(it) }.getOrNull() }
            user?.let { runCatching { getColor.invoke(it) as Int }.getOrNull() } ?: defaultCardColor()
        }
    }

    private fun isNightMode(): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /**
     * 面板圆角：取智能侧边栏「全部应用」面板同款圆角（原厂 dimen all_app_panel_smooth_corner_design，
     * 32dp），CUOICardView.setRadius 与 GradientDrawable 都用像素值。取不到才用 32dp 兜底。
     */
    private val panelRadius: Float by lazy {
        val fromOem = dimension("all_app_panel_smooth_corner_design", 32).toFloat()
        if (fromOem > 0f) fromOem else dp(32).toFloat()
    }

    /** 原厂上下文（主题/资源），用于取原厂尺寸与字符串。 */
    private val nativeContext: Context? by lazy { themedNativeContext() }

    /** 当前编辑的圈：更多面板每次打开默认外圈；管理态可用顶部「外圈/内圈」切换。 */
    private var ring: Int = PinCommandReceiver.RING_OUTER

    private var allItems: List<PanelItem> = emptyList()
    private var activeQuery: String = ""
    private var tab: Int = 0
    private var appMgr: Boolean = false
    private var searchShown: Boolean = false
    private var pinnedHeaderView: View? = null

    /** 外圈 / 内圈固定列表任一变化都要重画。 */
    private var lastPinnedState: Pair<List<PinnedTarget>, List<PinnedTarget>>? = null
    private val pinObserver: (ModuleSettingsSnapshot) -> Unit = { snapshot ->
        val next = snapshot.pinnedTargets to snapshot.innerPinnedTargets
        if (next != lastPinnedState) {
            lastPinnedState = next
            mainHandler.post { if (!closed) rebuildList() }
        }
    }

    /** 「管理」模式期间由 system_server 绑定 Flyna 的 PinSessionService 保活；内容侧只把开关通知给端点。 */
    var pinSessionHook: (Boolean) -> Unit = {}
    private var pinSessionActive = false

    /** 管理模式下长按拖动排序：当前拖动网格的格子、整体顺序、所属圈与起始偏移。 */
    private var activeDragGrid: DragGrid? = null
    private var dragFromIndex = -1
    private var dragToIndex = -1
    private var dragHighlightView: View? = null

    private class DragGrid(
        val cells: ArrayList<View> = ArrayList(),
        val order: List<PinnedTarget>,
        val ring: Int,
        val offset: Int,
    )

    // ---- UI
    private lateinit var titleView: TextView
    private lateinit var searchInput: EditText
    private lateinit var searchButton: ImageView
    private lateinit var manageButton: TextView
    /** 管理态显示的内外圈切换标签（外圈/内圈）。 */
    private lateinit var ringToggleButton: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var contentView: LinearLayout
    private lateinit var railView: LinearLayout
    private lateinit var railBubble: TextView
    private lateinit var emptyView: TextView

    val view: FrameLayout = buildPanel()

    private fun fg(): Int {
        val color = panelBgColor
        val luminance = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0
        return if (luminance < 0.5) 0xFFF5F5F5.toInt() else 0xFF1A1A1A.toInt()
    }

    private fun fgSub(): Int = (fg() and 0x00FFFFFF) or 0x99000000.toInt()

    private fun accent(): Int = if (isNightMode()) 0xFF5B8CFF.toInt() else 0xFF2F6BFF.toInt()

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private fun buildPanel(): FrameLayout {
        val root = FrameLayout(context)

        // top row: 标题 / 搜索输入（原地展开）/ 搜索图标 / 管理
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(12), dp(12), dp(2))
        }
        titleView = TextView(context).apply {
            text = "更多应用"
            textSize = 17f
            setTextColor(fg())
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        topRow.addView(titleView)

        searchInput = EditText(context).apply {
            hint = "搜索应用 / 工具"
            textSize = 15f
            isSingleLine = true
            setTextColor(fg())
            setHintTextColor(fgSub())
            background = null
            setPadding(0, dp(2), dp(8), dp(2))
            visibility = View.GONE
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    applyFilter(s?.toString().orEmpty())
                }
            })
        }
        topRow.addView(searchInput)

        searchButton = ImageView(context).apply {
            val icon: Drawable? = runCatching {
                context.getDrawable(android.R.drawable.ic_menu_search)
            }.getOrNull()
            setImageDrawable(icon)
            if (icon != null) setColorFilter(fg())
            val size = dp(19) + dp(10)
            layoutParams = LinearLayout.LayoutParams(size, size).apply { rightMargin = dp(6) }
            isClickable = true
            setPadding(dp(4), dp(4), dp(4), dp(4))
            setOnClickListener { if (searchShown) closeSearch() else openSearch() }
        }
        topRow.addView(searchButton)

        // 管理态才显示的「外圈 / 内圈」切换：内外圈共用同一个更多面板，靠它决定编辑哪一圈。
        ringToggleButton = TextView(context).apply {
            text = ringToggleLabel()
            textSize = 13f
            setTextColor(fg())
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor((fg() and 0x00FFFFFF) or 0x1A000000)
            }
            isClickable = true
            visibility = if (appMgr) View.VISIBLE else View.GONE
            setOnClickListener { switchRing() }
        }
        topRow.addView(
            ringToggleButton,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { rightMargin = dp(8) },
        )

        manageButton = TextView(context).apply {
            text = if (appMgr) "完成" else "管理"
            textSize = 15f
            setTextColor(accent())
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(10), dp(18), dp(10))
            minWidth = dp(72)
            minimumHeight = dp(44)
            isClickable = true
            setOnClickListener { toggleManage() }
        }
        topRow.addView(manageButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        scrollView = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
            )
        }
        contentView = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(24), dp(10))
        }
        scrollView.addView(
            contentView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        emptyView = TextView(context).apply {
            text = "无结果"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(fgSub())
            setPadding(0, dp(28), 0, dp(28))
            visibility = View.GONE
        }
        contentView.addView(emptyView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        column.addView(topRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(scrollView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        railView = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        root.addView(
            railView,
            FrameLayout.LayoutParams(dp(22), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                rightMargin = dp(3)
            },
        )
        // 字母索引拖动时的放大气泡，显示当前划到的字母。
        railBubble = TextView(context).apply {
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(accent())
            }
            elevation = dp(8).toFloat()
            visibility = View.GONE
        }
        root.addView(
            railBubble,
            FrameLayout.LayoutParams(dp(46), dp(46)).apply {
                gravity = Gravity.TOP or Gravity.LEFT
            },
        )
        return root
    }

    private fun openSearch() {
        if (closed) return
        searchShown = true
        titleView.visibility = View.GONE
        searchInput.visibility = View.VISIBLE
        searchInput.requestFocus()
        mainHandler.postDelayed({
            if (closed || !searchShown || searchInput.windowToken == null) return@postDelayed
            runCatching {
                val imm = context.getSystemService(InputMethodManager::class.java)
                imm?.showSoftInput(searchInput, InputMethodManager.SHOW_FORCED)
            }
        }, 60L)
    }

    private fun closeSearch() {
        searchShown = false
        runCatching {
            context.getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(searchInput.windowToken, 0)
        }
        runCatching { searchInput.clearFocus() }
        if (searchInput.text?.isNotEmpty() == true) {
            searchInput.setText("")
        }
        if (activeQuery.isNotEmpty()) {
            activeQuery = ""
            rebuildList()
        }
        searchInput.visibility = View.GONE
        titleView.visibility = View.VISIBLE
    }

    private fun toggleManage() {
        if (closed) return
        appMgr = !appMgr
        if (appMgr) {
            ring = PinCommandReceiver.RING_OUTER
            beginPinSession()
        } else endPinSession()
        manageButton.text = if (appMgr) "完成" else "管理"
        if (::ringToggleButton.isInitialized) {
            ringToggleButton.visibility = if (appMgr) View.VISIBLE else View.GONE
            ringToggleButton.text = ringToggleLabel()
        }
        rebuildList()
        Log.i(TAG, "MANAGE_MODE appMgr=" + appMgr + " ring=" + ring)
    }

    private fun ringToggleLabel(): String =
        if (ring == PinCommandReceiver.RING_INNER) "内圈" else "外圈"

    /** 管理态切换编辑的圈：外圈（轮盘+常用）↔ 内圈（只有轮盘）。 */
    private fun switchRing() {
        if (closed || !appMgr) return
        ring = if (ring == PinCommandReceiver.RING_INNER) PinCommandReceiver.RING_OUTER
        else PinCommandReceiver.RING_INNER
        ringToggleButton.text = ringToggleLabel()
        Haptics.tick(context, ModulePreferences.coerceRadialVibrateStrength(configuration.snapshot.radialVibrateStrength))
        rebuildList()
        Log.i(TAG, "RING_SWITCH ring=" + ring)
    }

    /**
     * 进入「管理」时请 system_server 绑定 Flyna App 的 PinSessionService：system_server 不受
     * 跨应用可见性/后台拉起限制，绑定会静默拉起 App 进程并保活 —— 之后面板点的 ±/排序广播
     * 直接送达 App，不用用户先把 App 放后台。点「完成」或关闭面板时解绑，App 自行退出。
     */
    private fun beginPinSession() {
        if (pinSessionActive) return
        pinSessionActive = true
        try {
            pinSessionHook(true)
        } catch (exception: RuntimeException) {
            Log.w(TAG, "PIN_SESSION_NOTIFY_FAILED", exception)
        }
        Log.i(TAG, "PIN_SESSION_REQUEST active=true ring=" + ring)
    }

    private fun endPinSession() {
        if (!pinSessionActive) return
        pinSessionActive = false
        try {
            pinSessionHook(false)
        } catch (exception: RuntimeException) {
            Log.w(TAG, "PIN_SESSION_NOTIFY_FAILED", exception)
        }
        Log.i(TAG, "PIN_SESSION_REQUEST active=false ring=" + ring)
    }

    fun ready(): Boolean = view.childCount > 0 && mainField?.get(null) != null

    fun sidebarHidden(): Boolean =
        (mainField?.get(null)?.let { getState.invoke(it) } as? Enum<*>)?.name == "FLOAT_BAR_SHOWING"

    /** 面板贴哪一侧：优先跟本次呼出侧一致，取不到才回退原厂值。 */
    fun leftSide(): Boolean =
        panelLeft ?: (mainField?.get(null)?.let { getLeft.invoke(it) as Boolean } ?: false)

    fun startLoading() {
        if (closed || loading) return
        loading = true
        val cached = cachedData
        if (cached != null) {
            Log.i(TAG, "PANEL_CACHE_HIT")
            allItems = cached
            rebuildList()
            appDataLoaded = true
        }
        executor.execute {
            val catalog = try { loadCatalog() } catch (t: Throwable) {
                Log.w(TAG, "CATALOG_FAILED", t); emptyList()
            }
            Log.i(TAG, "PANEL_DATA items=" + catalog.size)
            mainHandler.post {
                if (closed) return@post
                cachedData = catalog
                val changed = cached == null || !sameItems(cached, catalog)
                if (changed) {
                    allItems = catalog
                    rebuildList()
                }
                appDataLoaded = true
                loading = false
            }
        }
    }

    private fun sameItems(a: List<PanelItem>, b: List<PanelItem>): Boolean =
        a.size == b.size && a.indices.all { i ->
            val x = a[i]; val y = b[i]
            x.target == y.target && x.label == y.label && x.isTool == y.isTool
        }

    fun refresh() {
        if (closed || !appDataLoaded) return
        appDataLoaded = false
        startLoading()
    }

    @Suppress("UNUSED_PARAMETER")
    fun bindAdapter(adapter: Any, onClick: (Boolean, () -> Unit) -> Unit) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun onBindHeaderViewHolder(adapter: Any, holder: Any, position: Int) = Unit

    fun bindClose(action: () -> Unit) {
        if (closed) return
        closeAction = action
    }

    fun leaveSearch(): Boolean {
        if (!searchShown && activeQuery.isEmpty()) return false
        closeSearch()
        return true
    }

    /** 窗口收起时调用：退出搜索状态并收起输入法，下次打开回到正常列表。 */
    fun clearFocusForClose() {
        if (::searchInput.isInitialized) {
            runCatching {
                if (searchShown || activeQuery.isNotEmpty() || searchInput.text?.isNotEmpty() == true) {
                    closeSearch()
                }
                searchInput.clearFocus()
            }
        }
    }

    /** 搜索框展开或有搜索词：此时认为正在用输入法搜索，外部点击/失焦不要收起面板。 */
    fun isSearchActive(): Boolean = searchShown || activeQuery.isNotEmpty()

    init {
        configuration.observe(pinObserver)
    }

    private fun pinnedTargetsNow(ringValue: Int = ring): List<PinnedTarget> =
        if (ringValue == PinCommandReceiver.RING_INNER) configuration.snapshot.innerPinnedTargets
        else configuration.snapshot.pinnedTargets

    /** 该圈固定列表的存储上限（外圈=轮盘 6 + 常用 40；内圈只有轮盘 5）。 */
    private fun storedLimit(ringValue: Int = ring): Int =
        if (ringValue == PinCommandReceiver.RING_INNER) ModulePreferences.MAX_INNER_PINNED_STORED
        else ModulePreferences.MAX_OUTER_PINNED_STORED

    private fun wheelLimit(ringValue: Int = ring): Int =
        if (ringValue == PinCommandReceiver.RING_INNER) ModulePreferences.MAX_INNER_PINNED_APPS
        else ModulePreferences.MAX_OUTER_PINNED_APPS

    private fun toast(text: String) {
        runCatching { Toast.makeText(context, text, Toast.LENGTH_SHORT).show() }
    }

    private fun sendPinToggle(target: PinnedTarget, ringValue: Int = ring) {
        val intent = Intent(PinCommandReceiver.ACTION_PIN_TOGGLE).apply {
            setPackage(BuildConfig.APPLICATION_ID)
            // 显式组件才能送达未驻留的 App 进程；只 setPackage 算隐式广播会被丢。
            component = ComponentName(BuildConfig.APPLICATION_ID, PinCommandReceiver.COMPONENT_CLASS)
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND)
            putExtra(PinCommandReceiver.EXTRA_TARGET, PinnedTargetCodec.encode(target))
            putExtra(PinCommandReceiver.EXTRA_RING, ringValue)
        }
        try {
            context.sendBroadcast(intent)
            Log.i(TAG, "PIN_TOGGLE_SENT ring=" + ringValue + " target=" + PinnedTargetCodec.encode(target))
        } catch (exception: RuntimeException) {
            Log.w(TAG, "PIN_TOGGLE_SEND_FAILED", exception)
        }
    }

    private fun sendPinReorder(order: List<PinnedTarget>, ringValue: Int = ring) {
        val encoded = PinnedTargetCodec.encodeList(order, storedLimit(ringValue))
        val intent = Intent(PinCommandReceiver.ACTION_PIN_REORDER).apply {
            setPackage(BuildConfig.APPLICATION_ID)
            component = ComponentName(BuildConfig.APPLICATION_ID, PinCommandReceiver.COMPONENT_CLASS)
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES or Intent.FLAG_RECEIVER_FOREGROUND)
            putExtra(PinCommandReceiver.EXTRA_ORDER, encoded)
            putExtra(PinCommandReceiver.EXTRA_RING, ringValue)
        }
        try {
            context.sendBroadcast(intent)
            Log.i(TAG, "PIN_REORDER_SENT ring=" + ringValue + " n=" + order.size)
        } catch (exception: RuntimeException) {
            Log.w(TAG, "PIN_REORDER_SEND_FAILED", exception)
        }
    }

    /** 当前圈：轮盘前缀 + 常用队列（常用上限 MAX_OUTER_COMMON_APPS，外圈专用）。内圈只维护轮盘 5 个。 */
    private fun togglePin(target: PinnedTarget, ringValue: Int = ring) {
        if (closed) return
        val pinned = pinnedTargetsNow(ringValue)
        Log.i(TAG, "PIN_TOGGLE_REQUEST ring=" + ringValue + " app=" + (target is PinnedTarget.App) +
            " size=" + pinned.size + " stored=" + storedLimit(ringValue) + " target=" + PinnedTargetCodec.encode(target))
        if (target !in pinned) {
            if (target in otherRingTargets(ringValue)) {
                Haptics.tick(context, ModulePreferences.coerceRadialVibrateStrength(configuration.snapshot.radialVibrateStrength))
                toast("已在另一圈，不能重复加入")
                Log.i(TAG, "PIN_WHEEL_BLOCKED_OTHER_RING target=" + target + " ring=" + ringValue)
                return
            }
            val maxCount = storedLimit(ringValue)
            if (pinned.size >= maxCount) {
                Haptics.tick(context, ModulePreferences.coerceRadialVibrateStrength(configuration.snapshot.radialVibrateStrength))
                toast(
                    if (ringValue == PinCommandReceiver.RING_INNER) "内圈轮盘已满（最多 " + ModulePreferences.MAX_INNER_PINNED_APPS + " 个）"
                    else "常用已满（最多 " + ModulePreferences.MAX_OUTER_COMMON_APPS + " 个）",
                )
                Log.i(TAG, "PIN_TOGGLE_LIMIT size=" + pinned.size + " max=" + maxCount + " ring=" + ringValue)
                return
            }
        }
        sendPinToggle(target, ringValue)
    }

    private fun otherRingTargets(ringValue: Int = ring): List<PinnedTarget> =
        if (ringValue == PinCommandReceiver.RING_INNER) configuration.snapshot.pinnedTargets
        else configuration.snapshot.innerPinnedTargets

    private fun applyFilter(query: String) {
        if (activeQuery == query) return
        activeQuery = query
        rebuildList()
    }

    private val letterCache = HashMap<String, String>()

    private fun letterOf(label: String): String {
        val trimmed = label.trim()
        if (trimmed.isEmpty()) return "#"
        val c = trimmed[0]
        if (c in 'A'..'Z' || c in 'a'..'z') return c.uppercaseChar().toString()
        if (c in '0'..'9') return "#"
        letterCache[trimmed]?.let { return it }
        val letter = try {
            val transliterator = android.icu.text.Transliterator.getInstance("Han-Latin")
            val latin = transliterator.transliterate(c.toString())
            latin.firstOrNull { it in 'A'..'Z' || it in 'a'..'z' }?.uppercaseChar()?.toString() ?: "#"
        } catch (_: Throwable) {
            "#"
        }
        letterCache[trimmed] = letter
        return letter
    }

    private fun rebuildList() {
        if (closed) return
        val snapshot = configuration.snapshot
        val ringPins = if (ring == PinCommandReceiver.RING_INNER) snapshot.innerPinnedTargets else snapshot.pinnedTargets
        val query = activeQuery.trim()

        contentView.removeAllViews()
        contentView.addView(emptyView)
        // 拖动序列和页面列表每次从当前有序配置重建；轮盘是固定前缀，外圈余项就是常用队列。
        activeDragGrid = null
        pinnedHeaderView = null
        dragFromIndex = -1
        dragToIndex = -1
        dragHighlightView = null

        // 常用栏常驻：只取外圈列表超出轮盘前缀的部分，不随内外圈切换变化。
        val outerSections = splitPinnedForPanel(
            snapshot.pinnedTargets,
            wheelLimit = ModulePreferences.MAX_OUTER_PINNED_APPS,
            showCommon = true,
        )
        val wheelItems = if (query.isEmpty()) {
            ringPins.take(wheelLimit())
                .mapNotNull { target -> allItems.firstOrNull { it.target == target } }
        } else emptyList()
        val commonItems = if (query.isEmpty()) {
            outerSections.common.mapNotNull { target -> allItems.firstOrNull { it.target == target } }
        } else emptyList()

        // 管理态显示轮盘前缀；常态隐藏轮盘项，只展示常驻常用。
        if (query.isEmpty() && appMgr) {
            val wheelHeader = sectionTitle("已添加（轮盘）")
            pinnedHeaderView = wheelHeader
            contentView.addView(wheelHeader)
            if (wheelItems.isEmpty()) {
                contentView.addView(hintText("在下方点击图标加入轮盘"))
            } else {
                addGrid(wheelItems, CellKind.WheelPinned)
                contentView.addView(hintText("长按可拖动排序"))
            }
        }
        if (query.isEmpty()) {
            val commonHeader = sectionTitle("常用")
            if (!appMgr) pinnedHeaderView = commonHeader
            contentView.addView(commonHeader)
            if (commonItems.isEmpty()) {
                if (appMgr) {
                    contentView.addView(
                        hintText(
                            if (snapshot.pinnedTargets.size >= ModulePreferences.MAX_OUTER_PINNED_APPS)
                                "外圈轮盘已满，继续添加的应用和工具会放到这里"
                            else "外圈轮盘达到上限后的条目会放到这里"
                        ),
                    )
                } else {
                    contentView.addView(hintText("暂无常用项目"))
                }
            } else {
                addGrid(
                    commonItems,
                    if (appMgr) CellKind.CommonPinned else CellKind.ListItem,
                )
                if (appMgr) {
                    contentView.addView(
                        hintText(
                            "常驻 " + outerSections.common.size + "/" + ModulePreferences.MAX_OUTER_COMMON_APPS +
                                "（不随内外圈切换）；外圈轮盘空出位置时首项自动补入，长按可排序"
                        ),
                    )
                }
            }
        }

        // ---- tabs 应用 / 工具
        val tabRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val tabApp = tabPill("应用", tab == 0).apply {
            setOnClickListener { tab = 0; rebuildList() }
        }
        val tabTool = tabPill("工具", tab == 1).apply {
            setOnClickListener { tab = 1; rebuildList() }
        }
        tabRow.addView(tabApp, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(6) })
        tabRow.addView(tabTool, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(6) })
        contentView.addView(tabRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8); bottomMargin = dp(4)
        })

        // ---- 数据拆分（轮盘/常用项保留在顶部对应分区；下方应用/工具列表仍显示全部条目）
        val apps = ArrayList<PanelItem>()
        val tools = ArrayList<PanelItem>()
        for (item in allItems) {
            if (query.isNotEmpty() && !item.label.contains(query, ignoreCase = true) &&
                !item.key.contains(query, ignoreCase = true)
            ) continue
            if (item.isTool) tools += item else apps += item
        }
        val collator = Collator.getInstance(Locale.getDefault())
        val comparator = Comparator<PanelItem> { a, b ->
            val la = letterOf(a.label); val lb = letterOf(b.label)
            val ka = (if (la == "#") "ZZZ" else la) + "\u0002" + a.label
            val kb = (if (lb == "#") "ZZZ" else lb) + "\u0002" + b.label
            val c = ka.compareTo(kb, ignoreCase = true)
            if (c != 0) c else collator.compare(a.label, b.label)
        }
        apps.sortWith(comparator)
        tools.sortWith(comparator)

        // ---- 字母分组
        val firstHeader = LinkedHashMap<String, View>()
        val currentTabItems = if (query.isNotEmpty()) {
            (apps + tools).sortedWith(comparator)
        } else if (tab == 0) apps else tools
        var index = 0
        while (index < currentTabItems.size) {
            val chunk = ArrayList<PanelItem>()
            val letter = letterOf(currentTabItems[index].label)
            while (index < currentTabItems.size && letterOf(currentTabItems[index].label) == letter) {
                chunk += currentTabItems[index]
                index++
            }
            val header = sectionTitle(letter)
            firstHeader[letter] = header
            contentView.addView(header)
            addGrid(chunk, CellKind.ListItem)
        }
        if ((apps.isEmpty() && tools.isEmpty()) && (query.isNotEmpty() || allItems.isEmpty())) {
            emptyView.visibility = View.VISIBLE
        } else {
            emptyView.visibility = View.GONE
        }

        buildRail(
            firstHeader,
            hasPinned = query.isEmpty(),
        )
        Log.i(TAG, "PANEL_RENDER wheel=" + wheelItems.size + " common=" + commonItems.size +
            " apps=" + apps.size + " tools=" + tools.size + " query=" + query + " tab=" + tab + " mgr=" + appMgr)
    }

    private fun hintText(text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 11f
        setTextColor(fgSub())
        setPadding(dp(2), dp(2), 0, dp(6))
    }

    /** 右侧字母索引条：点或顺着竖条滑动都能滚动到对应字母分组（★=已添加）。 */
    private fun buildRail(firstHeader: LinkedHashMap<String, View>, hasPinned: Boolean) {
        railView.removeAllViews()
        val entries = ArrayList<RailEntry>()
        if (hasPinned) pinnedHeaderView?.let { entries += RailEntry("★", it) }
        for (ch in "ABCDEFGHIJKLMNOPQRSTUVWXYZ#") {
            val letter = ch.toString()
            firstHeader[letter]?.let { entries += RailEntry(letter, it) }
        }
        if (entries.isEmpty()) return
        railBubble.visibility = View.GONE
        val available = (context.resources.displayMetrics.heightPixels * 0.45f).toInt().coerceAtLeast(dp(140))
        val itemHeight = (available / entries.size).coerceIn(dp(7), dp(13))
        val dots = ArrayList<TextView>()
        for (entry in entries) {
            val dot = TextView(context).apply {
                text = entry.label
                textSize = 10f
                gravity = Gravity.CENTER
                setTextColor(fgSub())
                isClickable = false
                isFocusable = false
            }
            railView.addView(dot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, itemHeight))
            dots += dot
        }
        var lastIndex = -1
        fun clearDots() {
            dots.forEach { dot ->
                dot.setTextColor(fgSub())
                dot.setTypeface(null, Typeface.NORMAL)
                dot.background = null
            }
        }
        fun mark(index: Int) {
            if (index == lastIndex) return
            lastIndex = index
            dots.forEachIndexed { i, dot ->
                val selected = i == index
                dot.setTextColor(if (selected) Color.WHITE else fgSub())
                dot.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
                dot.background = if (selected) GradientDrawable().apply {
                    cornerRadius = dp(5).toFloat()
                    setColor(accent())
                } else null
            }
            railBubble.text = entries[index].label
            railBubble.visibility = View.VISIBLE
            scrollToView(entries[index].target, smooth = false)
            Haptics.tick(
                context,
                ModulePreferences.coerceRadialVibrateStrength(configuration.snapshot.radialVibrateStrength),
            )
        }
        railView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    val idx = (event.y / itemHeight.toFloat()).toInt().coerceIn(0, entries.size - 1)
                    mark(idx)
                    moveRailBubble(event.rawX, event.rawY)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    lastIndex = -1
                    railBubble.visibility = View.GONE
                    clearDots()
                    true
                }
                else -> false
            }
        }
    }

    private class RailEntry(val label: String, val target: View)

    /** 字母气泡跟随手指，但整体向左上偏移一点，避免被手指挡住。 */
    private fun moveRailBubble(rawX: Float, rawY: Float) {
        val root = view
        if (root.width <= 0 || root.height <= 0) return
        val location = IntArray(2)
        root.getLocationOnScreen(location)
        val bubbleSize = railBubble.width.takeIf { it > 0 } ?: dp(46)
        val offsetX = dp(40)
        val offsetY = dp(18)
        val desiredX = rawX - location[0] - offsetX - bubbleSize / 2f
        val desiredY = rawY - location[1] - offsetY - bubbleSize / 2f
        val maxX = (root.width - bubbleSize).coerceAtLeast(0).toFloat()
        val maxY = (root.height - bubbleSize).coerceAtLeast(0).toFloat()
        railBubble.x = desiredX.coerceIn(0f, maxX)
        railBubble.y = desiredY.coerceIn(0f, maxY)
    }

    private fun scrollToView(targetView: View, smooth: Boolean = true) {
        var top = targetView.top
        var parent = targetView.parent as? View
        while (parent != null && parent !== contentView) {
            top += parent.top
            parent = parent.parent as? View
        }
        val target = top.coerceAtLeast(0)
        if (smooth) scrollView.smoothScrollTo(0, target) else scrollView.scrollTo(0, target)
    }

    private fun sectionTitle(text: String): TextView = TextView(context).apply {
        this.text = text
        textSize = 12f
        setTextColor(fgSub())
        setPadding(0, dp(12), 0, dp(2))
    }

    private fun tabPill(text: String, active: Boolean): TextView = TextView(context).apply {
        this.text = text
        textSize = 13f
        gravity = Gravity.CENTER
        setPadding(0, dp(8), 0, dp(8))
        setTextColor(if (active) fg() else fgSub())
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(if (active) (fg() and 0x00FFFFFF) or 0x1A000000 else (fg() and 0x00FFFFFF) or 0x0A000000)
        }
        isClickable = true
    }

    private enum class CellKind { ListItem, WheelPinned, CommonPinned }

    /**
     * 格子：管理模式下右上角徽标 —— 当前圈已固定红 −，否则绿 +；点击增删不启动。
     * 内外圈互锁：已固定在另一圈的条目在管理态灰化（图标去色变淡、不显示 +），一眼看出加不上。
     */
    private fun cellFor(item: PanelItem, kind: CellKind): View {
        val ringPins = pinnedTargetsNow()
        val onOtherRing = item.target in otherRingTargets()
        return when (kind) {
            CellKind.WheelPinned -> buildCell(
                label = item.label,
                icon = item.icon,
                badge = if (appMgr) '-' else null,
                onClick = {
                    if (appMgr) togglePin(item.target) else toolLaunchHook { item.launch() }
                },
            )
            CellKind.CommonPinned -> buildCell(
                label = item.label,
                icon = item.icon,
                badge = if (appMgr) '-' else null,
                onClick = {
                    // 常用栏常驻属于外圈队列：即使当前切到内圈，这里的 − 也是从外圈队列移除。
                    if (appMgr) togglePin(item.target, PinCommandReceiver.RING_OUTER) else toolLaunchHook { item.launch() }
                },
            )
            CellKind.ListItem -> {
                val lockedElsewhere = appMgr && onOtherRing
                buildCell(
                    label = item.label,
                    icon = item.icon,
                    badge = when {
                        !appMgr -> null
                        lockedElsewhere -> null
                        item.target in ringPins -> '-'
                        else -> '+'
                    },
                    muted = lockedElsewhere,
                    onClick = {
                        if (appMgr) togglePin(item.target) else toolLaunchHook { item.launch() }
                    },
                )
            }
        }
    }

    private fun buildCell(
        label: String,
        icon: Bitmap,
        badge: Char?,
        muted: Boolean = false,
        onClick: () -> Unit,
    ): View {
        val iconSize = dp(42)
        val cellHeight = iconSize + dp(30)
        val box = FrameLayout(context).apply {
            isClickable = true
            setOnClickListener { if (!closed) onClick() }
            layoutParams = LinearLayout.LayoutParams(0, cellHeight, 1f)
        }
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(2), 0, dp(1))
        }
        cell.addView(
            ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageBitmap(icon)
                if (muted) {
                    // 互锁灰化：去色 + 变淡，图标本身大小不变，只是看起来"不可用"。
                    colorFilter = ColorMatrixColorFilter(
                        ColorMatrix().apply { setSaturation(0f) },
                    )
                    alpha = 0.38f
                }
            },
            LinearLayout.LayoutParams(iconSize, iconSize),
        )
        cell.addView(TextView(context).apply {
            text = label
            textSize = 11f
            setTextColor(fgSub())
            alpha = if (muted) 0.55f else 1f
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
            setPadding(dp(2), dp(6), dp(2), dp(1))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(cell, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        if (badge != null) {
            val badgeView = TextView(context).apply {
                text = badge.toString()
                textSize = 11f
                setTextColor(0xFFFFFFFF.toInt())
                gravity = Gravity.CENTER
                includeFontPadding = false
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (badge == '-') 0xFFFF3B30.toInt() else 0xFF34C759.toInt())
                }
            }
            box.addView(
                badgeView,
                FrameLayout.LayoutParams(dp(15), dp(15)).apply {
                    gravity = Gravity.TOP or Gravity.END
                    topMargin = dp(1)
                    rightMargin = dp(4)
                },
            )
        }
        return box
    }

    /** 每个 4 列一排的网格，用 LinearLayout 行承载，格子等宽；管理态轮盘/常用网格各自支持拖动排序。 */
    private fun addGrid(items: List<PanelItem>, kind: CellKind) {
        val dragGrid = if (appMgr) {
            when (kind) {
                CellKind.WheelPinned -> DragGrid(
                    order = if (ring == PinCommandReceiver.RING_INNER) configuration.snapshot.innerPinnedTargets
                    else configuration.snapshot.pinnedTargets,
                    ring = ring,
                    offset = 0,
                )
                CellKind.CommonPinned -> DragGrid(
                    order = configuration.snapshot.pinnedTargets,
                    ring = PinCommandReceiver.RING_OUTER,
                    offset = ModulePreferences.MAX_OUTER_PINNED_APPS,
                )
                else -> null
            }
        } else null
        var index = 0
        while (index < items.size) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (col in 0 until GRID_COLUMNS) {
                val cellIndex = index + col
                val item = items.getOrNull(cellIndex)
                if (item != null) {
                    val view = cellFor(item, kind)
                    if (dragGrid != null) {
                        dragGrid.cells += view
                        attachDragSort(view, cellIndex, dragGrid)
                    }
                    row.addView(view)
                } else {
                    row.addView(View(context), LinearLayout.LayoutParams(0, dp(1), 1f))
                }
            }
            contentView.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            index += GRID_COLUMNS
        }
    }

    // ---- 管理模式下长按拖动排序（轮盘行/常驻常用各自在自己的序列内移动） ----
    private fun attachDragSort(view: View, index: Int, grid: DragGrid) {
        view.isLongClickable = true
        view.setOnLongClickListener {
            if (closed || !appMgr || index !in grid.cells.indices) return@setOnLongClickListener false
            startDragSort(grid, index, view)
            true
        }
        view.setOnTouchListener { _, event ->
            if (dragFromIndex < 0) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    moveDragSort(event.rawX, event.rawY)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    finishDragSort(commit = true)
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    finishDragSort(commit = false)
                    true
                }
                else -> false
            }
        }
    }

    private fun dragStrength(): Int =
        ModulePreferences.coerceRadialVibrateStrength(configuration.snapshot.radialVibrateStrength)

    private fun startDragSort(grid: DragGrid, index: Int, cell: View) {
        activeDragGrid = grid
        dragFromIndex = index
        dragToIndex = index
        dragHighlightView = null
        cell.alpha = 0.35f
        cell.scaleX = 1.06f
        cell.scaleY = 1.06f
        // 长按后要拖动，必须先让 ScrollView 不再抢后续 MOVE（否则一挪就被判滚动并 CANCEL 掉）。
        scrollView.requestDisallowInterceptTouchEvent(true)
        Haptics.tick(context, dragStrength())
        Log.i(TAG, "PIN_DRAG_START index=" + index + " ring=" + grid.ring + " offset=" + grid.offset)
    }

    private fun moveDragSort(rawX: Float, rawY: Float) {
        val grid = activeDragGrid ?: return
        if (dragFromIndex < 0) return
        val location = IntArray(2)
        var target = -1
        for (i in grid.cells.indices) {
            val cell = grid.cells[i]
            cell.getLocationOnScreen(location)
            if (rawX >= location[0] && rawX <= location[0] + cell.width &&
                rawY >= location[1] && rawY <= location[1] + cell.height
            ) {
                target = i
                break
            }
        }
        if (target >= 0 && target != dragToIndex) {
            dragToIndex = target
            dragHighlightView?.let { previous ->
                previous.scaleX = 1f
                previous.scaleY = 1f
                previous.alpha = 1f
            }
            val highlighted = grid.cells.getOrNull(target)?.takeIf { target != dragFromIndex }
            if (highlighted != null) {
                highlighted.scaleX = 1.08f
                highlighted.scaleY = 1.08f
                highlighted.alpha = 0.8f
            }
            dragHighlightView = highlighted
            Haptics.tick(context, dragStrength())
            Log.i(TAG, "PIN_DRAG_HOVER target=" + target + " ring=" + grid.ring)
        }
    }

    private fun finishDragSort(commit: Boolean) {
        val grid = activeDragGrid
        val from = dragFromIndex
        val to = dragToIndex
        activeDragGrid = null
        dragFromIndex = -1
        dragToIndex = -1
        dragHighlightView = null
        scrollView.requestDisallowInterceptTouchEvent(false)
        grid?.cells?.forEach { cell ->
            cell.alpha = 1f
            cell.scaleX = 1f
            cell.scaleY = 1f
        }
        if (grid == null || !commit || from < 0 || to < 0 || from == to) {
            Log.i(TAG, "PIN_DRAG_END from=" + from + " to=" + to + " commit=" + commit + " ring=" + (grid?.ring ?: ring))
            return
        }
        val order = grid.order.toMutableList()
        val globalFrom = grid.offset + from
        val globalTo = grid.offset + to
        if (globalFrom !in order.indices || globalTo !in order.indices) return
        val moved = order.removeAt(globalFrom)
        order.add(globalTo, moved)
        val snapshot = configuration.snapshot
        val updated =
            if (grid.ring == PinCommandReceiver.RING_INNER) snapshot.copy(innerPinnedTargets = order)
            else snapshot.copy(pinnedTargets = order)
        runCatching { configuration.override(updated) }
        sendPinReorder(order, grid.ring)
        Log.i(TAG, "PIN_DRAG_DROP from=" + from + " to=" + to + " ring=" + grid.ring +
            " offset=" + grid.offset + " n=" + order.size)
    }

    private class PanelItem(
        val target: PinnedTarget,
        val key: String,
        val label: String,
        val icon: Bitmap,
        val isTool: Boolean,
        val launch: () -> Boolean,
    )

    /** 方形图标裁成圆角方形，半径按 ColorOS 图标约 24%。 */
    private fun roundedIcon(src: Bitmap): Bitmap {
        if (src.isRecycled || src.width <= 0 || src.height <= 0) return src
        val size = minOf(src.width, src.height)
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
        val radius = size * ICON_CORNER_RATIO
        val clip = android.graphics.Path().apply {
            addRoundRect(android.graphics.RectF(0f, 0f, size.toFloat(), size.toFloat()), radius, radius, android.graphics.Path.Direction.CW)
        }
        canvas.clipPath(clip)
        val left = (src.width - size) / 2
        val top = (src.height - size) / 2
        canvas.drawBitmap(
            src,
            android.graphics.Rect(left, top, left + size, top + size),
            android.graphics.RectF(0f, 0f, size.toFloat(), size.toFloat()),
            paint,
        )
        return output
    }

    /** 工具/快捷方式来自智能侧边栏目录（唯一来源）；应用来自系统 PackageManager。 */
    private fun loadCatalog(): List<PanelItem> {
        val tools = ArrayList<PanelItem>()
        var sidebarLoaded = false
        for (attempt in 0 until SIDEBAR_ATTEMPTS) {
            if (closed) break
            try {
                val all = entries.load(Process.myUid() / USER_ID_DIVISOR)
                if (all.isNotEmpty()) {
                    all.forEach { entry ->
                        val t = entry.target
                        if (t !is PinnedTarget.Sidebar || t.kind != PinnedTarget.Kind.Tool) return@forEach
                        tools += PanelItem(t, t.alias, entry.label, roundedIcon(entry.icon), true) { launchSidebar(t) }
                    }
                    sidebarLoaded = true
                    break
                }
            } catch (exception: ReflectiveOperationException) {
                Log.w(TAG, "SIDEBAR_CATALOG_FAILED attempt=" + attempt, exception)
            } catch (exception: RuntimeException) {
                Log.w(TAG, "SIDEBAR_CATALOG_FAILED attempt=" + attempt, exception)
            }
            try {
                Thread.sleep(SIDEBAR_RETRY_MS)
            } catch (_: InterruptedException) {
                return tools
            }
        }
        if (!sidebarLoaded) Log.w(TAG, "SIDEBAR_CATALOG_EMPTY", null)
        return tools + loadApps()
    }

    private fun launchSidebar(target: PinnedTarget.Sidebar): Boolean = try {
        val bean = entries.resolve(target)
        bean != null && entries.launch(target, bean)
    } catch (_: ReflectiveOperationException) {
        false
    } catch (_: RuntimeException) {
        false
    }

    /** 与轮盘一致：走 ColorOS 侧边栏自由窗协议启动；小窗启动失败才退回普通启动。 */
    private fun launchApp(component: ComponentName): Boolean {
        val side = if (leftSide()) CornerSide.Left else CornerSide.Right
        val result = try {
            freeformLauncher.launch(component, side)
        } catch (t: Throwable) {
            Log.w(TAG, "APP_FREEFORM_FAILED " + component.packageName, t)
            null
        }
        Log.i(TAG, "APP_LAUNCH_FREEFORM " + component.packageName + " side=" + side + " result=" + result)
        if (result is FreeformLaunchResult.Started) return true
        return try {
            context.startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(component)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED),
            )
            true
        } catch (exception: RuntimeException) {
            Log.w(TAG, "APP_LAUNCH_FAILED " + component.packageName, exception)
            false
        }
    }

    private fun loadApps(): List<PanelItem> {
        val items = ArrayList<PanelItem>()
        try {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L)).orEmpty()
            val collator = Collator.getInstance(Locale.getDefault())
            val seen = HashSet<String>()
            val rows = ArrayList<Triple<android.content.pm.ResolveInfo, String, String>>()
            for (ri in resolved) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName ?: continue
                if (pkg == context.packageName) continue
                if (!seen.add(pkg)) continue
                val label = try {
                    ri.loadLabel(pm).toString().trim().ifEmpty { pkg }
                } catch (_: RuntimeException) {
                    pkg
                }
                rows += Triple(ri, pkg, label)
            }
            rows.sortWith { a, b -> collator.compare(a.third, b.third) }
            for ((ri, pkg, label) in rows) {
                val ai = ri.activityInfo ?: continue
                try {
                    val drawable: Drawable = ri.loadIcon(pm)
                    val bitmap = drawable.toBitmap(ICON_PX, ICON_PX)
                    val component = ComponentName(pkg, ai.name)
                    items += PanelItem(PinnedTarget.App(pkg, component.className), pkg, label.take(160), bitmap, false) {
                        launchApp(component)
                    }
                } catch (exception: RuntimeException) {
                    continue
                }
            }
            Log.i(TAG, "APPS_QUERY_RAW=" + resolved.size + " APPS=" + items.size)
        } catch (exception: RuntimeException) {
            Log.w(TAG, "APP_QUERY_FAILED", exception)
        }
        return items
    }

    fun createCard(): FrameLayout {
        val surface = try {
            construct(cardClass) as FrameLayout
        } catch (_: ReflectiveOperationException) {
            FrameLayout(context)
        } catch (_: RuntimeException) {
            FrameLayout(context)
        }
        val color = panelBgColor
        val radius = panelRadius
        val couiCard = cardClass.isInstance(surface)
        if (couiCard) {
            runCatching {
                cardClass.getMethod("setRadius", Float::class.javaPrimitiveType).invoke(surface, radius)
            }
            runCatching {
                cardClass.getMethod("setWeight", Float::class.javaPrimitiveType).invoke(surface, DEFAULT_WEIGHT)
            }
            runCatching {
                cardClass.getMethod("setPreventCornerOverlap", Boolean::class.javaPrimitiveType).invoke(surface, false)
            }
            runCatching {
                cardClass.getMethod("setUseCompatPadding", Boolean::class.javaPrimitiveType).invoke(surface, false)
            }
            runCatching {
                cardClass.getMethod("setCardBackgroundColor", Int::class.javaPrimitiveType).invoke(surface, color)
            }
        } else {
            surface.background = GradientDrawable().apply {
                setColor(color)
                cornerRadius = radius
            }
        }
        surface.clipToOutline = true
        surface.isForceDarkAllowed = false
        // 描边与裁剪使用同一个圆角矩形，避免系统平滑圆角轮廓把边框裁掉。
        surface.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radius)
            }
        }
        target?.shadow?.let { shadow ->
            runCatching { shadow.setup.invoke(null, surface) }
            runCatching { shadow.update.invoke(null, surface, 1f) }
        }
        surface.addView(view, FrameLayout.LayoutParams(-1, -1))
        // 面板描边：深色面板用浅色细边，浅色面板用深色细边；画在卡片内部，圆角处不被裁掉。
        val borderColor = if (isNightMode()) 0x59FFFFFF else 0x3D000000
        val borderWidth = dp(1).toFloat()
        val borderPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            setStyle(android.graphics.Paint.Style.STROKE)
            strokeWidth = borderWidth
            setColor(borderColor)
        }
        val borderView = object : View(context) {
            init {
                setWillNotDraw(false)
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }

            override fun onDraw(canvas: Canvas) {
                val strokeInset = borderWidth / 2f
                val corner = (radius - strokeInset).coerceAtLeast(0f)
                canvas.drawRoundRect(
                    strokeInset, strokeInset, width - strokeInset, height - strokeInset,
                    corner, corner, borderPaint,
                )
            }
        }
        surface.addView(borderView, FrameLayout.LayoutParams(-1, -1))
        card = surface
        return surface
    }

    /** 新增背景 View 后必须先完成一次布局，再让厂商模糊管理器读取其窗口坐标。 */
    fun attachBlur(): Boolean {
        // 深色模式直接用不透明深色卡片，避免系统模糊把面板染回浅色。
        if (isNightMode()) return true
        val surface = card ?: return false
        if (blur != null) return true
        if (!blurPrepared) {
            blurPrepared = true
            if (!sidebarBlur.available) return true
            blurView = View(context).also { surface.addView(it, 0, FrameLayout.LayoutParams(-1, -1)) }
            return false
        }
        val background = blurView ?: return true
        if (!background.isLaidOut || background.isLayoutRequested ||
            background.width != surface.width || background.height != surface.height
        ) return false
        val session = sidebarBlur.attach(background)
        if (session == null) {
            surface.removeView(background)
            blurView = null
            return true
        }
        background.background?.setBounds(0, 0, background.width, background.height)
        runCatching {
            cardClass.getMethod("setCardBackgroundColor", Int::class.javaPrimitiveType).invoke(surface, 0)
        }
        blur = session
        blurView = background
        updateBlur(1f)
        return true
    }

    fun updateBlur(alpha: Float) {
        blur?.update(alpha)
        card?.let { target?.shadow?.update?.invoke(null, it, alpha) }
    }

    private val panelGapPx: Int by lazy {
        val fromOem = runCatching {
            loader.loadClass(SIZE_HELPER_CLASS).getMethod("b").invoke(null) as? Int
        }.getOrNull()
        fromOem?.takeIf { it > 0 } ?: dimension("panel_gap_horizontal", 24)
    }

    fun dimensions() = AllAppsPanelGeometry.Dimensions(
        dimension("all_app_panel_max_width", 420),
        dimension("all_app_panel_max_height", 720),
        dimension("all_app_panel_height_small_portrait", 640),
        dimension("all_app_panel_margin_min", 16),
        dimension("all_app_panel_margin_max", 48),
        panelGapPx,
    )

    fun mode(): AllAppsPanelGeometry.Mode {
        target?.let { t ->
            try {
                val resource = t.resource.get(null)
                if (t.hover.invoke(resource) == true) return AllAppsPanelGeometry.Mode.Tabletop
                if (t.landscape.invoke(resource) == true) return AllAppsPanelGeometry.Mode.Landscape
                if (t.portrait.invoke(resource) == true) return AllAppsPanelGeometry.Mode.Portrait
            } catch (_: ReflectiveOperationException) {
            } catch (_: RuntimeException) {
            }
        }
        return if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            AllAppsPanelGeometry.Mode.Landscape
        else
            AllAppsPanelGeometry.Mode.Portrait
    }

    fun close() {
        if (closed) return
        closed = true
        // 关闭时清空搜索状态：下次呼出回到正常列表，不留在搜索界面。
        runCatching {
            if (searchShown || activeQuery.isNotEmpty() || searchInput.text?.isNotEmpty() == true) {
                closeSearch()
            }
            runCatching {
                context.getSystemService(InputMethodManager::class.java)
                    ?.hideSoftInputFromWindow(view.windowToken, 0)
            }
            searchInput.clearFocus()
        }
        endPinSession()
        runCatching { configuration.removeObserver(pinObserver) }
        mainHandler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        try {
            blurView?.background = null
        } finally {
            blurView = null
            sidebarBlur.close()
            blur = null
            card = null
        }
    }

    private fun dimension(name: String, fallbackDp: Int): Int {
        val id = context.resources.getIdentifier(name, "dimen", ColorOsSidebarTarget.PACKAGE_NAME)
        return if (id != 0) context.resources.getDimensionPixelSize(id) else dp(fallbackDp)
    }

    private fun defaultCardColor(): Int {
        val native = themedNativeContext() ?: return DEFAULT_CARD_COLOR
        val id = native.resources.getIdentifier("couiColorSurfaceWithCard", "attr", ColorOsSidebarTarget.PACKAGE_NAME)
        if (id != 0) {
            val value = TypedValue()
            if (native.theme.resolveAttribute(id, value, true) &&
                value.type != TypedValue.TYPE_ATTRIBUTE && value.type != TypedValue.TYPE_NULL
            ) return value.data
        }
        return DEFAULT_CARD_COLOR
    }

    private fun themedNativeContext(): Context? = try {
        mainField?.get(null)?.let { mainClass.getMethod("getContext").invoke(it) as? Context }
            ?: handlerClass.classLoader.loadClass("com.coloros.common.App")
                .getField("sContext").get(null) as? Context
    } catch (_: ReflectiveOperationException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    private fun construct(type: Class<*>): Any = try {
        type.getConstructor(Context::class.java).newInstance(context)
    } catch (exception: InvocationTargetException) {
        val cause = exception.cause
        if (cause is Error) throw cause
        throw exception
    }

    companion object {
        const val HANDLER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.data.viewdatahandlers.ViewDataHandlerImpl"
        const val MAIN_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.PanelMainView"
        const val USER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.mainpanel.UserPanelView"
        const val CARD_CLASS = "com.coui.appcompat.cardview.COUICardView"
        // 桥接钩子仍需要原厂全部应用页的类名（17.13 类仍在，仅内部 API 混淆）。
        const val ALL_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.allpanel.AllAppPanelView"
        const val ADAPTER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.allpanel.AllAppRecyclerAdapter"
        private const val TAG = "FlynaPanel"
        private const val GRID_COLUMNS = 4
        private const val ICON_PX = 96
        private const val ICON_CORNER_RATIO = 0.24f
        private const val USER_ID_DIVISOR = 100_000
        private const val DEFAULT_WEIGHT = 1f
        private const val DEFAULT_CARD_COLOR = 0xFFF7F8FA.toInt()
        private const val SIDEBAR_ATTEMPTS = 5
        private const val SIDEBAR_RETRY_MS = 400L
        private const val SIZE_HELPER_CLASS =
            "com.oplus.smartsidebar.panelview.edgepanel.utils.MainPanelSizeHelper"

        /** 进程内上次加载结果：再次呼出立即显示，后台再刷新。 */
        @Volatile
        private var cachedData: List<PanelItem>? = null
    }
}

private fun Class<*>.getFieldOrNull(name: String): java.lang.reflect.Field? =
    try { getField(name) } catch (_: NoSuchFieldException) { null }
