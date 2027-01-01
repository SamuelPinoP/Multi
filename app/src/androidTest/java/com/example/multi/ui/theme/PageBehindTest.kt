package com.example.multi.ui.theme

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.assertOneMoreOverlay
import com.example.multi.sameIn
import com.example.multi.screenshot
import com.example.multi.stillScreenshot
import com.example.multi.ui.components.DeleteForeverDialog
import com.example.multi.ui.components.MultiSheet
import com.example.multi.ui.tasks.DueDateDialog
import com.example.multi.ui.tasks.ProjectPickerDialog
import com.example.multi.withReduceBlurEffects
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * What is behind a sheet or a dialog looks as on AI Multi's web: blurred, under its shade (#972). `NavigationTest` has the
 * menu's.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
class PageBehindTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var isSheetOpen by mutableStateOf(false)
    private var dialog by mutableStateOf<(@Composable () -> Unit)?>(null)
    private var isAsking by mutableStateOf(false)

    private val question = @Composable { DeleteForeverDialog("Delete forever?", "It can't come back.", "Delete", onConfirm = {}, onDismiss = {}) }
    private val picker = @Composable {
        ProjectPickerDialog(projects = emptyList(), selected = null, onPick = {}, onCreate = { error("") }, onDismiss = {})
    }
    private val wordsOfTheSheet = hasText("Water the tomatoes.", substring = true)

    /** Letters of the page, whose edges a blur makes soft: below the status bar and above whatever opens. */
    private val onThePage
        get() = with(composeRule.density) { Rect(40.dp.roundToPx(), 80.dp.roundToPx(), 240.dp.roundToPx(), 150.dp.roundToPx()) }

    /** Letters of the sheet, below a dialog in the middle of the screen. */
    private val onTheSheet: Rect
        get() {
            val words = composeRule.onNode(wordsOfTheSheet).fetchSemanticsNode().boundsInWindow
            return Rect(words.left.roundToInt(), words.center.y.roundToInt(), words.center.x.roundToInt(), words.bottom.roundToInt())
        }

    /** The sheet at the edge of the screen. It's all one color there, which a blur leaves as it is. */
    private val atTheEdgeOfTheSheet get() = onTheSheet.run { Rect(0, top, 20, bottom) }

    /**
     * The top corners of the one dialog that's open, each with as much around it as its blur reaches.
     */
    private val topCorners: List<Rect>
        get() {
            val dialog = composeRule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Dialog")).fetchSemanticsNode()
            val (inside, around) = with(composeRule.density) { 12.dp.roundToPx() to 6.dp.roundToPx() }
            val (left, top) = dialog.positionOnScreen.run { x.roundToInt() to y.roundToInt() }
            val right = left + dialog.size.width
            return listOf(
                Rect(left - around, top - around, left + inside, top + inside),
                Rect(right - inside, top - around, right + around, top + inside),
            )
        }

    /**
     * Shows a page full of letters, or with some at its top, and gives back how that looks. A sheet can open over it, and a
     * dialog that is called beside the sheet, not in it, as some of the app's are. A question can open over that one.
     */
    private fun showPage(isDark: Boolean = false, isFull: Boolean = true): Bitmap {
        composeRule.setContent {
            MultiTheme(darkTheme = isDark) {
                Text(
                    text = "Buy stamps and paper. ".repeat(if (isFull) 80 else 20),
                    color = MultiTheme.colors.ink,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MultiTheme.colors.canvas)
                        .padding(horizontal = 24.dp),
                )
                if (isSheetOpen) {
                    MultiSheet(onDismissRequest = { isSheetOpen = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                        Text("Water the tomatoes. ".repeat(20), Modifier.padding(24.dp))
                    }
                }
                dialog?.invoke()
                if (isAsking) question()
            }
        }
        return composeRule.stillScreenshot(onThePage)
    }

    private fun waitUntilBackAsItWas(before: Bitmap, part: Rect, isBlurred: Boolean = false) =
        composeRule.waitUntil("$part is back as it was", TIMEOUT_MS) { screenshot().sameIn(part, before, isBlurred) }

    @Test
    fun behindASheet_thePageIsBlurredAndShaded_andComesBackWithoutIt() = opensASheet(isDark = false)

    @Test
    fun behindASheet_inDark_thePageIsBlurredAndShaded_andComesBackWithoutIt() = opensASheet(isDark = true)

    private fun opensASheet(isDark: Boolean) {
        val page = showPage(isDark)
        composeRule.runOnIdle { isSheetOpen = true }
        composeRule.assertOneMoreOverlay(page, onThePage, isDark)

        composeRule.runOnIdle { isSheetOpen = false }
        waitUntilBackAsItWas(page, onThePage)
    }

    @Test
    fun behindADialog_thePageIsBlurredAndShaded_andComesBackWithoutIt() = opensDialogs(isDark = false)

    @Test
    fun behindADialog_inDark_thePageIsBlurredAndShaded_andComesBackWithoutIt() = opensDialogs(isDark = true)

    /** Each kind that the app has: a question, Material's date picker, and the app's own pickers. */
    private fun opensDialogs(isDark: Boolean) {
        val today = LocalDate.of(2026, 12, 25)
        val dialogs = listOf<@Composable () -> Unit>(
            question,
            { DueDateDialog(due = null, today = today, onPick = {}, onDismiss = {}) },
            picker,
        )
        val page = showPage(isDark)
        for (one in dialogs) {
            composeRule.runOnIdle { dialog = one }
            composeRule.assertOneMoreOverlay(page, onThePage, isDark)

            composeRule.runOnIdle { dialog = null }
            waitUntilBackAsItWas(page, onThePage)
        }
    }

    @Test
    fun behindADialogOverASheet_theSheetIsBlurredAndShaded_andThePageOnceMore() {
        val page = showPage()
        composeRule.runOnIdle { isSheetOpen = true }
        composeRule.assertOneMoreOverlay(page, onThePage)
        val sheet = composeRule.stillScreenshot(onTheSheet)

        composeRule.runOnIdle { dialog = question }
        composeRule.assertOneMoreOverlay(sheet, onTheSheet)
        composeRule.assertOneMoreOverlay(sheet, atTheEdgeOfTheSheet, isBlurred = false)
        composeRule.assertOneMoreOverlay(sheet, onThePage)

        composeRule.runOnIdle { dialog = null }
        waitUntilBackAsItWas(sheet, onTheSheet)
        waitUntilBackAsItWas(sheet, onThePage, isBlurred = true) // The sheet is still over it.
    }

    @Test
    fun behindAnotherDialog_aDialogKeepsItsRoundCorners() = opensADialogOverAnother(isDark = false)

    @Test
    fun behindAnotherDialog_inDark_aDialogKeepsItsRoundCorners() = opensADialogOverAnother(isDark = true)

    /** As the question over "Edit labels" does: the first dialog's mirror image was around it, so its corners were square (#982). */
    private fun opensADialogOverAnother(isDark: Boolean) {
        val page = showPage(isDark, isFull = false) // The page blurs by itself, not with the dialog, which letters at its edge would show.
        composeRule.runOnIdle { dialog = picker }
        composeRule.assertOneMoreOverlay(page, onThePage, isDark)
        val first = composeRule.stillScreenshot(onThePage)
        val corners = topCorners

        composeRule.runOnIdle { isAsking = true }
        for (corner in corners) composeRule.assertOneMoreOverlay(first, corner, isDark)

        composeRule.runOnIdle { isAsking = false }
        for (corner in corners) waitUntilBackAsItWas(first, corner, isBlurred = true) // The page around it still is.
    }

    @Test
    fun withReduceBlurEffectsOn_whatIsBehindIsOnlyShaded() = withReduceBlurEffects {
        val page = showPage()
        composeRule.runOnIdle { isSheetOpen = true }
        composeRule.assertOneMoreOverlay(page, onThePage, isBlurred = false)
        val sheet = composeRule.stillScreenshot(onTheSheet)

        composeRule.runOnIdle { dialog = question }
        composeRule.assertOneMoreOverlay(sheet, onTheSheet, isBlurred = false)
        composeRule.assertOneMoreOverlay(sheet, onThePage, isBlurred = false)
    }

    /** Material's sheet leaves both bars out, so the page went on there as if nothing were over it. */
    @Test
    fun theShadeGoesOnBehindTheStatusBar_andTheSheetBehindTheGestureBar() {
        val page = showPage()
        val insets = checkNotNull(composeRule.runOnIdle { ViewCompat.getRootWindowInsets(composeRule.activity.window.decorView) })
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        composeRule.runOnIdle { isSheetOpen = true }

        // At the left edge of the screen, where the bars show nothing of their own.
        composeRule.assertOneMoreOverlay(page, Rect(8, 2, 20, bars.top - 2), isBlurred = false)
        val behindTheGestureBar = composeRule.stillScreenshot(onTheSheet).run { getPixel(8, height - bars.bottom / 2) }
        assertEquals(LightMultiColors.raised.toArgb(), behindTheGestureBar)
    }

    /** Android painted both bars black, for a window over them that doesn't say that it draws there itself (#915). */
    @Test
    fun theShadeOfADialog_goesOnBehindBothBars() {
        val page = showPage()
        val insets = checkNotNull(composeRule.runOnIdle { ViewCompat.getRootWindowInsets(composeRule.activity.window.decorView) })
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        composeRule.runOnIdle { dialog = question }

        // At the left edge of the screen, where the bars show nothing of their own.
        composeRule.assertOneMoreOverlay(page, Rect(8, 2, 20, bars.top - 2), isBlurred = false)
        composeRule.assertOneMoreOverlay(page, Rect(8, page.height - bars.bottom + 2, 20, page.height - 2), isBlurred = false)
    }

    @Test
    fun aTapBesideASheet_closesIt() {
        showPage()
        composeRule.runOnIdle { isSheetOpen = true }

        val words = composeRule.onNode(wordsOfTheSheet).fetchSemanticsNode().boundsInWindow
        val beside = Offset(onThePage.exactCenterX(), onThePage.exactCenterY())
        composeRule.onNode(wordsOfTheSheet).performTouchInput { click(beside - words.topLeft) }

        composeRule.waitUntil("the sheet is closed", TIMEOUT_MS) { !isSheetOpen }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
