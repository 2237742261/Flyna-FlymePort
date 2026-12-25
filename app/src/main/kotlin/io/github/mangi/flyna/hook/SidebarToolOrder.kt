package io.github.mangi.flyna.hook

import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method

/**
 * 把「工具」分组的前四项固定成扫一扫/付款这四个高频入口（移植自 Flyme 小窗）。
 * 只在侧边栏进程装一次；匹配不到就不动原列表，避免把顺序改坏。
 */
internal class SidebarToolOrder(
    private val module: XposedModule,
    private val log: (Int, String, Throwable?) -> Unit,
) {
    fun install(loader: ClassLoader) {
        try {
            val helper = loader.loadClass(ENTRY_HELPER_CLASS)
            val method: Method =
                helper.declaredMethods.firstOrNull {
                    it.name == "getAllAppListForTool" && it.parameterCount == 0
                } ?: helper.declaredMethods.firstOrNull {
                    // SmartSideBar 17.13.0 把 getAllAppListForTool 改成静态 d()，返回工具列表。
                    it.name == "d" && it.parameterCount == 0 &&
                        java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                        List::class.java.isAssignableFrom(it.returnType)
                } ?: return
            val beanClass = loader.loadClass(BEAN_CLASS)
            val label = beanClass.methodOrNull("getLabel")
            val labelField = beanClass.fieldOrNull("b")
            if (label == null && labelField == null) return
            module.hook(method)
                .setId("flyna.sidebar.tool_order")
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val original = chain.proceed()
                    val list = original as? List<*> ?: return@intercept original
                    reorder(list) { bean -> runCatching { label?.invoke(bean) ?: labelField?.get(bean) }.getOrNull()?.toString() }
                }
            log(Log.INFO, "TOOL_ORDER_HOOK_INSTALLED", null)
        } catch (throwable: Throwable) {
            log(Log.WARN, "TOOL_ORDER_HOOK_FAILED", throwable as? Exception)
        }
    }

    private fun reorder(list: List<*>, labelOf: (Any?) -> String?): List<*> {
        if (list.size < HEAD_ORDER.size) return list
        val current = list.take(HEAD_ORDER.size).map { bean -> labelOf(bean) }
        if (HEAD_ORDER.indices.all { index -> matches(HEAD_ORDER[index], current.getOrNull(index)) }) {
            return list
        }
        val used = HashSet<Any>()
        val head =
            HEAD_ORDER.mapNotNull { name ->
                list.firstOrNull { bean ->
                    bean != null && !used.contains(bean) && matches(name, labelOf(bean))
                }?.also { used.add(it) }
            }
        if (head.size != HEAD_ORDER.size) {
            log(Log.INFO, "TOOL_ORDER_MISS " + list.take(8).map(labelOf), null)
            return list
        }
        log(Log.INFO, "TOOL_ORDER_APPLIED " + head.map(labelOf), null)
        return head + list.filterNot { bean -> head.any { it === bean } }
    }

    private fun matches(name: String, label: String?): Boolean {
        if (label == null) return false
        val expected = name.replace(" ", "")
        val actual = label.replace(" ", "")
        return actual == expected || actual.contains(expected)
    }

    private companion object {
        const val ENTRY_HELPER_CLASS =
            "com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.EntryBeanHelper"
        const val BEAN_CLASS =
            "com.oplus.smartsidebar.panelview.edgepanel.data.entrybeans.models.beans.EntryBean"
        val HEAD_ORDER = listOf("微信扫一扫", "支付宝扫一扫", "微信支付", "支付宝付款")
    }
}

private fun Class<*>.methodOrNull(name: String, vararg args: Class<*>): Method? =
    try { getMethod(name, *args) } catch (_: NoSuchMethodException) { null }

private fun Class<*>.fieldOrNull(name: String): java.lang.reflect.Field? =
    try { getField(name) } catch (_: NoSuchFieldException) { null }
