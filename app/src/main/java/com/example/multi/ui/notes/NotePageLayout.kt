package com.example.multi.ui.notes

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest

/**
 * A note's page, which scrolls as a whole (#906): its [top], such as the title and the recording, and its [text], which
 * takes at least the room that is left under it, so that a tap there goes on writing.
 *
 * @param line keeps the line that the person types in on the page.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NotePageLayout(
    scroll: ScrollState,
    line: LineInView,
    top: @Composable ColumnScope.() -> Unit,
    text: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides StaysOnTallText) {
        Layout(
            contents = listOf({ Column(content = top) }, { Box(propagateMinConstraints = true) { text() } }),
            modifier = modifier
                .onSizeChanged { line.pageHeight = it.height }
                .verticalScroll(scroll),
        ) { (tops, texts), constraints ->
            val above = tops.single().measure(constraints.copy(minHeight = 0))
            val rest = texts.single().measure(constraints.copy(minHeight = (constraints.minHeight - above.height).coerceAtLeast(0)))
            layout(constraints.maxWidth, above.height + rest.height) {
                above.place(0, 0)
                rest.place(0, above.height)
            }
        }
    }
}

/**
 * Compose shows a text field that gets the focus from its first line. A note's text is often taller than the page: then
 * the page stays where it is, and only [LineInView] moves it.
 */
@OptIn(ExperimentalFoundationApi::class)
private object StaysOnTallText : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        if (size > containerSize) 0f else super.calculateScrollDistance(offset, size, containerSize)
}

/**
 * Keeps the line that the person types in on the page: as the text grows, as the cursor or an end of what is marked
 * moves, and as the keyboard comes up. Where the person scrolls to meanwhile, the page stays.
 */
@OptIn(ExperimentalFoundationApi::class)
@Stable
internal class LineInView {
    private val requester = BringIntoViewRequester()

    /** How the text is drawn now. */
    var layout by mutableStateOf<TextLayoutResult?>(null)
    var hasFocus by mutableStateOf(false)

    /** The page above the keyboard. */
    var pageHeight by mutableIntStateOf(0)
    private var offset by mutableIntStateOf(0)

    /** For the text field. */
    val modifier: Modifier = Modifier.bringIntoViewRequester(requester)

    /** The person marked [now], and had [before] marked: the end that moved is the one to show. */
    fun onSelection(before: TextRange, now: TextRange) {
        offset = if (now.start != before.start) now.start else now.end
    }

    /** Follows the line for as long as this isn't cancelled, with [margin] pixels over and under it. */
    suspend fun follow(margin: Float) = snapshotFlow { lineOf(layout) to pageHeight }.collectLatest { (line, _) ->
        if (line != null) requester.bringIntoView(Rect(line.left, line.top - margin, line.right, line.bottom + margin))
    }

    /** Null while the text doesn't have the focus, or while what was typed last isn't drawn yet. */
    private fun lineOf(layout: TextLayoutResult?): Rect? =
        layout?.takeIf { hasFocus && offset <= it.layoutInput.text.length }?.getCursorRect(offset)
}

/** A [LineInView] for the text that starts with [cursor], made again with a new [key]. */
@Composable
internal fun rememberLineInView(key: Any?, cursor: TextRange): LineInView {
    val line = remember(key) { LineInView().apply { onSelection(cursor, cursor) } }
    val margin = with(LocalDensity.current) { 8.dp.toPx() }
    LaunchedEffect(line, margin) { line.follow(margin) }
    return line
}
