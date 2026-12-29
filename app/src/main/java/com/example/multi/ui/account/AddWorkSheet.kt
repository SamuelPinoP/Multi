package com.example.multi.ui.account

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.R
import com.example.multi.data.sync.ItemCounts
import com.example.multi.ui.components.AccountPicture
import com.example.multi.ui.components.MultiSheet
import com.example.multi.ui.components.PicturePlace
import com.example.multi.ui.theme.MultiTheme

/**
 * Asks once whether what was on this phone before goes to the person's account
 * (#908), over the page they signed in on: it says what there is of each kind,
 * and nothing goes there before they answer.
 *
 * @param question null once there's nothing to ask, and then the sheet slides away as it is.
 * @param onLater the person closed it, which is no answer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddWorkSheet(question: WorkQuestion?, onAdd: () -> Unit, onLeaveOut: () -> Unit, onLater: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isOpen = question != null
    if (!isOpen && !sheetState.isVisible) return
    val asked = remember { arrayOfNulls<WorkQuestion>(1) }
    if (question != null) asked[0] = question
    val shown = asked[0] ?: return
    MultiSheet(onDismissRequest = onLater, sheetState = sheetState) {
        AddWorkSheetContent(shown, onAdd = { if (isOpen) onAdd() }, onLeaveOut = { if (isOpen) onLeaveOut() })
    }
    LaunchedEffect(isOpen) { if (isOpen) sheetState.show() else sheetState.hide() }
}

@Composable
internal fun AddWorkSheetContent(question: WorkQuestion, onAdd: () -> Unit, onLeaveOut: () -> Unit) {
    val colors = MultiTheme.colors
    val body = MultiTheme.typography.body
    val hint = MultiTheme.typography.secondary.copy(fontSize = 13.5.sp, lineHeight = 19.sp)
    val button = MultiTheme.typography.cardTitle.copy(fontSize = 15.5.sp, lineHeight = 21.sp)
    val wide = Modifier.fillMaxWidth().heightIn(min = 50.dp)
    Column(
        Modifier
            .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * MOST_OF_THE_SCREEN)
            .verticalScroll(rememberScrollState())
            // The design leaves 30 dp under it, of which the gesture bar has 24.
            .padding(bottom = 6.dp),
    ) {
        Welcome(question)
        Text(
            text = "This phone has work that isn’t in your account yet:",
            style = body,
            color = colors.ink,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
        )
        Kinds(question.items, Modifier.padding(start = 20.dp, top = 2.dp, end = 20.dp, bottom = 14.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 10.dp),
        ) {
            Button(onClick = onAdd, shape = MaterialTheme.shapes.small, modifier = wide) {
                Text("Add it to my account", style = button, textAlign = TextAlign.Center)
            }
            OutlinedButton(
                onClick = onLeaveOut,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, colors.line),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.ink),
                modifier = wide,
            ) { Text("Leave it out", style = button, textAlign = TextAlign.Center) }
        }
        Text(
            text = "Left out, it stays safe on this phone, apart from your account. You can add it later in Settings.",
            style = hint,
            color = colors.muted,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp),
        )
        question.items.trashInWords()?.let {
            Text(it, style = hint, color = colors.muted, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 6.dp))
        }
    }
}

/** How much of the screen the sheet takes at most, before it scrolls. */
private const val MOST_OF_THE_SCREEN = 0.85f

/** Whose account the work would go to: "Welcome, Ana", as the account sheet has the name and the address. */
@Composable
private fun Welcome(question: WorkQuestion) {
    val colors = MultiTheme.colors
    val firstName = question.name?.trim()?.substringBefore(' ')
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.padding(start = 20.dp, top = 8.dp, end = 8.dp, bottom = 14.dp),
    ) {
        AccountPicture(question.name ?: question.email, question.accountId, place = PicturePlace.ACCOUNT_SHEET)
        Column(Modifier.weight(1f)) {
            Text(
                text = if (firstName.isNullOrEmpty()) "Welcome" else "Welcome, $firstName",
                style = MultiTheme.typography.cardTitle.copy(
                    fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight(650), letterSpacing = (-0.01).em,
                ),
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            if (question.email != null) {
                Text(question.email, style = MultiTheme.typography.secondary.copy(fontSize = 13.5.sp, lineHeight = 19.sp), color = colors.muted)
            }
        }
    }
}

/** The kinds there are any of, each with its icon and how many, in a card. TalkBack reads "Tasks, 2". */
@Composable
private fun Kinds(items: ItemCounts, modifier: Modifier = Modifier) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.surface, shape)
            .border(1.dp, colors.line, shape)
            .padding(1.dp),
    ) {
        items.kinds().forEachIndexed { index, (kind, count) ->
            if (index > 0) HorizontalDivider(color = colors.line)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .padding(horizontal = 14.dp, vertical = 11.dp)
                    .semantics(mergeDescendants = true) {},
            ) {
                Icon(painterResource(kind.icon), contentDescription = null, tint = colors.muted, modifier = Modifier.size(19.dp))
                Text(kind.many, style = MultiTheme.typography.body, color = colors.ink, modifier = Modifier.weight(1f))
                Text("$count", style = MultiTheme.typography.numbers.copy(fontSize = 14.sp), color = colors.ink)
            }
        }
    }
}

/** The kinds of item that can be only on this phone, in the order the app lists them, with the menu's icons. */
internal enum class WorkKind(val key: String, val one: String, val many: String, @DrawableRes val icon: Int) {
    TASK("task", "Task", "Tasks", R.drawable.ic_square_check_big),
    NOTE("note", "Note", "Notes", R.drawable.ic_notebook_pen),
    EVENT("event", "Event", "Events", R.drawable.ic_calendar_days),
    PROJECT("project", "Project", "Projects", R.drawable.ic_folder_kanban),
    LABEL("label", "Label", "Labels", R.drawable.ic_tag),
    ;

    companion object {
        fun of(key: String): WorkKind = entries.first { it.key == key }
    }
}

/** The kinds that there are any of, with how many. */
private fun ItemCounts.kinds(): List<Pair<WorkKind, Int>> = WorkKind.entries.map {
    it to when (it) {
        WorkKind.TASK -> tasks
        WorkKind.NOTE -> notes
        WorkKind.EVENT -> events
        WorkKind.PROJECT -> projects
        WorkKind.LABEL -> labels
    }
}.filter { (_, count) -> count > 0 }

@Preview(name = "Light", showBackground = true, widthDp = 412)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF202B2A, widthDp = 412, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow, with large text", showBackground = true, widthDp = 320, fontScale = 2f)
@Composable
private fun AddWorkSheetPreview() {
    MultiTheme {
        Column(Modifier.background(MultiTheme.colors.raised)) {
            AddWorkSheetContent(
                WorkQuestion("Ana Ruiz", "ana@example.com", "ana", ItemCounts(tasks = 2, notes = 4, events = 1)), onAdd = {}, onLeaveOut = {},
            )
        }
    }
}
