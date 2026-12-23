package com.example.multi

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.ui.aibar.LocalAiBarSpace
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A page's end: above the AI bar, or above the keyboard while that covers the bar. */
@RunWith(AndroidJUnit4::class)
class SegmentPageTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** The bar is back as soon as the keyboard begins to close. With room for both, the end of Search's results went blank at each drag. */
    @Test
    fun aKeyboardThatStillCoversTheAiBar_takesNoMoreRoomThanItsOwn() {
        lateinit var window: View
        composeRule.setContent {
            window = LocalView.current
            MultiTheme {
                CompositionLocalProvider(LocalAiBarSpace provides 72.dp) {
                    SegmentPage(title = "Page", onBack = {}) { Box(Modifier.fillMaxSize().testTag("page")) }
                }
            }
        }

        val roomTaken = listOf(300, 150, 40, 0).map { keyboard ->
            val pixels = with(composeRule.density) { keyboard.dp.roundToPx() }
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, pixels))
                .setVisible(WindowInsetsCompat.Type.ime(), pixels > 0)
                .build()
            composeRule.runOnIdle { ViewCompat.dispatchApplyWindowInsets(window, insets) }
            val end = composeRule.onNodeWithTag("page").fetchSemanticsNode().boundsInRoot.bottom
            with(composeRule.density) { (window.height - end).toDp().value.toInt() }
        }

        assertEquals(listOf(300, 150, 72, 72), roomTaken)
    }
}
