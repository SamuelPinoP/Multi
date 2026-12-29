package com.example.multi

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.awaitCancellation

/**
 * Waits for the keyboard that the text field with the focus asked for, before a test takes the activity away. The
 * keyboard comes up a moment after the field asks, so without this a test would leave the app sometimes before it's
 * up and sometimes after. With it, a test always leaves the way a person who was typing does, with the keyboard up:
 * the moment Compose 1.6 crashed at on CI's emulator (#819), which `LeavingWhileTypingTest` now guards. On a phone
 * with no keyboard, this gives up after [TIMEOUT_MS] and goes on.
 */
internal fun ComposeTestRule.waitForTheKeyboard() {
    waitForIdle()
    val field = try {
        onAllNodes(isFocused() and hasSetTextAction()).fetchSemanticsNodes().firstOrNull()
    } catch (e: IllegalStateException) {
        null // No screen is drawn.
    }
    val window = (field?.root as? ViewRootForTest)?.view ?: return
    try {
        waitUntil(TIMEOUT_MS) {
            var isUp = false
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                isUp = ViewCompat.getRootWindowInsets(window)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            }
            isUp
        }
    } catch (e: ComposeTimeoutException) {
        // No keyboard came, so none can still be coming.
    }
}

/**
 * Closes the keyboard, as Back does while it's up, and waits until it's gone: only then do the tabs and the AI bar come
 * back, on a page that has them.
 */
internal fun ComposeTestRule.closeTheKeyboard() {
    waitForTheKeyboard()
    val window = activityInFront().window
    val page = window.decorView
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    instrumentation.runOnMainSync { WindowCompat.getInsetsController(window, page).hide(WindowInsetsCompat.Type.ime()) }
    waitUntil(TIMEOUT_MS) {
        var isGone = false
        instrumentation.runOnMainSync { isGone = ViewCompat.getRootWindowInsets(page)?.isVisible(WindowInsetsCompat.Type.ime()) == false }
        isGone
    }
}

/**
 * Shows [content] with the phone's keyboard kept out, for a test that moves the cursor (`performTextInputSelection()`).
 * A moment after a field gets the focus, the keyboard says which word it underlines. When that comes between the move and
 * the next time the field is drawn, Compose puts the cursor back: on CI's emulator, spoken words then went in at the end
 * (#816).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun WithoutTheKeyboard(content: @Composable () -> Unit) =
    InterceptPlatformTextInput({ _, _ -> awaitCancellation() }, content)

/**
 * Taps the node, as `performClick()` does, but where it is at that moment, also while the keyboard comes up and moves
 * it. `performClick()` looks where the node is and then waits for the main thread to tap there: on CI's slow emulator
 * the keyboard came in between, so it tapped where a sheet's Save had been, and the sheet stayed open (#765).
 */
@OptIn(ExperimentalComposeUiApi::class)
internal fun SemanticsNodeInteraction.tap(): SemanticsNodeInteraction {
    var isTapped = false
    while (!isTapped) {
        val node = fetchSemanticsNode("Failed to tap.")
        val root = node.root as ViewRootForTest
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            root.measureAndLayoutForTest()
            if (!node.layoutInfo.isAttached) return@runOnMainSync // The screen changed meanwhile: look for it again.
            root.view.tap(node.boundsInRoot.center)
            isTapped = true
        }
    }
    return this
}

private fun View.tap(place: Offset) {
    val (left, top) = IntArray(2).also { getLocationOnScreen(it) }.map { it.toFloat() }
    val time = SystemClock.uptimeMillis()
    listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
        val event = MotionEvent.obtain(time, time, action, left + place.x, top + place.y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        event.offsetLocation(-left, -top) // Where it is in the view; the event still knows where it was on the screen.
        dispatchTouchEvent(event)
        event.recycle()
    }
}
