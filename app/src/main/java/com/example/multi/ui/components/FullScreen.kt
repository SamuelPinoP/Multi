package com.example.multi.ui.components

import android.graphics.Color
import android.os.Build
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import com.example.multi.util.findActivity

/**
 * Something over the whole screen, sheets, status bar and camera included:
 * dark, such as a photo (#865), or with the page still in sight under it when
 * it [isSeeThrough], such as the AI bar's listening panel (#899). Back closes
 * it, with [onClose].
 *
 * It's a window of its own. Compose's `Dialog` is one too, but before Android
 * 15 that ends where the status bar starts.
 */
@Composable
internal fun FullScreen(onClose: () -> Unit, isSeeThrough: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val composition = rememberCompositionContext()
    val currentContent by rememberUpdatedState(content)
    val currentOnClose by rememberUpdatedState(onClose)
    DisposableEffect(context) {
        val dialog = ComponentDialog(context, android.R.style.Theme_Material_NoActionBar)
        dialog.setContentView(
            ComposeView(dialog.context).apply {
                // The page's, so that what's here hears when the person leaves the app.
                setViewTreeLifecycleOwner(lifecycleOwner)
                setParentCompositionContext(composition)
                setContent { currentContent() }
            }
        )
        dialog.setOnCancelListener { currentOnClose() }
        dialog.window?.coverScreen(page = context.findActivity()?.window?.takeIf { isSeeThrough })
        dialog.show()
        onDispose { dialog.dismiss() }
    }
}

/**
 * Makes this window as large as the screen, also behind Android's bars.
 *
 * @param page the window that stays in sight, or null when this one hides it.
 */
internal fun Window.coverScreen(page: Window?) {
    setLayout(MATCH_PARENT, MATCH_PARENT)
    // From Android 12 on, those of Compose's dialogs would keep between the bars.
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) attributes = attributes.apply { fitInsetsTypes = 0 }
    if (page == null) {
        setWindowAnimations(android.R.style.Animation_Dialog)
    } else {
        setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
        setWindowAnimations(0) // Android's grows from the middle, and the edges of what's over the page would show.
        // Behind its three buttons, Android would add a strip of its own, which stays bright over the darker page (#980).
        // A photo keeps it: the buttons are white there, and hard to see on a bright one.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) isNavigationBarContrastEnforced = false
    }
    WindowCompat.setDecorFitsSystemWindows(this, false)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        attributes = attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
    // Without it, which Compose's dialogs are, Android paints both bars black.
    addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
    @Suppress("DEPRECATION") // From Android 15 on, they're see-through already.
    statusBarColor = Color.TRANSPARENT
    @Suppress("DEPRECATION")
    navigationBarColor = Color.TRANSPARENT
    val pages = page?.let { WindowCompat.getInsetsController(it, it.decorView) }
    WindowCompat.getInsetsController(this, decorView).apply {
        isAppearanceLightStatusBars = pages?.isAppearanceLightStatusBars ?: false
        isAppearanceLightNavigationBars = pages?.isAppearanceLightNavigationBars ?: false
    }
}
