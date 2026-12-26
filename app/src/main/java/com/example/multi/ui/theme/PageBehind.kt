package com.example.multi.ui.theme

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.provider.Settings
import android.view.View
import androidx.compose.animation.core.EaseOut
import androidx.compose.material3.DrawerDefaults
import androidx.compose.material3.DrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.pow
import kotlin.math.sqrt

// What is behind a sheet, a dialog or the menu looks as on AI Multi's web (#972). The web lays the same overlay under each
// of them, which blurs all that is behind it and then shades it with the scrim.
//
// Here a sheet and a dialog are windows of their own, over the page's. Android can blur what is behind a window, but only
// on some phones, and never in battery saver. So each window blurs and shades itself, once for each overlay that the web
// would have over it. The menu is in the page's window.

/** How far the web's overlay blurs: the standard deviation of CSS's `blur(2px)`. */
private val OverlayBlur = 2.dp

/** The app's windows, in the order they were asked for: the page's, then those of the sheets and dialogs over it. */
internal class OpenWindows {
    private val windows = mutableListOf<OpenWindow>()

    fun add(window: OpenWindow) {
        windows += window
        layOverlays()
    }

    fun remove(window: OpenWindow) {
        windows -= window
        layOverlays()
    }

    fun setOpen(window: OpenWindow, isOpen: Boolean) {
        if (window.isOpen == isOpen) return
        window.isOpen = isOpen
        layOverlays()
    }

    /** Each window has as many overlays as there are sheets and dialogs open over it. */
    private fun layOverlays() = windows.forEachIndexed { place, window ->
        window.overlays = windows.drop(place + 1).count { it.isOpen }
    }
}

/** One of the [OpenWindows]. A sheet's is there before the sheet comes in, and until it has left: it [isOpen] in between. */
internal class OpenWindow(var isOpen: Boolean) {
    private var root: View? = null
    private var isDialog = false
    private var scrim = Color.Transparent
    private var shown = 0f

    /** Not one of Compose's: those take a few frames to start, which are slow ones while a new window comes in. */
    private val animator by lazy {
        ValueAnimator().apply {
            duration = MultiMotion.DurationScrim.toLong()
            interpolator = TimeInterpolator(EaseOut::transform)
            addUpdateListener {
                shown = it.animatedValue as Float
                draw()
            }
        }
    }

    var overlays = 0
        set(value) {
            if (value == field) return
            field = value
            if (root != null && ValueAnimator.areAnimatorsEnabled()) {
                animator.setFloatValues(shown, value.toFloat())
                animator.start()
                animator.currentPlayTime = FRAME_MS // Its first step is in the frame that's being made.
            } else {
                shown = value.toFloat()
                draw()
            }
        }

    /** Its content is there, in the window that [root] is all of. */
    fun isIn(root: View, isDialog: Boolean, scrim: Color) {
        this.root = root
        this.isDialog = isDialog
        this.scrim = scrim
        draw()
    }

    /** Each overlay shades what the one before it let through, and blurs what that one had blurred. */
    private fun draw() {
        val root = root ?: return
        val shade = scrim.copy(alpha = 1 - (1 - scrim.alpha).pow(shown))
        root.shade(shade, blur = OverlayBlur.value * root.resources.displayMetrics.density * sqrt(shown), isDialog)
    }

    private companion object {
        const val FRAME_MS = 16L
    }
}

private val LocalOpenWindows = staticCompositionLocalOf<OpenWindows?> { null }

/** The page's window. The sheets and dialogs that [content] opens are over it. */
@Composable
internal fun PageWindow(content: @Composable () -> Unit) {
    if (LocalOpenWindows.current != null) return content() // A part of the page that has a theme of its own.
    CompositionLocalProvider(LocalOpenWindows provides remember { OpenWindows() }) {
        ShadedWindow(rememberOpenWindow(isOpen = true))
        content()
    }
}

/** The window of the sheet or the dialog that is called next. [ShadedWindow] or [ShadedDialog] goes in it. */
@Composable
internal fun rememberOpenWindow(isOpen: Boolean): OpenWindow {
    val windows = LocalOpenWindows.current
    val window = remember { OpenWindow(isOpen) }
    DisposableEffect(windows) {
        windows?.add(window)
        onDispose { windows?.remove(window) }
    }
    SideEffect { windows?.setOpen(window, isOpen) }
    return window
}

/** Goes in the [window]: while others are open over it, it looks as on the web. */
@Composable
internal fun ShadedWindow(window: OpenWindow, isDialog: Boolean = false) {
    val view = LocalView.current
    val scrim = MultiTheme.colors.scrim
    SideEffect { window.isIn(view.rootView, isDialog, scrim) }
}

/** Goes in a dialog's [window], for which Android would dim those behind it. */
@Composable
internal fun ShadedDialog(window: OpenWindow) {
    val dialog = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect { dialog?.setDimAmount(0f) }
    ShadedWindow(window, isDialog = true)
}

/**
 * Blurs all of the window that this is the root of, with a standard deviation of [blur] pixels, and lays [shade] over it.
 *
 * The page and a sheet end where the screen does. Past that, the blur takes their mirror image, as the web's does. A dialog
 * ends within the screen, and its mirror image would show around it (#982), so the blur takes nothing past its edges.
 */
private fun View.shade(shade: Color, blur: Float, isDialog: Boolean) {
    if (shade.alpha == 0f) {
        setLayerType(View.LAYER_TYPE_NONE, null)
    } else {
        // Only over what the window draws: around a sheet or a dialog, the window below shows, with a shade of its own.
        val filter = PorterDuffColorFilter(shade.toArgb(), PorterDuff.Mode.SRC_ATOP)
        setLayerType(View.LAYER_TYPE_HARDWARE, Paint().apply { colorFilter = filter })
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val radius = blurRadius(blur)
        val canBlur = radius > 0 && context.canBlur()
        val pastTheEdges = if (isDialog) Shader.TileMode.DECAL else Shader.TileMode.MIRROR
        setRenderEffect(if (canBlur) RenderEffect.createBlurEffect(radius, radius, pastTheEdges) else null)
    }
}

/** The page behind the menu: blurred as far as the [menu] is open, which is how far Material shades it. */
internal fun Modifier.behindMenu(menu: DrawerState, context: Context): Modifier = graphicsLayer {
    val open = 1 + menu.currentOffset / DrawerDefaults.MaximumDrawerWidth.toPx() // Not a number until the menu has its place.
    val radius = blurRadius(OverlayBlur.toPx() * open)
    renderEffect = if (radius > 0 && context.canBlur()) BlurEffect(radius, radius, TileMode.Mirror) else null
}

/** What Android calls the radius of a blur with this standard [deviation], in pixels. CSS goes by the deviation. */
internal fun blurRadius(deviation: Float): Float = (deviation - 0.5f) / 0.57735f

/**
 * Android can blur from version 12 on. A person can turn that off with "Reduce blur effects", in Accessibility, or with the
 * older developer option "Allow window-level blurs": both are this setting.
 */
private fun Context.canBlur(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && Settings.Global.getInt(contentResolver, "disable_window_blurs", 0) == 0
