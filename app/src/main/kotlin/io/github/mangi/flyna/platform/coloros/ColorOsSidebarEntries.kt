package io.github.mangi.flyna.platform.coloros

import android.content.ComponentName
import android.content.Intent
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.UserHandle
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import io.github.mangi.flyna.apps.SelectableEntry
import io.github.mangi.flyna.config.PinnedTarget
import io.github.mangi.flyna.config.PinnedTargetCodec
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Field
import java.lang.reflect.Method

/** 侧边栏目录及执行适配；不保存原生条目，不自行初始化厂商数据所有者。 */
internal class ColorOsSidebarEntries(private val context: Context, loader: ClassLoader) {
    private val helperClass = loader.loadClass("com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.EntryBeanHelper")
    // Legacy SmartSideBar exposed named helper accessors. New 17.13.0 removes them, stores the
    // active owner in static field `c`, exposes tools via static d(), user entries via e(), and
    // keeps all data proxies in owner.a where each DataProxy.f() returns its current beans.
    private val active = helperClass.getMethodOrNull("getActiveInstance")
    private val activeField = helperClass.getFieldOrNull("c")
    private val tools = helperClass.getMethodOrNull("getAllAppListForTool")
    private val modernTools = helperClass.getMethodOrNull("d")
    private val apps = helperClass.getMethodOrNull("getShownShortcuts")
    private val shownApps = helperClass.getMethodOrNull("getShownApps")
    private val ownerProxies = helperClass.getFieldOrNull("a")
    private val dataProxyClass = loader.loadClass("com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.proxies.DataProxy")
    private val proxyEntries = dataProxyClass.getMethodOrNull("f")
    private val modernUserEntries = helperClass.getMethodOrNull("e")
    private val beanClass = loader.loadClass("com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.models.beans.EntryBean")
    // New SmartSideBar 17.13.0 EntryBean is a parcelable data class: its getters disappeared and
    // values live in public fields (ItemBean.a alias, b label, c iconRes, m type; EntryBean.t
    // category, p pkg, q activity, r cloned, A mutiUserId, w hidden). Keep both access shapes.
    private val type = beanClass.getMethodOrNull("getType")
    private val category = beanClass.getMethodOrNull("getCategory")
    private val alias = beanClass.getMethodOrNull("getAlias")
    private val label = beanClass.getMethodOrNull("getLabel")
    private val pkg = beanClass.getMethodOrNull("getPkg")
    private val activity = beanClass.getMethodOrNull("getActivity")
    private val cloned = beanClass.getMethodOrNull("isCloned")
    private val cloneUserId = beanClass.getMethodOrNull("getMutiUserId")
    private val hidden = beanClass.getMethodOrNull("isHidden")
    private val iconRes = beanClass.getMethodOrNull("getIconRes")
    private val typeField = beanClass.getFieldOrNull("m")
    private val categoryField = beanClass.getFieldOrNull("t")
    private val aliasField = beanClass.getFieldOrNull("a")
    private val labelField = beanClass.getFieldOrNull("b")
    private val pkgField = beanClass.getFieldOrNull("p")
    private val activityField = beanClass.getFieldOrNull("q")
    private val clonedField = beanClass.getFieldOrNull("r")
    private val cloneUserIdField = beanClass.getFieldOrNull("A")
    private val hiddenField = beanClass.getFieldOrNull("w")
    private val iconResField = beanClass.getFieldOrNull("c")

    private fun valueOf(bean: Any, method: Method?, field: java.lang.reflect.Field?): Any? =
        if (method != null) method.invoke(bean) else field?.get(bean)

    private fun typeOf(bean: Any): Int? = valueOf(bean, type, typeField) as? Int
    private fun categoryOf(bean: Any): Int? = valueOf(bean, category, categoryField) as? Int
    private fun aliasOf(bean: Any): String? = valueOf(bean, alias, aliasField) as? String
    private fun labelOf(bean: Any): String? = valueOf(bean, label, labelField) as? String
    private fun pkgOf(bean: Any): String? = valueOf(bean, pkg, pkgField) as? String
    private fun activityOf(bean: Any): String? = valueOf(bean, activity, activityField) as? String
    private fun clonedOf(bean: Any): Boolean = valueOf(bean, cloned, clonedField) == true
    private fun cloneUserIdOf(bean: Any): Int? = valueOf(bean, cloneUserId, cloneUserIdField) as? Int
    private fun hiddenOf(bean: Any): Boolean = valueOf(bean, hidden, hiddenField) == true
    private fun iconResOf(bean: Any): Int = (valueOf(bean, iconRes, iconResField) as? Int) ?: 0
    private val routeClass = loader.loadClass("com.oplus.smartsidebar.panelview.edgepanel.utils.PageRoutUtils")
    // SmartSideBar 17.13.0 重命名了启动入口：PageRoutUtils 只剩 handleApp f(EntryBean)；工具走
    // ToolEntryHelper.b.a(别名) → AbsTool（写 g=ItemBean.o 后调 k()）；快捷方式走
    // ShortcutEntryHelper.e(别名) 解析 Intent。全部按可选反射取得，单个入口缺失只降级该类
    // 条目，不再让构造整体抛异常把目录读空。
    private val launchApp = routeClass.getMethodOrNull("f", beanClass)
    private val toolHelperClass = loader.loadClass("com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.ToolEntryHelper")
    private val toolHelperActive = toolHelperClass.getFieldOrNull("b")
    private val toolLookup = toolHelperClass.getMethodOrNull("a", String::class.java)
    private val absToolClass = loader.loadClass("com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.models.tools.AbsTool")
    private val absToolKind = absToolClass.getFieldOrNull("g")
    private val absToolHandle = absToolClass.getMethodOrNull("k")
    private val itemTypeField = beanClass.getFieldOrNull("o")
    private val shortcutClass = loader.loadClass("com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.ShortcutEntryHelper")
    private val shortcuts = shortcutClass.getMethodOrNull("getActiveInstance")
    private val shortcutsField = shortcutClass.getFieldOrNull("h")
    private val shortcut = shortcutClass.getMethodOrNull("getShortcut", String::class.java)
        ?: shortcutClass.getMethodOrNull("a", String::class.java)
        ?: throw NoSuchMethodException("ShortcutEntryHelper shortcut lookup")
    private val shortcutIcon = shortcut.returnType.getMethodOrNull("getIcon")
    private val shortcutIconField = shortcut.returnType.getFieldOrNull("c")
        ?: shortcut.returnType.getDeclaredFieldOrNull("c")
    // 17.13.0 快捷方式启动：静态 e(别名) 把快捷方式 URI 解析成 Intent；Shortcut.b 本身也是 Intent；
    // 都拿不到时回退厂商 rg1.I(pkg, activity, Bundle, UserHandle)。
    private val shortcutIntentParse = shortcutClass.getMethodOrNull("e", String::class.java)
    private val shortcutIntentField = shortcut.returnType.getFieldOrNull("b")
    private val shortcutLaunchFallback = loader.loadClass("rg1").getMethodOrNull(
        "I", String::class.java, String::class.java, Bundle::class.java, UserHandle::class.java,
    )
    // 17.13.0：ViewDataHandlerImpl 不再暴露 getMPanelMainView()/INSTANCE 字段，而是静态字段
    // a=单例、b=PanelMainView；旧版仍走原方法。两边都做可选，取不到只降级就绪判断。
    private val handlerClass = loader.loadClass(ColorOsAllAppsContent.HANDLER_CLASS)
    private val handler = handlerClass.getFieldOrNull("INSTANCE")?.get(null)
    private val legacyGetMain = handlerClass.getMethodOrNull("getMPanelMainView")
    private val mainField = handlerClass.getFieldOrNull("b")
    private val mainClass = loader.loadClass(ColorOsAllAppsContent.MAIN_CLASS)
    private val getState = mainClass.getMethodOrNull("getMState")
        ?: (legacyGetMain?.returnType?.getMethodOrNull("getMState"))

    private fun activeOwner(): Any? = active?.invoke(null) ?: activeField?.get(null)

    private fun mainView(): Any? =
        legacyGetMain?.let { runCatching { handler?.let(it::invoke) }.getOrNull() }
            ?: runCatching { mainField?.get(null) }.getOrNull()

    fun ready(): Boolean = activeOwner() != null && mainView() != null

    fun sidebarHidden(): Boolean =
        mainView()?.let { main -> (getState?.let { runCatching { it.invoke(main) }.getOrNull() } as? Enum<*>)?.name } ==
            "FLOAT_BAR_SHOWING"

    /** 与原生全部面板一致，在工作线程获取目录；图标压到固定上限后才跨进程传输。 */
    fun load(userId: Int): List<SelectableEntry> = entries(includeClones = true).mapNotNull { bean ->
        val target = target(bean, userId) ?: return@mapNotNull null
        val packageName = pkgOf(bean) ?: ""
        val cloneInfo = if (target.kind == PinnedTarget.Kind.CloneApp) {
            clonedActivityInfo(bean, packageName) ?: return@mapNotNull null
        } else null
        val title = labelOf(bean)?.takeIf { it.isNotBlank() }
            ?: cloneInfo?.label?.toString()?.takeIf { it.isNotBlank() }
            ?: return@mapNotNull null
        SelectableEntry(
            target,
            title.take(160),
            packageName.take(256),
            icon(bean, target, packageName, cloneInfo),
            cloneInfo?.let(::cloneBadge),
        )
    }.distinctBy(SelectableEntry::target).also { require(it.size <= SidebarEntryProtocol.MAX_ENTRIES) }

    /** 目录查询在工作线程完成；主线程只校验已解析条目并调用原生路由。 */
    fun resolve(target: PinnedTarget.Sidebar): Any? =
        entries(includeClones = target.kind == PinnedTarget.Kind.CloneApp)
            .firstOrNull { target(it, target.userId) == target }

    fun launch(target: PinnedTarget.Sidebar, current: Any): Boolean {
        if (!beanClass.isInstance(current) || target(current, target.userId) != target) return false
        return when (target.kind) {
            PinnedTarget.Kind.Tool -> launchToolEntry(current)
            PinnedTarget.Kind.Shortcut -> launchShortcutEntry(current)
            PinnedTarget.Kind.AppEntry, PinnedTarget.Kind.CloneApp -> launchAppEntry(current)
        }
    }

    private fun launchAppEntry(bean: Any): Boolean =
        launchApp?.invoke(null, bean) != null

    /** 17.13.0 工具启动与原生全部面板一致：ToolEntryHelper 按别名取 AbsTool，写 g 后调 k()。 */
    private fun launchToolEntry(bean: Any): Boolean {
        val owner = toolHelperActive?.get(null) ?: return false
        val alias = aliasOf(bean) ?: return false
        val tool = toolLookup?.invoke(owner, alias) ?: return false
        try {
            absToolKind?.set(tool, itemTypeField?.get(bean) as? Int ?: 0)
            absToolHandle?.invoke(tool)
        } catch (_: ReflectiveOperationException) {
            return false
        }
        return true
    }

    private fun launchShortcutEntry(bean: Any): Boolean {
        val alias = aliasOf(bean) ?: return false
        val intent = shortcutIntentParse?.invoke(null, alias) as? Intent
            ?: shortcuts?.invoke(null)?.let { owner ->
                shortcut?.invoke(owner, alias)
            }?.let { shortcutIntentField?.get(it) as? Intent }
        if (intent != null) {
            try {
                context.startActivity(intent)
                return true
            } catch (_: RuntimeException) {
                // 解析出的 Intent 不可用时回退厂商快捷方式入口。
            }
        }
        return try {
            shortcutLaunchFallback?.invoke(
                null, pkgOf(bean) ?: "", activityOf(bean) ?: "", Bundle(),
                UserHandle.getUserHandleForUid(targetUserId(bean) * 100_000),
            )
            true
        } catch (_: ReflectiveOperationException) {
            false
        }
    }

    private fun targetUserId(bean: Any): Int = cloneUserIdOf(bean) ?: (android.os.Process.myUid() / 100_000)

    private fun entries(includeClones: Boolean): List<Any> {
        val owner = activeOwner() ?: throw IllegalStateException("SIDEBAR_ENTRIES_NOT_READY")
        val result = ArrayList<Any>()
        if (tools != null && apps != null) {
            result.addAll((tools.invoke(owner) as? List<*>).orEmpty().filterNotNull().filter(beanClass::isInstance))
            result.addAll((apps.invoke(owner) as? List<*>).orEmpty().filterNotNull().filter(beanClass::isInstance))
            if (includeClones && shownApps != null) {
                result.addAll((shownApps.invoke(owner) as? List<*>).orEmpty().filterNotNull().filter(beanClass::isInstance))
            }
        } else {
            // New API: traverse the existing proxies; do not initialize or mutate vendor helpers.
            if (modernTools != null) {
                result.addAll((modernTools.invoke(null) as? List<*>).orEmpty().filterNotNull().filter(beanClass::isInstance))
            }
            val proxies = ownerProxies?.get(owner) as? Iterable<*>
            proxies?.forEach { proxy ->
                if (proxy != null && dataProxyClass.isInstance(proxy)) {
                    val items = proxyEntries?.invoke(proxy) as? List<*>
                    items.orEmpty().filterNotNull().filter(beanClass::isInstance).forEach(result::add)
                }
            }
            if (includeClones && modernUserEntries != null) {
                result.addAll((modernUserEntries.invoke(null) as? List<*>).orEmpty().filterNotNull().filter(beanClass::isInstance))
            }
        }
        return result.filter { bean -> includeClones || !clonedOf(bean) }
    }

    private fun target(bean: Any, userId: Int): PinnedTarget.Sidebar? {
        if (hiddenOf(bean)) return null
        val kind = SidebarEntryKind.fromNative(
            type = typeOf(bean) ?: return null,
            category = categoryOf(bean) ?: return null,
            isCloned = clonedOf(bean),
            entryUserId = cloneUserIdOf(bean) ?: return null,
            ownerUserId = userId,
        ) ?: return null
        val value = aliasOf(bean) ?: return null
        val result = PinnedTarget.Sidebar(kind, value, userId)
        return result.takeIf { PinnedTargetCodec.decode(PinnedTargetCodec.encode(it)) == it }
    }

    private fun icon(bean: Any, target: PinnedTarget.Sidebar, packageName: String, cloneInfo: LauncherActivityInfo?): Bitmap {
        val drawable: Drawable? = when (target.kind) {
            PinnedTarget.Kind.Tool -> {
                val id = iconResOf(bean)
                if (id == 0) null else context.getDrawable(id)
            }
            // 角标单独生成，避免圆形图标裁剪时切掉右下角。
            PinnedTarget.Kind.CloneApp -> try {
                cloneInfo?.getIcon(context.resources.displayMetrics.densityDpi)
            } catch (_: RuntimeException) { null }
            else -> {
                val owner = shortcuts?.invoke(null) ?: shortcutsField?.get(null)
                val source = owner?.let { shortcut.invoke(it, target.alias) }
                val bytes = source?.let {
                    shortcutIcon?.invoke(it) ?: shortcutIconField?.get(it)
                } as? ByteArray
                val bitmap = bytes?.takeIf { it.size <= 1_048_576 }?.let {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(it, 0, it.size, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
                        val options = BitmapFactory.Options().apply {
                            // Options 默认值是 0；解码器会归一化，但这里的采样计算需要正除数。
                            inSampleSize = 1
                            while (maxOf(bounds.outWidth, bounds.outHeight) / inSampleSize > SidebarEntryProtocol.ICON_SIZE * 2) inSampleSize *= 2
                        }
                        BitmapFactory.decodeByteArray(it, 0, it.size, options)
                    }
                }
                bitmap?.toDrawable(context.resources)
            }
        }
        val source = drawable ?: try {
            context.packageManager.getApplicationIcon(packageName)
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            context.packageManager.defaultActivityIcon
        }
        return source.toIconBitmap()
    }

    /** 让系统在透明底图上绘制分身用户角标，位置与比例沿用系统徽标规则。 */
    private fun cloneBadge(info: LauncherActivityInfo): Bitmap? {
        val size = SidebarEntryProtocol.ICON_SIZE
        val blank = createBitmap(size, size, Bitmap.Config.ARGB_8888).toDrawable(context.resources)
        val badged = try {
            context.packageManager.getUserBadgedIcon(blank, info.user)
        } catch (_: RuntimeException) {
            return null
        }
        if (badged === blank) return null
        return badged.toIconBitmap().takeIf { bitmap ->
            IntArray(size * size).also { bitmap.getPixels(it, 0, size, 0, 0, size, size) }.any { it ushr 24 != 0 }
        }
    }

    private fun Drawable.toIconBitmap(): Bitmap =
        createBitmap(SidebarEntryProtocol.ICON_SIZE, SidebarEntryProtocol.ICON_SIZE, Bitmap.Config.ARGB_8888).also {
            setBounds(0, 0, it.width, it.height)
            draw(Canvas(it))
        }

    private fun clonedActivityInfo(bean: Any, packageName: String): LauncherActivityInfo? {
        val userId = cloneUserIdOf(bean) ?: return null
        val activityName = activityOf(bean) ?: return null
        if (userId !in 1..21_474) return null
        return try {
            context.getSystemService(LauncherApps::class.java)
                ?.getActivityList(packageName, UserHandle.getUserHandleForUid(userId * 100_000))
                ?.firstOrNull { it.componentName == ComponentName(packageName, activityName) }
        } catch (_: RuntimeException) {
            null
        }
    }

    private fun Method.call(receiver: Any?, vararg args: Any?): Any? = try {
        invoke(receiver, *args)
    } catch (exception: InvocationTargetException) {
        val cause = exception.cause
        if (cause is Error) throw cause
        throw exception
    }
}


private fun Class<*>.getMethodOrNull(name: String, vararg parameterTypes: Class<*>): Method? =
    try { getMethod(name, *parameterTypes) } catch (_: NoSuchMethodException) { null }

private fun Class<*>.getFieldOrNull(name: String): java.lang.reflect.Field? =
    try { getField(name) } catch (_: NoSuchFieldException) { null }

private fun Class<*>.getDeclaredFieldOrNull(name: String): java.lang.reflect.Field? =
    try { getDeclaredField(name).apply { isAccessible = true } } catch (_: NoSuchFieldException) { null }
