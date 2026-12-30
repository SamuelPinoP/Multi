package com.example.multi.ui.account

import android.content.Context
import android.content.res.Configuration
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.sync.FirstUpload
import com.example.multi.data.sync.RefusedItem
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncStatus
import com.example.multi.data.sync.WaitingItem
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.theme.MultiTheme

/**
 * The AI Multi page: what syncs and how that is going, what is waiting to go
 * to AI Multi and why, how far what the person added to their account is, and
 * how much is only on this phone (#908), which [onOpenOnlyHere] opens. Signing
 * in and logging out are on the account sheet (#900), which [onSignIn] opens.
 */
@Composable
fun AccountScreen(
    state: AccountUiState,
    onSignIn: () -> Unit,
    onUpload: () -> Unit,
    onOpenOnlyHere: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val status = state.status ?: return
    val colors = MultiTheme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MultiCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (status) {
                    is AccountStatus.Connected -> {
                        val title = status.email?.let { "Signed in as $it" } ?: "Signed in to AI Multi"
                        Heading(Icons.Outlined.CloudDone, colors.accent, title, state.address)
                        Text(
                            if (status.canWrite) {
                                "This app may see and change your work on AI Multi."
                            } else {
                                "This app may only see your work on AI Multi. To let it make changes, log out, then sign in again."
                            },
                            style = MultiTheme.typography.body,
                        )
                        SyncLines(state.sync, status.canWrite)
                        if (state.isPhoneFull) {
                            Text(
                                "This phone is almost full, so new files on your tasks and notes don't come to it. Free up some space, " +
                                    "then open the app again.",
                                style = MultiTheme.typography.secondary,
                                color = colors.danger,
                            )
                        }
                    }
                    AccountStatus.Disconnected -> {
                        Heading(Icons.Outlined.CloudOff, colors.warning, SIGNED_OUT_BY_AI_MULTI, state.address)
                        Text("$WHY_SIGN_IN_ENDED $SIGN_IN_TO_KEEP_SYNCING", style = MultiTheme.typography.body)
                        WideButton("Sign in", onSignIn)
                    }
                    AccountStatus.SignedOut -> {
                        Heading(Icons.Outlined.Cloud, colors.accent, "You're not signed in", state.address)
                        Text(
                            "$ONLY_ON_THIS_PHONE. With email, you sign in on AI Multi's own page, in your browser, " +
                                "so this app never sees your password.",
                            style = MultiTheme.typography.body,
                        )
                        WideButton("Sign in", onSignIn)
                    }
                }
            }
        }
        if (status is AccountStatus.Connected) {
            val sync = state.sync
            (sync.firstUpload as? FirstUpload.Started)?.takeIf { status.canWrite }?.let { UploadCard(it, isSyncing = sync.running, onUpload = onUpload) }
            if (status.canWrite && sync.waiting.isNotEmpty()) WaitingCard(sync.waiting)
            if (sync.refused.isNotEmpty()) RefusedCard(sync.refused)
        }
        if (state.apart > 0) OnlyHereCard(state.apart, onOpenOnlyHere)
        WhatSyncs(status, state.sync)
    }
}

/** What syncs and when, what doesn't yet, and what never does. */
@Composable
private fun WhatSyncs(status: AccountStatus, sync: SyncStatus) {
    val notesAndTasks = if (sync.files) "Notes and tasks with their files" else "Notes, tasks"
    val whatSyncs = "$notesAndTasks, labels, projects and one-day events"
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            status !is AccountStatus.Connected -> Hint(
                "Once you sign in, your notes, tasks, labels, projects and one-day events are the same here and on AI Multi. " +
                    "What is on this phone goes to a new account by itself. For one that has work already, this app asks first."
            )
            sync.problem == SyncProblem.Unavailable -> Unit
            status.canWrite -> Hint(
                "$whatSyncs sync when you open the app, " +
                    (if (sync.push) "" else "and ") + "a few seconds after you change something" +
                    (if (sync.push) ", and when something changes on AI Multi. " else ". ") +
                    "What you change offline goes to AI Multi once you're online again."
            )
            else -> Hint(
                "$whatSyncs come from AI Multi when you open the app" +
                    (if (sync.push) ", and when something changes there. " else ". ") +
                    "What you change here stays on this phone."
            )
        }
        val staysToo = if (status is AccountStatus.Connected && !sync.files) "files on notes and tasks, " else ""
        Hint("Weekly goals, reminders, ${staysToo}recordings, and events that repeat or have no day stay on this phone.")
    }
}

@Composable
internal fun Hint(text: String) = Text(text, style = MultiTheme.typography.secondary, color = MultiTheme.colors.muted)

/** When the phone last synced, and what is going on or went wrong since. Nothing before the first sync. */
@Composable
private fun SyncLines(sync: SyncStatus, canWrite: Boolean) {
    val colors = MultiTheme.colors
    val problem = sync.problem
    val isWaiting = canWrite && (sync.waiting.isNotEmpty() || sync.firstUpload is FirstUpload.Started)
    val synced = sync.syncedAt?.let { syncedText(LocalContext.current, it) + "." }
    Column(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (synced != null) Hint(synced)
        when {
            // The card under this one says how far an upload is.
            sync.running -> if (sync.firstUpload !is FirstUpload.Started) Hint("Syncing…")
            problem == SyncProblem.Unavailable -> Hint(problem.text(isWaiting))
            problem != null -> Text(problem.text(isWaiting), style = MultiTheme.typography.secondary, color = colors.danger)
        }
    }
}

/** What the person changed here that goes to AI Multi with the next sync (#900). Why it hasn't yet is in the first card. */
@Composable
private fun WaitingCard(waiting: List<WaitingItem>) {
    ItemsCard("Waiting to go to AI Multi", "These changes are safe on this phone until then.") {
        waiting.take(WAITING_SHOWN).forEach { Item(it.title.ifBlank { if (it.isDeleted) "Deleted for good" else "Untitled" }, it.whatHappened()) }
        if (waiting.size > WAITING_SHOWN) Hint("And ${waiting.size - WAITING_SHOWN} more.")
    }
}

private const val WAITING_SHOWN = 50

/** What AI Multi can't have as it is here, each with the reason. */
@Composable
private fun RefusedCard(refused: List<RefusedItem>) {
    ItemsCard("Not accepted by AI Multi", "These aren't on AI Multi as they are here. Once you change one, the app sends it again.") {
        refused.forEach { Item(it.title.ifBlank { "Untitled" }, it.reason) }
    }
}

@Composable
private fun ItemsCard(title: String, explanation: String, items: @Composable () -> Unit) {
    MultiCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MultiTheme.typography.cardTitle, modifier = Modifier.semantics { heading() })
            Text(explanation, style = MultiTheme.typography.body)
            items()
        }
    }
}

@Composable
private fun Item(title: String, detail: String) {
    Column {
        Text(title, style = MultiTheme.typography.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Hint(detail)
    }
}

@Composable
private fun Heading(icon: ImageVector, tint: Color, title: String, address: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Column {
            Text(title, style = MultiTheme.typography.cardTitle, modifier = Modifier.semantics { heading() })
            Text(address, style = MultiTheme.typography.secondary, color = MultiTheme.colors.muted)
        }
    }
}

/** "Synced today at 14:05", or with the day when that was another one, as the phone writes times and days. */
internal fun syncedText(context: Context, time: Long): String {
    val hour = DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_TIME)
    if (DateUtils.isToday(time)) return "Synced today at $hour"
    return "Synced on ${DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE)} at $hour"
}

/** @param isWaiting whether something here still has to go. Then the app sees to it, also when it's closed (#998). */
private fun SyncProblem.text(isWaiting: Boolean): String {
    val next = if (isWaiting) {
        "Your changes are safe here, and the app tries again by itself."
    } else {
        "The app tries again when you change something or open it."
    }
    return when (this) {
        SyncProblem.Unavailable -> "This AI Multi doesn't sync with the app yet. Your work stays on this phone."
        SyncProblem.Unreachable -> "Couldn't reach AI Multi. $next"
        SyncProblem.Busy -> "AI Multi is busy. $next"
        SyncProblem.Unauthorized -> "AI Multi didn't accept this phone's sign-in. Log out, then sign in again."
        SyncProblem.OtherAccount, SyncProblem.Expired, SyncProblem.Failed -> "Something went wrong while syncing. $next"
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AccountScreenPreview() {
    MultiTheme {
        AccountScreen(
            state = AccountUiState(
                "ai-multi.example",
                AccountStatus.Connected(canWrite = true, email = "ana@example.com"),
                sync = SyncStatus(problem = SyncProblem.Unreachable, waiting = listOf(WaitingItem("task", "Water the plants", isNew = true))),
            ),
            onSignIn = {},
            onUpload = {},
            onOpenOnlyHere = {},
        )
    }
}
