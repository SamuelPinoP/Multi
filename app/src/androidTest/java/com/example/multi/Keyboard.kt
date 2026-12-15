package com.example.multi

import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry

/**
 * Waits for the keyboard that the text field with the focus asked for, before a test takes the activity away. The
 * keyboard comes up a moment after the field asks, and taking the activity away before it's up can crash Compose
 * 1.6's text field (#819): on CI's emulator, a test that closed the app as a note opened took the app down. No test
 * here is about that moment. On a phone with no keyboard, this gives up after [TIMEOUT_MS] and goes on.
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
