package io.github.mangi.flyna.platform.coloros

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.view.isNotEmpty
import io.github.mangi.flyna.config.ModulePreferences
import io.github.mangi.flyna.window.AllAppsPanelGeometry
import io.github.mangi.flyna.window.AllAppsPanelMotion

/** 独立窗口只承载本次新建的全部内容；不挂接原侧栏父视图，也不改变其状态机。 */
internal class ColorOsAllAppsWindow(
    private val context: Context,
    val content: ColorOsAllAppsContent,
    private val onShown: () -> Unit,
    private val onClosed: () -> Unit,
    private val onExitStarted: () -> Unit,
    private val beforeTool: (() -> Unit) -> Unit,
    private val onFailure: (Exception) -> Unit,
) {
    private val manager = context.getSystemService(WindowManager::class.java)
    /** 面板整体等比缩放比例（移植自 Flyme 小窗的 panelScale）；50-100，存 Settings.Global。 */
    private val panelScale: Float =
        (android.provider.Settings.Global.getInt(
            context.contentResolver,
            PANEL_SCALE_KEY,
            ModulePreferences.DEFAULT_PANEL_SCALE,
        ) / 100f).coerceIn(0.5f, 1f)
    private val card = content.createCard()
    private var attached = false
    private var closed = false
    private var exiting = false
    private var entering = true
    private var animationStart = 0L
    private var durationScale = 1f
    private var notified = false
    private var hiddenAction: (() -> Unit)? = null
    private val dimensions = content.dimensions()
    private val mode = content.mode()
    private val leftSide = content.leftSide()
    private var insets: WindowInsets? = null
    private var initialBounds: AllAppsPanelGeometry.Bounds? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var backDispatcher: OnBackInvokedDispatcher? = null
    private val backCallback = OnBackInvokedCallback { back() }
    private val animation = Runnable { animateFrame() }
    private val timeout = Runnable { dismiss() }
    private val firstFrame = ViewTreeObserver.OnPreDrawListener { prepareFirstFrame() }
    private var waitingForFirstFrame = true
    private val root = object : FrameLayout(context) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            // 根窗口覆盖全屏并消费窗外触摸；点击卡片外空白由 setOnClickListener 收起。
            if (exiting || entering) return true
            resetTimeout()
            return super.dispatchTouchEvent(event)
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) back()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            backDispatcher = findOnBackInvokedDispatcher()?.also {
                it.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback)
            }
        }

        override fun onDetachedFromWindow() {
            Log.w(TAG, "onDetachedFromWindow", Throwable())
            backDispatcher?.unregisterOnBackInvokedCallback(backCallback)
            backDispatcher = null
            super.onDetachedFromWindow()
            if (!closed) dispose()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            placeCard()
        }
    }

    init {
        root.setBackgroundColor(0)
        root.isFocusableInTouchMode = true
        root.clipChildren = false
        card.alpha = 0f
        card.visibility = View.INVISIBLE
        content.view.alpha = 0f
        card.isClickable = true
        val metrics = manager.currentWindowMetrics
        val safe = metrics.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        val initial = AllAppsPanelGeometry.calculate(
            metrics.bounds.width(), metrics.bounds.height(), dimensions, mode, leftSide,
            safe.left, safe.top, safe.right, safe.bottom, verticalShift = verticalShiftPx(),
        )
        initialBounds = initial
        // 根窗口透明且覆盖全屏，仅负责吃住窗外触摸；实际可见内容仍是按几何放置的小卡片。
        @SuppressLint("RtlHardcoded")
        val cardLayout = FrameLayout.LayoutParams(initial.width, initial.height).apply {
            leftMargin = initial.left
            topMargin = initial.top
            gravity = Gravity.TOP or Gravity.LEFT
        }
        root.addView(card, cardLayout)
        // 点卡片外空白收起面板；搜索状态也一样（输入法窗口在面板之上，键盘按键不会落到这里，
        // 所以打字时不会误关；只有真正点到面板外空白才关闭）。
        root.setOnClickListener { dismiss() }
        root.setOnApplyWindowInsetsListener { _, value ->
            insets = value
            placeCard()
            value
        }
        content.bindClose { dismiss() }
    }

    fun show() {
        check(!attached && !closed)
        val params = WindowManager.LayoutParams(
            -1,
            -1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            // 窗口输入区域需覆盖屏幕以拦截并消费窗外触摸；根背景透明，视觉上只有面板卡片。
            gravity = Gravity.TOP or Gravity.LEFT
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            setFitInsetsTypes(0)
            title = "FlynaAllApps"
        }
        windowParams = params
        manager.addView(root, params)
        attached = true
        root.viewTreeObserver.addOnPreDrawListener(firstFrame)
        root.requestApplyInsets()
        root.requestFocus()
    }

    private fun prepareFirstFrame(): Boolean {
        if (closed) return true
        if (!waitingForFirstFrame) return true
        return try {
            val layout = card.layoutParams as FrameLayout.LayoutParams
            if (root.width <= 0 || root.height <= 0 || insets == null ||
                card.isLayoutRequested || card.width != layout.width || card.height != layout.height ||
                card.left != layout.leftMargin || card.top != layout.topMargin || !content.attachBlur()
            ) return false
            card.pivotX = if (leftSide) 0f else card.width.toFloat()
            card.pivotY = card.height / 2f
            val initial = AllAppsPanelMotion.enter(0f)
            card.scaleX = initial.scale * panelScale
            card.scaleY = initial.scale * panelScale
            content.view.alpha = initial.alpha
            card.alpha = 1f
            card.visibility = View.VISIBLE
            applyGestureExclusion()
            waitingForFirstFrame = false
            root.viewTreeObserver.removeOnPreDrawListener(firstFrame)
            startAnimation()
            resetTimeout()
            true
        } catch (exception: Exception) {
            onFailure(exception)
            dispose()
            true
        }
    }

    /** 配置变化后按新的可用区域与 insets 重新摆放卡片。 */
    fun refit() {
        if (closed || !attached) return
        placeCard()
    }

    fun isShown(): Boolean = attached && !closed && !exiting && !entering &&
        root.isShown && card.width > 0 && content.view.isNotEmpty()

    fun beginItemClick(afterHidden: (() -> Unit)? = null): Boolean {
        if (!isShown()) return false
        hiddenAction = afterHidden
        dismiss()
        return true
    }

    fun dismiss() {
        if (closed || exiting) return
        Log.w(TAG, "dismiss", Throwable())
        exiting = true
        entering = false
        onExitStarted()
        root.removeCallbacks(timeout)
        if (waitingForFirstFrame) {
            dispose()
            return
        }
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(root.windowToken, 0)
        root.clearFocus()
        content.clearFocusForClose()
        startAnimation()
    }

    fun dispose() {
        if (closed) return
        Log.w(TAG, "dispose", Throwable())
        closed = true
        if (root.viewTreeObserver.isAlive) root.viewTreeObserver.removeOnPreDrawListener(firstFrame)
        hiddenAction = null
        root.removeCallbacks(animation)
        root.removeCallbacks(timeout)
        try {
            content.close()
        } catch (exception: Exception) {
            onFailure(exception)
        } finally {
            if (attached) {
                attached = false
                windowParams = null
                try {
                    manager.removeViewImmediate(root)
                } catch (_: IllegalArgumentException) {
                    // 系统已移除窗口。
                }
            }
            root.removeAllViews()
            onClosed()
        }
    }

    private fun verticalShiftPx(): Int =
        if (mode == AllAppsPanelGeometry.Mode.Landscape) 0
        else (112f * context.resources.displayMetrics.density).toInt()

    private fun back() = safely {
        if (!exiting && !content.leaveSearch()) dismiss()
    }

    // leftMargin 是物理坐标，必须与初次放置使用同一坐标系。
    @SuppressLint("RtlHardcoded")
    private fun placeCard() {
        if (closed || root.width <= 0 || root.height <= 0) return
        val safe = insets?.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        // 键盘弹出只改变 IME 层，不参与面板位置计算。
        val bounds = AllAppsPanelGeometry.calculate(
            root.width, root.height, dimensions, mode, leftSide,
            safe?.left ?: 0, safe?.top ?: 0, safe?.right ?: 0, safe?.bottom ?: 0, verticalShift = verticalShiftPx(),
        )
        val params = card.layoutParams as FrameLayout.LayoutParams
        if (params.width == bounds.width && params.height == bounds.height &&
            params.leftMargin == bounds.left && params.topMargin == bounds.top
        ) return
        params.width = bounds.width
        params.height = bounds.height
        params.leftMargin = bounds.left
        params.topMargin = bounds.top
        params.gravity = Gravity.TOP or Gravity.LEFT
        card.layoutParams = params
        applyGestureExclusion()
    }

    /** 把卡片区域从系统边缘手势里排除，减少横屏滑动时被系统手势抢走。 */
    private fun applyGestureExclusion() {
        val params = card.layoutParams as? FrameLayout.LayoutParams ?: return
        if (params.width <= 0 || params.height <= 0) return
        val rect =
            android.graphics.Rect(
                params.leftMargin,
                params.topMargin,
                params.leftMargin + params.width,
                params.topMargin + params.height,
            )
        try {
            root.systemGestureExclusionRects = listOf(rect)
        } catch (_: RuntimeException) {
            // 老系统或系统限制忽略即可
        }
    }

    private fun startAnimation() {
        root.removeCallbacks(animation)
        durationScale = ValueAnimator.getDurationScale()
        animationStart = SystemClock.uptimeMillis()
        if (!ValueAnimator.areAnimatorsEnabled() || durationScale <= 0f) {
            if (exiting) finishExit() else finishEnter()
            return
        }
        root.postOnAnimation(animation)
    }

    private fun animateFrame(): Unit = safely {
        if (closed) return@safely
        val elapsed = (SystemClock.uptimeMillis() - animationStart) / durationScale
        val frame = if (exiting) AllAppsPanelMotion.exit(elapsed / 1_000f) else AllAppsPanelMotion.enter(elapsed / 1_000f)
        // 材质底色不参与入场渐变，只有内容淡入；避免暗色桌面透入后再变亮。
        card.alpha = if (exiting) frame.alpha else 1f
        content.view.alpha = if (exiting) 1f else frame.alpha
        card.pivotX = if (leftSide) 0f else card.width.toFloat()
        card.pivotY = card.height / 2f
        card.scaleX = frame.scale * panelScale
        card.scaleY = frame.scale * panelScale
        content.updateBlur(if (exiting) frame.alpha else 1f)
        if (exiting && (frame.alpha <= AllAppsPanelMotion.EXIT_ALPHA_THRESHOLD || elapsed >= AllAppsPanelMotion.MAX_DURATION_MS)) {
            finishExit()
        } else if (!exiting && ((frame.alpha >= 0.997f && frame.scale >= 0.997f) || elapsed >= AllAppsPanelMotion.MAX_DURATION_MS)) {
            finishEnter()
        } else {
            root.postOnAnimation(animation)
        }
    }

    private fun finishEnter() {
        entering = false
        card.alpha = 1f
        content.view.alpha = 1f
        card.scaleX = panelScale
        card.scaleY = panelScale
        content.updateBlur(1f)
        if (!notified) {
            notified = true
            onShown()
        }
    }

    private fun finishExit() {
        card.alpha = 0f
        root.setBackgroundColor(0)
        content.updateBlur(0f)
        val action = hiddenAction
        hiddenAction = null
        if (action == null) {
            dispose()
            return
        }
        // 先提交不可见帧，再执行原厂工具；短暂保留窗口所有权供系统判断前台发起者。
        root.postOnAnimation {
            safely {
                if (closed) return@safely
                beforeTool {
                    safely {
                        if (closed) return@safely
                        action()
                        root.postOnAnimation { if (!closed) dispose() }
                    }
                }
            }
        }
    }

    private fun resetTimeout() {
        root.removeCallbacks(timeout)
        root.postDelayed(timeout, 120_000L)
    }

    private inline fun safely(action: () -> Unit) {
        try {
            action()
        } catch (exception: Exception) {
            onFailure(exception)
            dispose()
        }
    }

    private companion object {
        const val TAG = "FlynaPanel"
        /** 面板缩放比例由设置广播写入；与 Flyme 版语义一致，50-100。 */
        const val PANEL_SCALE_KEY = "flyna_panel_scale"
    }
}
