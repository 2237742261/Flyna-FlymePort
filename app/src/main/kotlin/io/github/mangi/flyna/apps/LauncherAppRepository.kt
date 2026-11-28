package io.github.mangi.flyna.apps

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import androidx.core.graphics.createBitmap
import io.github.mangi.flyna.config.PinnedTarget
import java.text.Collator
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class LauncherAppRepository(private val context: Context) {
    private val worker =
        ThreadPoolExecutor(
            1,
            1,
            0L,
            TimeUnit.MILLISECONDS,
            ArrayBlockingQueue<Runnable>(1),
            { task -> Thread(task, THREAD_NAME) },
            ThreadPoolExecutor.DiscardOldestPolicy(),
        )
    private val mutableApps = MutableStateFlow<List<SelectableEntry>>(emptyList())
    val apps: StateFlow<List<SelectableEntry>> = mutableApps.asStateFlow()

    private val packageReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                refresh()
            }
        }

    init {
        val filter =
            IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_CHANGED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }
        // Repository 由 Application 持有到进程结束，因此接收器也只注册一次。
        context.registerReceiver(packageReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
    }

    fun refresh() {
        worker.execute {
            val launcherApps = context.getSystemService(LauncherApps::class.java) ?: return@execute
            val iconDensity =
                context.getSystemService(ActivityManager::class.java)?.launcherLargeIconDensity ?: 0
            val collator = Collator.getInstance(Locale.getDefault())
            mutableApps.value =
                launcherApps
                    .getActivityList(null, Process.myUserHandle())
                    .asSequence()
                    .filterNot { it.componentName.packageName == context.packageName }
                    .mapNotNull { info ->
                        try {
                            SelectableEntry(
                                target = PinnedTarget.App(info.componentName.packageName, info.componentName.className),
                                packageName = info.componentName.packageName,
                                label = info.label?.toString()?.trim().orEmpty().ifEmpty { info.componentName.packageName },
                                icon = info.getBadgedIcon(iconDensity).toFullBleedBitmap(),
                            )
                        } catch (_: RuntimeException) {
                            null
                        }
                    }
                    .distinctBy(SelectableEntry::target)
                    .sortedWith { first, second -> collator.compare(first.label, second.label) }
                    .toList()
        }
    }

    /**
     * 对 AdaptiveIconDrawable 直接绘制铺满的背景层与前景层，跳过 ROM 默认的圆角矩形外框遮罩，
     * 使 UI 层按 CircleShape 裁切时呈现饱满正圆（避免圆角矩形与圆形叠加产生八边形切角）。
     */
    private fun Drawable.toFullBleedBitmap(): Bitmap {
        val targetSize = (ICON_CACHE_SIZE_DP * context.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
        val result = createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        if (this is AdaptiveIconDrawable) {
            val copy = (constantState?.newDrawable(context.resources)?.mutate() as? AdaptiveIconDrawable) ?: this
            copy.setBounds(0, 0, targetSize, targetSize)
            val center = targetSize / 2
            val halfSpan = (targetSize / ADAPTIVE_VIEWPORT_DIVISOR).roundToInt()
            val fullLayerBounds = Rect(center - halfSpan, center - halfSpan, center + halfSpan, center + halfSpan)
            copy.background?.let { bg ->
                val b = bg.bounds
                if (b.isEmpty || b.left > 0 || b.top > 0 || b.right < targetSize || b.bottom < targetSize) {
                    bg.bounds = fullLayerBounds
                }
                bg.draw(canvas)
            }
            copy.foreground?.let { fg ->
                val b = fg.bounds
                if (b.isEmpty) {
                    fg.bounds = fullLayerBounds
                } else {
                    // ColorOS 对包装的传统图标会将 foreground 边界置为 (0, 0, w, h) 再于 hookDraw 中平移居中；
                    // 跳过 hookDraw 直接绘制时需按当前画布显式居中，同时保留系统算好的缩放宽高。
                    val w = b.width()
                    val h = b.height()
                    val left = (targetSize - w) / 2
                    val top = (targetSize - h) / 2
                    if (b.left != left || b.top != top) {
                        fg.setBounds(left, top, left + w, top + h)
                    }
                }
                fg.draw(canvas)
            }
            return result
        }
        val srcWidth = intrinsicWidth
        val srcHeight = intrinsicHeight
        val drawWidth: Int
        val drawHeight: Int
        if (srcWidth > 0 && srcHeight > 0 && srcWidth != srcHeight) {
            val scale = minOf(targetSize.toFloat() / srcWidth, targetSize.toFloat() / srcHeight)
            drawWidth = (srcWidth * scale).roundToInt().coerceIn(1, targetSize)
            drawHeight = (srcHeight * scale).roundToInt().coerceIn(1, targetSize)
        } else {
            drawWidth = targetSize
            drawHeight = targetSize
        }
        val left = (targetSize - drawWidth) / 2
        val top = (targetSize - drawHeight) / 2
        setBounds(left, top, left + drawWidth, top + drawHeight)
        draw(canvas)
        return result
    }

    private companion object {
        const val THREAD_NAME = "Flyna-AppCatalog"
        const val ICON_CACHE_SIZE_DP = 56f
        // AOSP AdaptiveIconDrawable 标准 108dp 图层到 72dp 可见视口的换算因子（4 / 3）。
        const val ADAPTIVE_VIEWPORT_DIVISOR = 1.3333334f
    }
}
