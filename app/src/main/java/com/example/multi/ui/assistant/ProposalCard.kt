package com.example.multi.ui.assistant

import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.multi.data.assistant.AssistantProblem
import com.example.multi.data.assistant.Decision
import com.example.multi.data.assistant.Proposal
import com.example.multi.data.assistant.ProposalState
import com.example.multi.data.assistant.ProposalStep
import com.example.multi.data.assistant.StepChoice
import com.example.multi.data.assistant.choices
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.theme.MultiTheme
import java.time.LocalDate

/**
 * The changes that an answer proposes (#766). While they wait, each one has a
 * box to leave it out, and Apply makes the ones that are picked, on AI Multi.
 * Afterwards it says what became of them.
 *
 * @param decision what the person decided about this proposal, while AI Multi does it or if it couldn't. Else null.
 * @param canWrite whether AI Multi lets the app change anything.
 */
@Composable
internal fun ProposalCard(
    proposal: Proposal,
    leftOut: Set<Int>,
    decision: Decision?,
    canWrite: Boolean,
    today: LocalDate,
    onToggle: (step: Int) -> Unit,
    onApply: () -> Unit,
    onCancel: () -> Unit,
) {
    MultiCard(contentPadding = PaddingValues(0.dp)) {
        if (proposal.state == ProposalState.PENDING) {
            PendingChanges(proposal.steps, leftOut, decision, canWrite, today, onToggle, onApply, onCancel)
        } else {
            SettledChanges(proposal)
        }
    }
}

@Composable
private fun PendingChanges(
    steps: List<ProposalStep>,
    leftOut: Set<Int>,
    decision: Decision?,
    canWrite: Boolean,
    today: LocalDate,
    onToggle: (step: Int) -> Unit,
    onApply: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = MultiTheme.colors
    val choices = steps.choices(leftOut)
    val picked = choices.count { it.isPicked }
    val running = decision?.takeIf { it.isRunning }
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val rows = remember(steps, today, is24Hour) { steps.toRows(today, is24Hour) }
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(
            text = if (steps.size == 1) "To confirm" else "Choose what to apply",
            style = MultiTheme.typography.cardTitle,
            color = colors.ink,
            modifier = Modifier
                .padding(start = 14.dp, end = 14.dp, top = 10.dp)
                .semantics { heading() },
        )
        if (steps.size > 1) {
            Text(
                text = "$picked of ${steps.size} selected",
                style = MultiTheme.typography.secondary,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 14.dp),
            )
        }
        rows.forEach { row ->
            val choice = choices[row.step]
            Change(
                row = row,
                step = steps[row.step],
                choice = choice,
                needs = choice.needs?.let { needsText(steps[it]) },
                hasBox = steps.size > 1,
                enabled = running == null,
                onToggle = { onToggle(row.step) },
            )
        }
        val problem = if (canWrite) decision?.problem?.decisionWords() else CANT_WRITE
        if (problem != null) {
            Text(
                text = problem,
                style = MultiTheme.typography.secondary,
                color = if (canWrite) colors.danger else colors.warning,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 6.dp),
        ) {
            OutlinedButton(
                onClick = onCancel,
                enabled = running == null && canWrite,
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, colors.line),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surface, contentColor = colors.ink),
            ) { Text(if (running?.isApplying == false) "Cancelling…" else "Cancel") }
            Button(
                onClick = onApply,
                enabled = picked > 0 && running == null && canWrite,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    text = when {
                        running?.isApplying == true -> "Applying…"
                        steps.size == 1 -> "Apply"
                        picked == steps.size -> "Apply all $picked"
                        else -> "Apply $picked of ${steps.size}"
                    },
                    textAlign = TextAlign.Center, // Large letters put it on two lines.
                )
            }
        }
    }
}

private const val CANT_WRITE = "This app may only see your work on AI Multi. To apply changes, sign out in Settings, then sign in again."

/** Why a decision about a proposal didn't work. */
internal fun AssistantProblem.decisionWords(): String =
    if (this == AssistantProblem.Gone) "These changes aren’t on AI Multi any more." else words()

/** One change: its box, an icon for what it does, and what it makes or changes, all in one target. */
@Composable
private fun Change(
    row: StepRow,
    step: ProposalStep,
    choice: StepChoice,
    needs: String?,
    hasBox: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val colors = MultiTheme.colors
    val indent = 20.dp * row.depth
    var isWhole by remember { mutableStateOf(false) }
    var isCut by remember { mutableStateOf(false) }
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(
                if (hasBox) {
                    Modifier.toggleable(
                        value = choice.isPicked,
                        enabled = enabled && needs == null && step !is ProposalStep.Unknown,
                        role = Role.Checkbox,
                        onValueChange = { onToggle() },
                    )
                } else {
                    Modifier.semantics(mergeDescendants = true) {}
                },
            )
            .padding(start = 14.dp + indent, end = 14.dp, top = 8.dp, bottom = 8.dp),
    ) {
        if (hasBox) CheckMark(choice.isPicked, Modifier.padding(top = 5.dp))
        StepIcon(step.icon(), row.tone)
        Column(Modifier.weight(1f)) {
            Text(row.verb, style = MultiTheme.typography.small, color = colors.muted)
            // What stays out is quieter, and still easy to read.
            Text(row.title, style = MultiTheme.typography.body, color = if (choice.isPicked) colors.ink else colors.muted)
            if (row.details.isNotEmpty()) Text(row.details, style = MultiTheme.typography.secondary, color = colors.muted)
            row.edits.forEach { edit ->
                Text(
                    text = "${edit.name}: ${edit.from} → ${edit.to}",
                    style = MultiTheme.typography.secondary,
                    color = if (choice.isPicked) colors.ink else colors.muted,
                    modifier = Modifier.semantics { contentDescription = "${edit.name}, from ${edit.from} to ${edit.to}" },
                )
            }
            if (!row.text.isNullOrBlank()) {
                Text(
                    text = row.text,
                    style = MultiTheme.typography.secondary,
                    color = colors.muted,
                    maxLines = if (isWhole) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (it.hasVisualOverflow) isCut = true },
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (needs != null) Text(needs, style = MultiTheme.typography.secondary, color = colors.warning)
        }
    }
    // Outside the row, whose own tap picks it.
    if (isCut) {
        TextButton(
            onClick = { isWhole = !isWhole },
            modifier = Modifier
                // Its words start where the text does.
                .padding(start = (if (hasBox) 68.dp else 40.dp) + indent)
                .semantics { contentDescription = (if (isWhole) "Show less of " else "Show all of ") + row.title },
        ) { Text(if (isWhole) "Show less" else "Show all") }
    }
}

@Composable
private fun CheckMark(checked: Boolean, modifier: Modifier) {
    val colors = MultiTheme.colors
    val shape = RoundedCornerShape(4.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(18.dp)
            .clip(shape)
            .then(if (checked) Modifier.background(colors.accent) else Modifier.border(1.5.dp, colors.muted, shape)),
    ) {
        if (checked) Icon(Icons.Default.Check, contentDescription = null, tint = colors.accentInk, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun StepIcon(icon: ImageVector, tone: StepTone) {
    val colors = MultiTheme.colors
    val (tint, background) = when (tone) {
        StepTone.NEW -> colors.muted to colors.sunken
        StepTone.DONE -> colors.success to colors.successSoft
        StepTone.CHANGE -> colors.warning to colors.warningSoft
        StepTone.TRASH -> colors.danger to colors.dangerSoft
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(28.dp)
            .background(background, RoundedCornerShape(8.dp)),
    ) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp)) }
}

private fun ProposalStep.icon(): ImageVector = when (this) {
    is ProposalStep.NewProject -> Icons.Outlined.Folder
    is ProposalStep.NewTask -> Icons.Outlined.CheckCircle
    is ProposalStep.NewEvent -> Icons.Outlined.CalendarToday
    is ProposalStep.NewNote -> Icons.Outlined.Description
    is ProposalStep.EditTask -> Icons.Outlined.Edit
    is ProposalStep.FinishTask -> Icons.Default.Check
    is ProposalStep.TrashTask -> Icons.Outlined.Delete
    is ProposalStep.Unknown -> Icons.Outlined.Info
}

/** What became of the changes, and which ones were applied and left out. */
@Composable
private fun SettledChanges(proposal: Proposal) {
    val colors = MultiTheme.colors
    val isApplied = proposal.state == ProposalState.APPLIED
    val (applied, left) = proposal.steps.withIndex().partition { it.index in proposal.applied }
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                if (isApplied) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
                contentDescription = null,
                tint = if (isApplied) colors.success else colors.muted,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp),
            )
            Text(proposal.result(), style = MultiTheme.typography.body, color = colors.ink)
        }
        if (isApplied) {
            HorizontalDivider(color = colors.line)
            applied.forEach { (_, step) ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(step.icon(), contentDescription = null, tint = colors.muted, modifier = Modifier.size(18.dp))
                    Text(
                        text = if (step is ProposalStep.TrashTask) "${step.title()} · in the Trash" else step.title(),
                        style = MultiTheme.typography.secondary,
                        color = colors.ink,
                    )
                }
            }
            if (left.isNotEmpty()) {
                Text(
                    text = "Left out: " + left.joinToString(", ") { it.value.title() },
                    style = MultiTheme.typography.secondary,
                    color = colors.muted,
                )
            }
        }
    }
}

/** What became of a proposal, in a sentence. Nothing while it waits. */
internal fun Proposal.result(): String = when (state) {
    ProposalState.PENDING -> ""
    ProposalState.APPLIED -> when {
        applied.size < steps.size -> "Applied ${applied.size} of ${steps.size} changes"
        steps.size == 1 -> "Applied 1 change"
        else -> "Applied ${steps.size} changes"
    }
    ProposalState.CANCELLED -> "Cancelled. Nothing was changed."
    ProposalState.FAILED -> error ?: "These changes couldn’t be applied, so nothing was changed."
    ProposalState.EXPIRED -> "These changes expired after an hour, so nothing was changed. Ask again for new ones."
}
