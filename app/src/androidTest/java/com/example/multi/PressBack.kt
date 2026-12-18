package com.example.multi

import android.view.KeyEvent
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry

/** Back, while the sheet or the dialog that [node] is in is open: it goes there, as the phone's own Back does, not to the page under it. */
internal fun ComposeTestRule.pressBackIn(node: SemanticsMatcher) {
    waitForIdle()
    val window = (onNode(node).fetchSemanticsNode().root as ViewRootForTest).view.rootView
    InstrumentationRegistry.getInstrumentation().runOnMainSync {
        window.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        window.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
    }
}
