package com.example.multi

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.IntOffset
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** How the tests press a button while the keyboard comes up (Keyboard.kt). */
@RunWith(AndroidJUnit4::class)
class KeyboardTest {

    @get:Rule
    val composeRule = createComposeRule()

    /** The main thread moves a sheet's buttons for the keyboard, also right after a test has found one. */
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun tap_pressesAButton_thatMovesOnceTheTestHasFoundIt() {
        var down by mutableIntStateOf(0)
        var presses = 0
        composeRule.setContent { Button(onClick = { presses++ }, Modifier.offset { IntOffset(0, down) }) { Text("Save") } }
        val saveThatMovesNow = SemanticsMatcher("Save, which moves now") { node ->
            hasText("Save").matches(node).also { isSave ->
                if (isSave && down == 0) {
                    Handler(Looper.getMainLooper()).post {
                        Thread.sleep(200) // The test goes on meanwhile, with Save where it was.
                        down = 500
                        Snapshot.sendApplyNotifications()
                        (node.root as ViewRootForTest).measureAndLayoutForTest()
                    }
                }
            }
        }

        composeRule.onNode(saveThatMovesNow).tap()

        composeRule.runOnIdle { assertEquals(1, presses) }
    }
}
