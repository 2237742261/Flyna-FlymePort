package io.github.mangi.flyna.platform.coloros

import io.github.mangi.flyna.BuildConfig

import android.animation.Animator
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Parcel
import android.os.Parcelable
import android.util.TypedValue
import android.view.Menu
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.isNotEmpty
import io.github.mangi.flyna.window.AllAppsPanelGeometry
import java.lang.ref.WeakReference
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.Executors

/** 仅适配已核对的侧栏版本：独立创建内容视图，不修改原生面板状态。 */
internal class ColorOsAllAppsContent(
    loader: ClassLoader,
    target: ColorOsSidebarVisualTarget,
    private val panelLeft: Boolean? = null,
) {
    private val allClass = loader.loadClass(ALL_CLASS)
    private val searchClass = loader.loadClass(SEARCH_CLASS)
    private val mainClass = loader.loadClass(MAIN_CLASS)
    private val userClass = loader.loadClass(USER_CLASS)
    private val cardClass = loader.loadClass("com.coui.appcompat.cardview.COUICardView")
    private val handlerClass = loader.loadClass(HANDLER_CLASS)
    private val handler = handlerClass.getField("INSTANCE").get(null)
    private val getMain = handlerClass.getMethod("getMPanelMainView")
    private val getState = mainClass.getMethod("getMState")
    private val getUser = mainClass.getMethod("getMPanel")
    private val getLeft = mainClass.getMethod("getMIsLeft")
    private val getRadius = cardClass.getMethod("getRadius")
    private val getWeight = cardClass.getMethod("getWeight")
    private val getColor = userClass.getMethod("getUserPanelBgColor")
    private val getSearch = allClass.getMethod("getSearchHelper")
    private val getRouter = searchClass.getMethod("getAppDataHandler")
    private val load = searchClass.getMethod("loadData")
    private val stop = searchClass.getMethod("stopLoadData")
    private val getSearchState = searchClass.getMethod("getSearchState")
    private val getData = searchClass.getMethod("getCurrentDataList")
    private val dataClass = loader.loadClass(DATA_CLASS)
    private val getKey = dataClass.getMethod("getKey")
    private val getEntry = dataClass.getMethod("getEntryBean")
    private val getType = getEntry.returnType.getMethod("getType")
    private val adapterClass = loader.loadClass(ADAPTER_CLASS)
    private val getClick = adapterClass.getMethod("getOnItemClick")
    private val setClick = adapterClass.getMethod("setOnItemClick", getClick.returnType)
    private val invokeClick = getClick.returnType.getMethod("invoke", Any::class.java, Any::class.java)
    private val nativeUnit = checkNotNull(target.unit.get(null))
    private val cancelSearch = allClass.getMethod("cancelSearchEditing", Boolean::class.javaPrimitiveType)
    private val enterSearch = optionalAnimator("getEnterSearchAnimatorSet")
    private val exitSearch = optionalAnimator("getExitSearchAnimatorSet")
    private val resource = checkNotNull(target.resource.get(null))
    private val isLandscape = target.landscape
    private val isPortrait = target.portrait
    private val isTabletop = target.hover
    private val gap = loader.loadClass("com.oplus.smartsidebar.panelview.edgepanel.utils.MainPanelSizeHelper").getMethod("getPanelGap")
    private val sidebarBlur = ColorOsSidebarBlur(target.blur)
    private val shadow = target.shadow

    // Service 使用平台默认主题；原厂内容依赖 App 的配置/主题包装，不能直接传 Service。
    private val context = themedContext(loader)

    val view = construct(allClass) as ViewGroup
    private val search = getSearch.call(view)!!
    val router = getRouter.call(search)!!
    private val mainHandler = Handler(Looper.getMainLooper())
    private val recentExecutor = Executors.newSingleThreadExecutor { task ->
        Thread(task, "Flyna-PanelRecent").apply { isDaemon = true }
    }
    private val recentAccess: RecentSectionAccess? by lazy { resolveRecentSectionAccess() }
    private val defaultHeaderTexts = WeakHashMap<TextView, CharSequence>()
    private var boundAdapter: WeakReference<Any>? = null
    private var appDataLoaded = false
    private var recentIdentities: List<Pair<String, Int>>? = null
    private var recentInjected = false
    private var closed = false
    private var loading = false
    private var blur: ColorOsSidebarBlur.Session? = null
    private var blurView: View? = null
    private var blurPrepared = false
    private var card: FrameLayout? = null

    init {
        require(ViewGroup::class.java.isAssignableFrom(allClass))
        require(FrameLayout::class.java.isAssignableFrom(cardClass))
        require(getRouter.returnType.name == ROUTER_CLASS)
        allClass.getMethod("showAllPanel", Boolean::class.javaPrimitiveType).call(view, leftSide())
    }

    fun ready(): Boolean = view.isNotEmpty() && getMain.call(handler) != null

    fun sidebarHidden(): Boolean = (getMain.call(handler)?.let { getState.call(it) } as? Enum<*>)?.name == "FLOAT_BAR_SHOWING"

    /** 面板贴哪一侧：优先跟本次呼出侧一致，取不到才回退原厂值。 */
    fun leftSide(): Boolean =
        panelLeft ?: (getMain.call(handler)?.let { getLeft.call(it) as Boolean } ?: false)

    fun startLoading() {
        if (closed || loading) return
        loading = true
        installRecentHook()
        loadRecentAppsAsync()
        load.call(search)
    }

    fun refresh() {
        if (closed || !loading) return
        appDataLoaded = false
        recentInjected = false
        recentIdentities = null
        loadRecentAppsAsync()
        stop.call(search)
        load.call(search)
    }

    @Suppress("DiscouragedApi")
    fun bindClose(action: () -> Unit) {
        if (closed) return
        val toolbarId = context.resources.getIdentifier("all_app_toolbar", "id", ColorOsSidebarTarget.PACKAGE_NAME)
        val closeId = context.resources.getIdentifier("close", "id", ColorOsSidebarTarget.PACKAGE_NAME)
        val toolbar = if (toolbarId == 0) null else view.findViewById<View>(toolbarId)
        val close = if (closeId == 0) null else view.findViewById<View>(closeId)
        when {
            toolbar != null -> {
                val menu = toolbar.javaClass.getMethod("getMenu").call(toolbar) as Menu
                checkNotNull(menu.findItem(resourceId("cancel", "id")))
                    .setOnMenuItemClickListener { action(); true }
            }
            close != null -> close.setOnClickListener { action() }
            else -> throw IllegalStateException("SIDEBAR_CLOSE_CONTROL_UNAVAILABLE")
        }
    }

    private fun optionalAnimator(name: String): Method? = try {
        searchClass.getMethod(name).also { require(Animator::class.java.isAssignableFrom(it.returnType)) }
    } catch (_: NoSuchMethodException) {
        null
    }

    fun bindAdapter(adapter: Any, onClick: (Boolean, () -> Unit) -> Unit) {
        boundAdapter = WeakReference(adapter)
        val original = getClick.call(adapter) ?: return
        val callback = Proxy.newProxyInstance(getClick.returnType.classLoader, arrayOf(getClick.returnType)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> {
                    if (!closed) {
                        val index = args?.getOrNull(0) as? Int
                        val clickType = args?.getOrNull(1) as? Int
                        val list = getData.call(search) as? List<*>
                        val data = index?.let { list?.getOrNull(it) }
                        if (data != null && clickType != null && dataClass.isInstance(data)) {
                            val key = getKey.call(data)
                            val entry = getEntry.call(data)
                            val tool = entry != null && getType.call(entry) == 0
                            onClick(tool) {
                                // 动画期间目录可能刷新，执行前按原条目标识重新定位，不能复用旧索引。
                                val current = getData.call(search) as? List<*>
                                val targetIndex = current?.indexOfFirst { it != null && dataClass.isInstance(it) && getKey.call(it) == key } ?: -1
                                if (!closed && targetIndex >= 0) invokeClick.call(original, targetIndex, clickType)
                            }
                        }
                    }
                    nativeUnit
                }
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                "toString" -> "AllAppsClickCallback"
                else -> throw UnsupportedOperationException(method.name)
            }
        }
        setClick.call(adapter, callback)
    }

    fun onBindHeaderViewHolder(adapter: Any, holder: Any, position: Int) {
        if (closed || adapter !== boundAdapter?.get()) return
        val access = recentAccess ?: return
        try {
            val list = access.getAdapterData.call(adapter) as? List<*> ?: return
            val item = list.getOrNull(position) ?: return
            if (access.getTitleViewType.call(item) !== access.appHeaderViewType) return
            val itemView = access.itemViewField.get(holder) as? View ?: return
            val titleView = findFirstTextView(itemView) ?: return
            val defaultText = defaultHeaderTexts.getOrPut(titleView) { titleView.text }
            val key = access.getTitleKey.call(item) as? String
            titleView.text = if (key == RECENT_HEADER_KEY) recentHeaderTitle() else defaultText
        } catch (_: ReflectiveOperationException) {
        } catch (_: RuntimeException) {
        }
    }

    private fun installRecentHook() {
        val access = recentAccess ?: return
        try {
            val callbackType = access.setAppDataGetCallback.parameterTypes[0]
            val callback = Proxy.newProxyInstance(callbackType.classLoader, arrayOf(callbackType)) { proxy, method, args ->
                when (method.name) {
                    "invoke" -> {
                        if (!closed) {
                            appDataLoaded = true
                            tryInjectRecentSection()
                        }
                        nativeUnit
                    }
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.firstOrNull()
                    "toString" -> "FlynaAllAppsDataCallback"
                    else -> null
                }
            }
            access.setAppDataGetCallback.call(search, callback)
        } catch (_: ReflectiveOperationException) {
        } catch (_: RuntimeException) {
        }
    }

    private fun loadRecentAppsAsync() {
        if (recentAccess == null || recentExecutor.isShutdown) return
        recentExecutor.execute {
            val loaded = fetchRecentIdentities()
            mainHandler.post {
                if (closed) return@post
                recentIdentities = loaded
                tryInjectRecentSection()
            }
        }
    }

    /**
     * 最近使用：系统自带的「最近」只保留 4 条，这里改用使用统计自己排，
     * 取最近 7 天用过的应用按前台时长、使用次数和最后使用时间综合排序；统计不可用时退回原厂列表。
     */
    private fun fetchRecentIdentities(): List<Pair<String, Int>> {
        val identities = LinkedHashSet<Pair<String, Int>>()
        // UserHandle.hashCode() 就是 userId；getIdentifier() 在编译 SDK 里不可见。
        val selfUser =
            android.os.UserHandle.getUserHandleForUid(android.os.Process.myUid()).hashCode()
        try {
            val usage = context.getSystemService(android.app.usage.UsageStatsManager::class.java)
            if (usage != null) {
                val now = System.currentTimeMillis()
                val stats =
                    usage.queryUsageStats(
                        android.app.usage.UsageStatsManager.INTERVAL_DAILY,
                        now - RECENT_WINDOW_MS,
                        now,
                    ).orEmpty()
                val ranked = stats.asSequence()
                    .filter { stat ->
                        val pkg = stat.packageName
                        pkg != null && pkg != BuildConfig.APPLICATION_ID &&
                            (stat.totalTimeInForeground > 0L || stat.lastTimeUsed > 0L)
                    }
                    // queryUsageStats 常按日返回同一包的多条记录，先跨日聚合，避免一款 App 占满候选槽。
                    .groupBy { it.packageName!! }
                    .map { (pkg, daily) ->
                        val foreground = daily.sumOf { it.totalTimeInForeground.coerceAtLeast(0L) }
                        // Android 15+ 提供前台区间数，旧 API/设备上不存在；反射失败则不计该项。
                        val launches = daily.sumOf { stat ->
                            runCatching { (stat.javaClass.getMethod("getAppLaunchCount").invoke(stat) as? Int) ?: 0 }
                                .getOrDefault(0).coerceAtLeast(0)
                        }.toLong()
                        val lastUsed = daily.maxOfOrNull { it.lastTimeUsed } ?: 0L
                        val score = foreground + launches * USAGE_LAUNCH_WEIGHT_MS
                        RankedUsage(pkg, score, lastUsed)
                    }
                    .sortedWith(compareByDescending<RankedUsage> { it.score }.thenByDescending { it.lastUsed })
                ranked.forEach { identities += it.packageName to selfUser }
            }
        } catch (_: RuntimeException) {
            // 统计不可用时继续用原厂列表兜底
        }
        val fallback = fetchRecentEntries().orEmpty()
        val access = recentAccess
        if (access != null) {
            for (bean in fallback) {
                val pkg = try {
                    access.getBeanPkg.call(bean) as? String
                } catch (_: RuntimeException) {
                    null
                } ?: continue
                val userId = try {
                    access.getBeanUserId.call(bean) as? Int
                } catch (_: RuntimeException) {
                    null
                } ?: 0
                identities += pkg to userId
            }
        }
        // 先保留较宽候选集；能否显示要等面板应用列表匹配后再限到 12，避免先截断再过滤只剩 11 个。
        return identities.take(MAX_RECENT_CANDIDATES)
    }

    private fun fetchRecentEntries(): List<Any>? {
        val access = recentAccess ?: return null
        return try {
            val helper = access.entryHelperActive.call(null) ?: return null
            (access.requestRecentAppData.call(helper, true) as? List<*>)
                ?.filterNotNull()
                ?.take(MAX_RECENT_ITEMS)
                ?: emptyList()
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun tryInjectRecentSection() {
        if (closed || recentInjected || !appDataLoaded) return
        val identities = recentIdentities ?: return
        val access = recentAccess ?: return
        if (identities.isEmpty()) {
            recentInjected = true
            return
        }
        try {
            val appList = (access.getAppDataList.call(search) as? List<*>).orEmpty()
            val existingByIdentity = LinkedHashMap<Pair<String, Int>, Any>()
            for (item in appList) {
                if (item == null || !dataClass.isInstance(item)) continue
                val entry = getEntry.call(item) ?: continue
                val pkg = access.getBeanPkg.call(entry) as? String ?: continue
                val userId = access.getBeanUserId.call(entry) as? Int ?: 0
                existingByIdentity.putIfAbsent(pkg to userId, item)
            }
            val recentItems = mutableListOf<Any>()
            val seenIdentities = HashSet<Pair<String, Int>>()
            for ((pkg, userId) in identities) {
                if (!seenIdentities.add(pkg to userId)) continue
                // 只展示面板里真实存在的应用，避免把已卸载或不展示的条目塞进来。
                existingByIdentity[pkg to userId]?.let { matched -> recentItems += matched }
                if (recentItems.size >= MAX_RECENT_ITEMS) break
            }
            if (recentItems.isEmpty()) {
                recentInjected = true
                return
            }
            val header = access.titleLabelCtor.newInstance(recentHeaderTitle(), RECENT_HEADER_KEY)
            access.setTitleViewType.call(header, access.appHeaderViewType)
            val section = ArrayList<Any>(1 + recentItems.size).apply {
                add(header)
                addAll(recentItems)
            }
            val inserted =
                insertBeforeAppHeader(access.getToolNoFoldList.call(search), section, access) or
                    insertBeforeAppHeader(access.getToolCollapseList.call(search), section, access) or
                    insertBeforeAppHeader(access.getToolExpandList.call(search), section, access) or
                    if (getSearchState.call(search) != true) {
                        insertBeforeAppHeader(getData.call(search), section, access)
                    } else {
                        false
                    }
            recentInjected = true
            if (inserted) {
                val listView = access.getAppListView.call(search)
                val adapter = listView?.let { it.javaClass.getMethod("getAdapter").invoke(it) }
                adapter?.let { it.javaClass.getMethod("notifyDataSetChanged").invoke(it) }
            }
        } catch (_: ReflectiveOperationException) {
        } catch (_: RuntimeException) {
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun insertBeforeAppHeader(
        rawList: Any?,
        section: List<Any>,
        access: RecentSectionAccess,
    ): Boolean {
        val list = rawList as? MutableList<Any?> ?: return false
        if (list.isEmpty()) return false
        if (list.any { it != null && access.getTitleKey.call(it) == RECENT_HEADER_KEY }) return false
        val appHeaderIndex = list.indexOfFirst {
            it != null && access.getTitleViewType.call(it) === access.appHeaderViewType
        }
        if (appHeaderIndex < 0) return false
        list.addAll(appHeaderIndex, section)
        return true
    }

    private fun cloneBeanAsNormalApp(access: RecentSectionAccess, bean: Any): Any? {
        val parcelable = bean as? Parcelable ?: return null
        val parcel = Parcel.obtain()
        return try {
            parcelable.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            val cloned = access.entryBeanCreator.createFromParcel(parcel) ?: return null
            access.setBeanType.call(cloned, NORMAL_APP_ENTRY_TYPE)
            cloned
        } catch (_: RuntimeException) {
            null
        } finally {
            parcel.recycle()
        }
    }

    private fun findFirstTextView(view: View): TextView? {
        if (view is TextView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findFirstTextView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun recentHeaderTitle(): String {
        val locale = context.resources.configuration.locales.get(0) ?: Locale.getDefault()
        return if (locale.language == "zh") "最近" else "Recent"
    }

    private fun resolveRecentSectionAccess(): RecentSectionAccess? =
        try {
            val loader = allClass.classLoader!!
            val titleClass = loader.loadClass(TITLE_DATA_CLASS)
            val viewTypeClass = loader.loadClass(VIEW_TYPE_CLASS)
            val appHeaderViewType = viewTypeClass.getField("ALL_APP_TABLE_APP").get(null)!!
            val beanClass = getEntry.returnType
            val creator = beanClass.getField("CREATOR").get(null) as Parcelable.Creator<*>
            val entryHelperClass = loader.loadClass(ENTRY_HELPER_CLASS)
            val holderClass = adapterClass.declaredMethods.first {
                it.name == "onBindViewHolder" && it.parameterCount == 2
            }.parameterTypes[0]
            RecentSectionAccess(
                setAppDataGetCallback = searchClass.methods.first {
                    it.name == "setAppDataGetCallback" && it.parameterCount == 1
                },
                getAppDataList = searchClass.getMethod("getAppDataList"),
                getToolNoFoldList = searchClass.getMethod("getToolNoFoldList"),
                getToolCollapseList = searchClass.getMethod("getToolCollapseList"),
                getToolExpandList = searchClass.getMethod("getToolExpandList"),
                getAppListView = searchClass.getMethod("getAppListView"),
                getAdapterData = adapterClass.getMethod("getMData"),
                titleLabelCtor = titleClass.getConstructor(CharSequence::class.java, String::class.java),
                appLabelCtor = dataClass.getConstructor(beanClass),
                setTitleViewType = titleClass.getMethod("setViewType", viewTypeClass),
                getTitleViewType = titleClass.getMethod("getViewType"),
                getTitleKey = titleClass.getMethod("getKey"),
                appHeaderViewType = appHeaderViewType,
                entryHelperActive = entryHelperClass.getMethod("getActiveInstance"),
                requestRecentAppData = entryHelperClass.getMethod("requestRecentAppData", Boolean::class.javaPrimitiveType),
                getBeanPkg = beanClass.getMethod("getPkg"),
                getBeanUserId = beanClass.getMethod("getMutiUserId"),
                setBeanType = beanClass.getMethod("setType", Int::class.javaPrimitiveType),
                entryBeanCreator = creator,
                itemViewField = holderClass.getField("itemView"),
            )
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: RuntimeException) {
            null
        } catch (_: LinkageError) {
            null
        }

    private class RecentSectionAccess(
        val setAppDataGetCallback: Method,
        val getAppDataList: Method,
        val getToolNoFoldList: Method,
        val getToolCollapseList: Method,
        val getToolExpandList: Method,
        val getAppListView: Method,
        val getAdapterData: Method,
        val titleLabelCtor: java.lang.reflect.Constructor<*>,
        val appLabelCtor: java.lang.reflect.Constructor<*>,
        val setTitleViewType: Method,
        val getTitleViewType: Method,
        val getTitleKey: Method,
        val appHeaderViewType: Any,
        val entryHelperActive: Method,
        val requestRecentAppData: Method,
        val getBeanPkg: Method,
        val getBeanUserId: Method,
        val setBeanType: Method,
        val entryBeanCreator: Parcelable.Creator<*>,
        val itemViewField: java.lang.reflect.Field,
    )

    fun leaveSearch(): Boolean {
        if (getSearchState.call(search) != true) return false
        cancelSearch.call(view, true)
        return true
    }

    fun createCard(): FrameLayout {
        val original = getMain.call(handler)?.let { getUser.call(it) }
            ?: throw IllegalStateException("SIDEBAR_STYLE_NOT_READY")
        val surface = construct(cardClass) as FrameLayout
        cardClass.getMethod("setRadius", Float::class.javaPrimitiveType).call(surface, getRadius.call(original))
        cardClass.getMethod("setWeight", Float::class.javaPrimitiveType).call(surface, getWeight.call(original))
        cardClass.getMethod("setPreventCornerOverlap", Boolean::class.javaPrimitiveType).call(surface, false)
        cardClass.getMethod("setUseCompatPadding", Boolean::class.javaPrimitiveType).call(surface, false)
        cardClass.getMethod("setCardBackgroundColor", Int::class.javaPrimitiveType).call(surface, getColor.call(original))
        surface.clipToOutline = true
        surface.isForceDarkAllowed = false
        shadow?.setup?.call(null, surface)
        shadow?.update?.call(null, surface, 1f)
        surface.addView(view, FrameLayout.LayoutParams(-1, -1))
        card = surface
        return surface
    }

    /** 新增背景 View 后必须先完成一次布局，再让厂商模糊管理器读取其窗口坐标。 */
    fun attachBlur(): Boolean {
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
        cardClass.getMethod("setCardBackgroundColor", Int::class.javaPrimitiveType).call(surface, 0)
        blur = session
        blurView = background
        updateBlur(1f)
        return true
    }

    fun updateBlur(alpha: Float) {
        blur?.update(alpha)
        card?.let { shadow?.update?.call(null, it, alpha) }
    }

    fun dimensions() = AllAppsPanelGeometry.Dimensions(
        dimension("all_app_panel_max_width"), dimension("all_app_panel_max_height"),
        dimension("all_app_panel_height_small_portrait"), dimension("all_app_panel_margin_min"),
        dimension("all_app_panel_margin_max"), gap.call(null) as Int,
    )

    fun mode(): AllAppsPanelGeometry.Mode = when {
        isTabletop.call(resource, false) == true -> AllAppsPanelGeometry.Mode.Tabletop
        isLandscape.call(resource) == true -> AllAppsPanelGeometry.Mode.Landscape
        isPortrait.call(resource) == true -> AllAppsPanelGeometry.Mode.Portrait
        else -> AllAppsPanelGeometry.Mode.LargePortrait
    }

    fun close() {
        if (closed) return
        closed = true
        mainHandler.removeCallbacksAndMessages(null)
        recentExecutor.shutdownNow()
        boundAdapter = null
        try {
            if (view.isNotEmpty()) {
                (enterSearch?.call(search) as? Animator)?.cancel()
                (exitSearch?.call(search) as? Animator)?.cancel()
            }
        } finally {
            try {
                if (loading) stop.call(search)
            } finally {
                loading = false
                blurView?.background = null
                blurView = null
                sidebarBlur.close()
                blur = null
                card = null
            }
        }
    }

    private fun dimension(name: String): Int = context.resources.getDimensionPixelSize(resourceId(name, "dimen"))

    @Suppress("DiscouragedApi")
    private fun resourceId(name: String, type: String): Int =
        context.resources.getIdentifier(name, type, ColorOsSidebarTarget.PACKAGE_NAME).also { require(it != 0) }

    private fun Method.call(receiver: Any?, vararg args: Any?): Any? = try {
        invoke(receiver, *args)
    } catch (exception: InvocationTargetException) {
        val cause = exception.cause
        if (cause is Error) throw cause
        throw exception
    }

    private fun construct(type: Class<*>): Any = try {
        type.getConstructor(Context::class.java).newInstance(context)
    } catch (exception: InvocationTargetException) {
        val cause = exception.cause
        if (cause is Error) throw cause
        throw exception
    }

    @Suppress("DiscouragedApi")
    private fun themedContext(loader: ClassLoader): Context {
        val native = (getMain.call(handler) as? View)?.context
            ?: loader.loadClass("com.coloros.common.App").getField("sContext").get(null) as? Context
            ?: throw IllegalStateException("ALL_APPS_THEME_CONTEXT_UNAVAILABLE")
        for (name in listOf("couiColorPrimaryTextOnPopup", "couiColorPrimaryNeutral", "couiColorSurfaceWithCard")) {
            val id = native.resources.getIdentifier(name, "attr", ColorOsSidebarTarget.PACKAGE_NAME)
            val value = TypedValue()
            check(id != 0 && native.theme.resolveAttribute(id, value, true) &&
                value.type != TypedValue.TYPE_ATTRIBUTE && value.type != TypedValue.TYPE_NULL
            ) { "ALL_APPS_THEME_ATTRIBUTE_UNAVAILABLE" }
        }
        return native
    }

    private data class RankedUsage(val packageName: String, val score: Long, val lastUsed: Long)

    companion object {
        const val ALL_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.allpanel.AllAppPanelView"
        const val ADAPTER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.allpanel.AllAppRecyclerAdapter"
        const val ROUTER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.data.viewdatahandlers.AllAppDataHandlerImpl"
        const val DATA_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.data.AppLabelData"
        const val TITLE_DATA_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.data.TitleLabelData"
        const val VIEW_TYPE_CLASS = "com.oplus.smartsidebar.panelview.data.ViewType"
        const val ENTRY_HELPER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.EntryBeanHelper"
        const val RECENT_HEADER_KEY = "flyna_recent_header"
        private const val USAGE_LAUNCH_WEIGHT_MS = 5L * 60 * 1000
        const val MAX_RECENT_ITEMS = 12
        const val MAX_RECENT_CANDIDATES = 40
        const val RECENT_WINDOW_MS = 7L * 24 * 60 * 60 * 1000
        const val NORMAL_APP_ENTRY_TYPE = 2
        const val SEARCH_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.utils.SearchHelper"
        const val HANDLER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.data.viewdatahandlers.ViewDataHandlerImpl"
        const val MAIN_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.PanelMainView"
        const val USER_CLASS = "com.oplus.smartsidebar.panelview.edgepanel.mainpanel.UserPanelView"
    }
}
