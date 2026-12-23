package com.example.multi

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.ui.components.MultiSheet
import com.example.multi.ui.theme.MultiTheme
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A swipe so quick that its touches all come at once closes a sheet too: what
 * is in the sheet scrolls by them only after the finger is gone (#868).
 *
 * This is without a Compose rule, whose clock scrolls by each touch as it comes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
class SheetQuickSwipeTest {

    private lateinit var sheet: View
    private lateinit var state: SheetState

    @Volatile
    private var isClosed = false

    @Test
    fun aQuickSwipeOnItsContent_closesTheSheet() {
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MultiTheme {
                        state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                        MultiSheet(onDismissRequest = { isClosed = true }, sheetState = state) {
                            sheet = LocalView.current
                            Text("Buy stamps and paper. ".repeat(140), Modifier.verticalScroll(rememberScrollState()))
                        }
                    }
                }
            }
            waitUntil("The sheet didn't open.") { state.currentValue == SheetValue.Expanded }

            scenario.onActivity { sheet.rootView.swipeDownAtOnce() }

            waitUntil("The sheet stayed open.") { isClosed }
        }
    }

    /** From the middle of the screen, 400 px in 12 ms. */
    private fun View.swipeDownAtOnce() {
        val start = SystemClock.uptimeMillis()
        fun touch(action: Int, after: Int) {
            val event = MotionEvent.obtain(start, start + after, action, width / 2f, height / 2f + after * 400f / 12, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            dispatchTouchEvent(event)
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN, after = 0)
        for (time in 4..12 step 4) touch(MotionEvent.ACTION_MOVE, after = time)
        touch(MotionEvent.ACTION_UP, after = 12)
    }

    private fun waitUntil(message: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (!condition() && SystemClock.uptimeMillis() < end) SystemClock.sleep(20)
        assertTrue(message, condition())
    }
}
