package com.example.multi.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

/**
 * Runs [onLeave] when the person can no longer see this screen: they went to
 * another one, went back, or left the app. It may run twice for the same
 * reason, and always runs before the screen's ViewModels are cleared.
 */
@Composable
fun LeaveEffect(onLeave: () -> Unit) {
    val currentOnLeave by rememberUpdatedState(onLeave)
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { currentOnLeave() }
    DisposableEffect(Unit) {
        onDispose { currentOnLeave() }
    }
}
