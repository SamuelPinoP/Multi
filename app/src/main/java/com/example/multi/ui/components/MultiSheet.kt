package com.example.multi.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.theme.ShadedWindow
import com.example.multi.ui.theme.rememberOpenWindow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * DESIGN.md's sheet, which everything that opens over a page is in: `raised`,
 * with rounded top corners and a handle. What is behind it blurs and shades
 * itself ([rememberOpenWindow]).
 *
 * Only a finger pulls it down, by the handle or by [content] that is at its
 * top. Material's own sheet goes along with anything that scrolls past the top
 * of what's in it, and leaves without calling [onDismissRequest] (#868): that
 * was also Compose looking for the cursor after a long text got short, TalkBack
 * going back a page, a mouse wheel and a long screenshot.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MultiSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MultiTheme.colors
    val scrolls = remember { SheetScrolls() }
    val window = rememberOpenWindow(isOpen = sheetState.targetValue != SheetValue.Hidden)
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = Modifier.nestedScroll(scrolls.aroundTheSheet),
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = colors.raised,
        contentColor = colors.ink,
        tonalElevation = 0.dp,
        // A tap on it closes the sheet. Material's shade would leave out Android's bars, so what is behind shades itself.
        scrimColor = Color.Transparent,
        dragHandle = { SheetDragHandle() },
        windowInsets = BottomSheetDefaults.windowInsets.only(WindowInsetsSides.Top),
    ) {
        ShadedWindow(window)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(scrolls) { scrolls.watchFingers(this) }
                .nestedScroll(scrolls.inTheSheet)
                // The sheet goes on behind the gesture bar, and what's in it ends above.
                .windowInsetsPadding(BottomSheetDefaults.windowInsets.only(WindowInsetsSides.Bottom)),
            content = content,
        )
    }
}

/** The handle at the top of a sheet, which a swipe down closes it by. */
@Composable
private fun SheetDragHandle() {
    Box(
        Modifier
            .padding(top = 8.dp, bottom = 2.dp)
            .size(width = 40.dp, height = 4.dp)
            .background(MultiTheme.colors.line, RoundedCornerShape(2.dp))
    )
}

/** Keeps from a sheet what is left over when something other than a finger scrolls past the end of its content. */
private class SheetScrolls {
    private var isTouched = false
    private var kept = Offset.Zero

    /** Between the content and Material's sheet, which moves by whatever is left over. */
    val inTheSheet = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            kept = if (isTouched) Offset.Zero else available
            return kept
        }
    }

    /** Around the sheet: gives back what was kept, so whatever scrolls hears that it's at the end, as on a page, and stops. */
    val aroundTheSheet = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = -kept
    }

    /** Knows of a finger on the content from its first touch, before it scrolls anything. */
    suspend fun watchFingers(input: PointerInputScope) = coroutineScope {
        input.awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.pressed }) {
                    isTouched = true
                } else if (isTouched) {
                    // Behind the moves of a quick swipe, which are scrolled only once the finger is gone.
                    launch { isTouched = false }
                }
            }
        }
    }
}
