package com.example.multi

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkIntent
import org.junit.Assert.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * How long a test waits for something before it fails. A wait ends as soon as
 * that is there, so this is far longer than it should take: CI's emulator draws
 * whole screens without a GPU, and [SlowBackgroundWork] slows the app on purpose.
 */
internal const val TIMEOUT_MS = 20_000L

/**
 * Opens a link as the widget and the notifications do while the app is open,
 * and goes on once the app has it. Android hands the link over some time after
 * `startActivity()` returns, and `waitForIdle()` doesn't wait for that: without
 * this wait, a Back that comes next can be there first.
 */
internal fun ComposeTestRule.openLink(screen: Screen) {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val arrived = CountDownLatch(1)
    activityInFront().addOnNewIntentListener { arrived.countDown() }
    context.startActivity(linkIntent(context, screen))
    assertTrue("The app never got the link to $screen", arrived.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
    waitForIdle()
}

/** The app's activity that is in front. */
internal fun activityInFront(): ComponentActivity {
    var inFront: List<ComponentActivity> = emptyList()
    InstrumentationRegistry.getInstrumentation().runOnMainSync {
        inFront = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
            .filterIsInstance<ComponentActivity>()
    }
    return inFront.single()
}
