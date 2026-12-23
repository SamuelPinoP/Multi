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
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner

/**
 * Something dark over the whole screen, sheets, status bar and camera included,
 * such as a photo (#865). Back closes it, with [onClose].
 *
 * It's a window of its own. Compose's `Dialog` is one too, but before Android
 * 15 that ends where the status bar starts.
 */
@Composable
internal fun FullScreen(onClose: () -> Unit, content: @Composable () -> Unit) {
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
        dialog.window?.coverScreen()
        dialog.show()
        onDispose { dialog.dismiss() }
    }
}

private fun Window.coverScreen() {
    setLayout(MATCH_PARENT, MATCH_PARENT)
    setWindowAnimations(android.R.style.Animation_Dialog)
    WindowCompat.setDecorFitsSystemWindows(this, false)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        attributes = attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
    @Suppress("DEPRECATION") // From Android 15 on, they're see-through already.
    statusBarColor = Color.TRANSPARENT
    @Suppress("DEPRECATION")
    navigationBarColor = Color.TRANSPARENT
    WindowCompat.getInsetsController(this, decorView).apply {
        isAppearanceLightStatusBars = false
        isAppearanceLightNavigationBars = false
    }
}
