package io.github.mangi.flyna.platform.coloros

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Display
import io.github.mangi.flyna.gesture.CornerSide
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/** 每次提交都重新校验组件，并按 ColorOS 侧边栏自由窗协议启动，不退化为普通全屏启动。 */
@SuppressLint("BlockedPrivateApi", "PrivateApi")
internal class ColorOsFreeformLauncher(
    private val context: Context,
) {
    private val zoomAccess: ZoomWindowAccess? by lazy { resolveZoomWindowAccess() }
    private val setOplusFlagsMethod: Method? by lazy {
        try {
            Intent::class.java.getMethod("setOplusFlags", Int::class.javaPrimitiveType)
        } catch (_: NoSuchMethodException) {
            null
        }
    }
    private val getCurrentUserMethod: Method? by lazy {
        try {
            ActivityManager::class.java.getMethod("getCurrentUser")
        } catch (_: NoSuchMethodException) {
            null
        }
    }

    fun launch(component: ComponentName, side: CornerSide): FreeformLaunchResult {
        if (!isLaunchable(component)) return FreeformLaunchResult.TargetUnavailable

        val intent =
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        try {
            setOplusFlagsMethod?.invoke(intent, OPLUS_FLAG_MULTI_APP_SKIP_CHOOSER)
        } catch (_: ReflectiveOperationException) {
        } catch (_: RuntimeException) {
        }

        val zoomSide = if (side == CornerSide.Left) ZOOM_AT_LEFT_SIDE else ZOOM_AT_RIGHT_SIDE
        val options = createSidebarZoomOptions(zoomSide)
        val userId = currentUserId()

        val access = zoomAccess
        if (access != null) {
            return try {
                val manager = access.getInstance.invoke(null)
                    ?: return FreeformLaunchResult.Failed("FREEFORM_ZOOM_MANAGER_UNAVAILABLE", null)
                val result = access.startZoomWindow.invoke(
                    manager,
                    intent,
                    options,
                    userId,
                    context.packageName,
                ) as? Int ?: -1
                if (result >= 0) {
                    FreeformLaunchResult.Started
                } else {
                    FreeformLaunchResult.Failed("FREEFORM_ZOOM_START_REJECTED_$result", null)
                }
            } catch (exception: InvocationTargetException) {
                val cause = exception.cause
                if (cause is Error) throw cause
                if (cause is SecurityException) {
                    FreeformLaunchResult.Failed("FREEFORM_LAUNCH_SECURITY_REJECTED", cause)
                } else {
                    FreeformLaunchResult.Failed("FREEFORM_LAUNCH_START_FAILED", cause)
                }
            } catch (exception: ReflectiveOperationException) {
                FreeformLaunchResult.Failed("FREEFORM_ZOOM_INVOKE_FAILED", exception)
            } catch (exception: RuntimeException) {
                FreeformLaunchResult.Failed("FREEFORM_LAUNCH_START_FAILED", exception)
            }
        }

        val fallbackOptions = createPlatformFallbackOptions(zoomSide)
        return try {
            context.startActivity(intent, fallbackOptions)
            FreeformLaunchResult.Started
        } catch (exception: SecurityException) {
            FreeformLaunchResult.Failed("FREEFORM_LAUNCH_SECURITY_REJECTED", exception)
        } catch (exception: RuntimeException) {
            FreeformLaunchResult.Failed("FREEFORM_LAUNCH_START_FAILED", exception)
        }
    }

    private fun isLaunchable(component: ComponentName): Boolean =
        try {
            context.packageManager
                .getActivityInfo(component, PackageManager.ComponentInfoFlags.of(0))
                .let { info -> info.enabled && info.applicationInfo.enabled && info.exported }
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (_: RuntimeException) {
            false
        }

    private fun currentUserId(): Int =
        try {
            (getCurrentUserMethod?.invoke(null) as? Int) ?: 0
        } catch (_: ReflectiveOperationException) {
            0
        } catch (_: RuntimeException) {
            0
        }

    private fun createSidebarZoomOptions(zoomSide: Int): Bundle =
        ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle().apply {
            putInt(EXTRA_WINDOW_MODE, FLEXIBLE_WINDOWING_MODE)
            putInt(KEY_SPLASH_SCREEN_STYLE, SPLASH_SCREEN_STYLE_SOLID_COLOR)
            putInt(KEY_START_ZOOM_AT_OTHER_SIDE, zoomSide)
        }

    private fun createPlatformFallbackOptions(zoomSide: Int): Bundle =
        Bundle().apply {
            putInt(ZOOM_FLAGS_KEY, zoomSide)
            putInt(WINDOWING_MODE_KEY, FLEXIBLE_WINDOWING_MODE)
            putInt(KEY_SPLASH_SCREEN_STYLE, SPLASH_SCREEN_STYLE_SOLID_COLOR)
            try {
                ActivityOptions.makeBasic().let { options ->
                    ActivityOptions::class.java
                        .getDeclaredMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                        .also { it.isAccessible = true }
                        .invoke(options, FLEXIBLE_WINDOWING_MODE)
                    putAll(options.toBundle())
                }
            } catch (_: ReflectiveOperationException) {
            } catch (_: RuntimeException) {
            }
        }

    private fun resolveZoomWindowAccess(): ZoomWindowAccess? =
        try {
            val managerClass = Class.forName(ZOOM_MANAGER_CLASS)
            val getInstance = managerClass.getMethod("getInstance")
            val startZoomWindow = managerClass.getMethod(
                "startZoomWindow",
                Intent::class.java,
                Bundle::class.java,
                Int::class.javaPrimitiveType,
                String::class.java,
            )
            ZoomWindowAccess(getInstance, startZoomWindow)
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: LinkageError) {
            null
        }

    private class ZoomWindowAccess(
        val getInstance: Method,
        val startZoomWindow: Method,
    )

    private companion object {
        const val ZOOM_MANAGER_CLASS = "com.oplus.zoomwindow.OplusZoomWindowManager"
        const val FLEXIBLE_WINDOWING_MODE = 100
        const val ZOOM_AT_LEFT_SIDE = 13
        const val ZOOM_AT_RIGHT_SIDE = 14
        const val SPLASH_SCREEN_STYLE_SOLID_COLOR = 1
        const val OPLUS_FLAG_MULTI_APP_SKIP_CHOOSER = 2048
        const val EXTRA_WINDOW_MODE = "extra_window_mode"
        const val KEY_SPLASH_SCREEN_STYLE = "android.activity.splashScreenStyle"
        const val KEY_START_ZOOM_AT_OTHER_SIDE = "start_zoom_at_other_side"
        const val WINDOWING_MODE_KEY = "android.activity.windowingMode"
        const val ZOOM_FLAGS_KEY = "android:activity.mZoomLaunchFlags"
    }
}

internal sealed interface FreeformLaunchResult {
    data object Started : FreeformLaunchResult

    data object TargetUnavailable : FreeformLaunchResult

    data class Failed(
        val diagnosticCode: String,
        val cause: Throwable?,
    ) : FreeformLaunchResult
}
