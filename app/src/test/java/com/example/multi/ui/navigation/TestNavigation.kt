package com.example.multi.ui.navigation

import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import androidx.test.core.app.ApplicationProvider

/** An app that's open, so the navigation library keeps the screens of the sections that aren't in front. */
private class OpenApp : LifecycleOwner {
    override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
}

/** The app's navigation graph, with every screen and nothing drawn, starting on Home. */
internal fun testController(): NavHostController =
    NavHostController(ApplicationProvider.getApplicationContext<Context>()).apply {
        setLifecycleOwner(OpenApp())
        setViewModelStore(ViewModelStore())
        navigatorProvider.addNavigator(ComposeNavigator())
        graph = createGraph(startDestination = ScreenTypes.home.pattern) {
            ScreenTypes.all.forEach { type -> composable(type.pattern, type.arguments) {} }
        }
    }
