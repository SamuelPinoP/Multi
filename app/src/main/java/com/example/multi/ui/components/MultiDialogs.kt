package com.example.multi.ui.components

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.example.multi.R
import com.example.multi.ui.theme.MultiMotion
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.ui.theme.ShadedWindow
import com.example.multi.ui.theme.rememberOpenWindow
import com.example.multi.util.findActivity

// The app's dialogs, as AI Multi draws them (`ui/dialog.tsx` and `confirm-dialog.tsx`, #915). They blur and shade what is
// behind them as the web's do (#972). `DialogsTest` keeps Android's and Material's own out of the rest of the app.

/**
 * A card in the middle of the screen, over all that's open: as wide as the screen but for 16 dp at each side, [maxWidth] at
 * most. Back and a tap beside it close it. Over the keyboard it's in the middle of what's left.
 *
 * Its window is as large as the screen, so there's room for the card's shadow, and nothing for Android to do when the card
 * gets smaller: it used to cut off the window of one that did, buttons and all. Left to Compose, such a window starts under the
 * status bar and ends as far below the screen.
 *
 * @param margin how far the card stays from the sides of a narrow screen.
 */
@Composable
internal fun MultiDialog(
    onDismissRequest: () -> Unit,
    maxWidth: Dp = 448.dp,
    margin: Dp = 16.dp,
    content: @Composable () -> Unit,
) {
    val window = rememberOpenWindow(isOpen = true)
    val dismiss by rememberUpdatedState(onDismissRequest)
    val page = LocalContext.current.findActivity()?.window
    Dialog(onDismissRequest, DialogProperties(decorFitsSystemWindows = false)) {
        val dialog = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialog, page) {
            dialog?.coverScreen(page)
            dialog?.setDimAmount(0f) // What is behind shades itself.
            onDispose {}
        }
        ShadedWindow(window)
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().popIn(MultiMotion.DurationDialog)) {
            Spacer(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { dismiss() } })
            Box(
                propagateMinConstraints = true,
                modifier = Modifier
                    .safeDrawingPadding()
                    .padding(horizontal = margin, vertical = 16.dp)
                    .widthIn(max = maxWidth)
                    .fillMaxWidth()
                    .raisedCard(16.dp)
                    .semantics { paneTitle = "Dialog" },
            ) {
                CompositionLocalProvider(LocalContentColor provides MultiTheme.colors.ink, content = content)
            }
        }
    }
}

/**
 * A dialog with a [title], a [text] on what it does, a × beside them, what is done in it, and its [buttons] (see
 * [DialogButtons]).
 */
@Composable
internal fun TitledDialog(
    title: String,
    text: String,
    onDismissRequest: () -> Unit,
    buttons: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = MultiDialog(onDismissRequest) {
    Box(Modifier.verticalScroll(rememberScrollState())) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(DialogPadding)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(end = 32.dp)) {
                DialogTitle(title)
                DialogText(text)
            }
            content()
            DialogButtons(buttons)
        }
        DialogClose(onDismissRequest, Modifier.align(Alignment.TopEnd).padding(13.dp))
    }
}

/**
 * What Material's calendar goes in until #913 has the web's. It needs 360 dp, which is all that a small phone has, and is
 * tall: what doesn't fit scrolls, over [buttons] that share a line.
 */
@Composable
internal fun CalendarDialog(
    onDismissRequest: () -> Unit,
    buttons: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) = MultiDialog(onDismissRequest, maxWidth = 362.dp, margin = 0.dp) {
    Column(Modifier.padding(1.dp)) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            content = content,
        )
        DialogButtonRow(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp), buttons)
    }
}

/** What the mark beside a question says. */
internal enum class QuestionTone {
    /** Something is lost. */
    DANGER,

    /** Nothing is. */
    ACCENT,
}

/**
 * Asks something: an [icon] on a circle in the color of its [tone], the [title] and a [text] beside it, and the answers as
 * [buttons] under them.
 *
 * @param note more to know, smaller, under the [text].
 */
@Composable
internal fun QuestionDialog(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    onDismissRequest: () -> Unit,
    tone: QuestionTone = QuestionTone.DANGER,
    note: String? = null,
    buttons: @Composable ColumnScope.() -> Unit,
) = MultiDialog(onDismissRequest) {
    Column(
        verticalArrangement = Arrangement.spacedBy(24.dp),
        modifier = Modifier
            .verticalScroll(rememberScrollState())
            .padding(DialogPadding),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            QuestionMark(icon, tone)
            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 2.dp),
            ) {
                DialogTitle(title)
                DialogText(text)
                if (note != null) {
                    Text(note, style = MultiTheme.typography.small, color = MultiTheme.colors.muted)
                }
            }
        }
        DialogButtons(buttons)
    }
}

/** A dialog's buttons, one under the other: what the person most likely came for first, and the way out last. */
@Composable
internal fun DialogButtons(content: @Composable ColumnScope.() -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(), content = content)

/**
 * Buttons on one line, under what can be tall, such as a list: all as tall as one with a border, as they are side by side on
 * the web. They end at its right, and take more lines where text is large.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DialogButtonRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    CompositionLocalProvider(LocalButtonHeight provides 38.dp) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = modifier.fillMaxWidth(),
            content = { content() },
        )
    }

/** The [icon] of a question, on a 44 dp circle with a paler ring around it. */
@Composable
private fun QuestionMark(@DrawableRes icon: Int, tone: QuestionTone) {
    val colors = MultiTheme.colors
    val (ground, ink) = when (tone) {
        QuestionTone.DANGER -> colors.dangerSoft to colors.danger
        QuestionTone.ACCENT -> colors.accentSoft to colors.accent
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .drawBehind { drawCircle(ground.copy(alpha = 0.5f), radius = size.minDimension / 2 + 4.dp.toPx()) }
            .background(ground, CircleShape),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = ink, modifier = Modifier.size(20.dp))
    }
}

/** What a dialog is about: 20 / 28 and 600. */
@Composable
internal fun DialogTitle(text: String, modifier: Modifier = Modifier) = Text(
    text = text,
    style = MultiTheme.typography.body.copy(
        fontSize = 20.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight(600),
        letterSpacing = (-0.025).em,
    ),
    modifier = modifier.semantics { heading() },
)

/** What a dialog says under its title: 14 / 20 in `muted`. */
@Composable
internal fun DialogText(text: String, modifier: Modifier = Modifier, textAlign: TextAlign? = null) = Text(
    text = text,
    style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
    color = MultiTheme.colors.muted,
    textAlign = textAlign,
    modifier = modifier,
)

/** × in a dialog's corner. */
@Composable
private fun DialogClose(onClick: () -> Unit, modifier: Modifier) = Box(
    contentAlignment = Alignment.Center,
    modifier = modifier
        .size(32.dp)
        .clip(RoundedCornerShape(8.dp))
        .clickable(role = Role.Button, onClick = onClick),
) {
    Icon(painterResource(R.drawable.ic_x), contentDescription = "Close", tint = MultiTheme.colors.muted, modifier = Modifier.size(16.dp))
}

/** How far what's in a dialog is from its edges: the web's 24 dp, after its border. */
internal val DialogPadding = 25.dp

@Preview(name = "Light")
@Preview(name = "Dark", uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow, with large text", widthDp = 320, fontScale = 2f)
@Composable
private fun QuestionDialogPreview() {
    MultiTheme {
        DeleteForeverDialog("Delete the sound?", "The words stay in the note. This can’t be undone.", "Delete the sound", onConfirm = {}, onDismiss = {})
    }
}
