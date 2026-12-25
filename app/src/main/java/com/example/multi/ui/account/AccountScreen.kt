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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.theme.MultiTheme

/**
 * The AI Multi page: whether this phone is signed in, the buttons that change
 * it, how sync is going, and uploading what was on the phone before.
 */
@Composable
fun AccountScreen(
    state: AccountUiState,
    signIn: SignInActions,
    onSignOut: () -> Unit,
    onUpload: () -> Unit,
    modifier: Modifier = Modifier,
    onSignOutAnyway: () -> Unit = {},
    onStayConnected: () -> Unit = {},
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
                                "This app may only see your work on AI Multi. To let it make changes, sign out, then sign in again."
                            },
                            style = MultiTheme.typography.body,
                        )
                        SyncLines(state.sync)
                        if (state.isPhoneFull) {
                            Text(
                                "This phone is almost full, so new files on your tasks and notes don't come to it. Free up some space, " +
                                    "then open the app again.",
                                style = MultiTheme.typography.secondary,
                                color = colors.danger,
                            )
                        }
                        OutlinedButton(
                            onClick = onSignOut,
                            enabled = !state.isBusy,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.wide(),
                        ) { Text(if (state.busyWith == AccountWork.SigningOut) "Signing out…" else "Sign out") }
                    }
                    AccountStatus.Disconnected -> {
                        Heading(Icons.Outlined.CloudOff, colors.warning, "AI Multi signed this phone out", state.address)
                        Text("$WHY_SIGN_IN_ENDED Sign in again to use your AI Multi account here.", style = MultiTheme.typography.body)
                        SignInButtons(state, signIn)
                    }
                    AccountStatus.SignedOut -> {
                        Heading(Icons.Outlined.Cloud, colors.accent, "Sign in to AI Multi", state.address)
                        Text(
                            "With email, you sign in on AI Multi's own page, in your browser, so this app never sees your password.",
                            style = MultiTheme.typography.body,
                        )
                        SignInButtons(state, signIn)
                    }
                }
                if (status !is AccountStatus.Connected) SignInNews(state)
            }
        }
        if (status is AccountStatus.Connected) {
            val sync = state.sync
            // Until a sync has finished, AI Multi may turn out to have some of it already.
            if (status.canWrite && sync.syncedAt != null && sync.firstUpload != null) {
                UploadCard(sync.firstUpload, isSyncing = sync.running, hasRefused = sync.refused.isNotEmpty(), onUpload = onUpload)
            }
            if (sync.refused.isNotEmpty()) RefusedCard(sync.refused)
        }
        WhatSyncs(status, state.sync)
    }
    if (state.onlyHere.isNotEmpty()) SignOutDialog(state.onlyHere, onConfirm = onSignOutAnyway, onDismiss = onStayConnected)
}

/** Asks before the phone signs out with the files [onlyHere] that no other device has (#864). */
@Composable
private fun SignOutDialog(onlyHere: List<String>, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MultiTheme.colors.raised,
        title = { Text("Sign out of AI Multi?") },
        text = {
            Text(
                "No other device has ${listed(onlyHere)} yet. ${if (onlyHere.size == 1) "It stays" else "They stay"} on this phone, and " +
                    "other devices can only get ${if (onlyHere.size == 1) "it" else "them"} once you sign in here again."
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Sign out") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The first of the [names], as in "“a.jpg”, “b.pdf”, “c.zip” and 2 more". */
private fun listed(names: List<String>): String {
    val shown = names.take(NAMES_SHOWN).mapTo(mutableListOf()) { "“$it”" }
    if (names.size > NAMES_SHOWN) shown += "${names.size - NAMES_SHOWN} more"
    return if (shown.size == 1) shown.single() else shown.dropLast(1).joinToString() + " and " + shown.last()
}

private const val NAMES_SHOWN = 3

/** What can end the sign-in on AI Multi, which doesn't say which one it was. */
internal const val WHY_SIGN_IN_ENDED = "It was disconnected there, your password changed, or you were away for a long time."

/** What syncs and when, what doesn't yet, and what never does. */
@Composable
private fun WhatSyncs(status: AccountStatus, sync: SyncStatus) {
    val notesAndTasks = if (sync.files) "Notes and tasks with their files" else "Notes, tasks"
    val whatSyncs = "$notesAndTasks, labels, projects and one-day events"
    Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            status !is AccountStatus.Connected -> Hint(
                "Once you sign in, your notes, tasks, labels, projects and one-day events are the same here and on AI Multi. " +
                    "This app asks before it uploads what is on this phone already."
            )
            sync.problem == SyncProblem.Unavailable -> Unit
            status.canWrite -> Hint(
                if (sync.push) {
                    "$whatSyncs sync when you open the app, a few seconds after you change something, and when something changes on AI Multi."
                } else {
                    "$whatSyncs sync when you open the app, and a few seconds after you change something."
                }
            )
            else -> Hint(
                "$whatSyncs come from AI Multi when you open the app" +
                    (if (sync.push) ", and when something changes there. " else ". ") +
                    "What you change here stays on this phone."
            )
        }
        if (status is AccountStatus.Connected && !status.canWrite && sync.firstUpload != null) {
            Hint("What was on this phone before you signed in isn't on AI Multi yet.")
        }
        val staysToo = if (status is AccountStatus.Connected && !sync.files) "files on notes and tasks, " else ""
        Hint("Weekly goals, reminders, ${staysToo}recordings, and events that repeat or have no day stay on this phone.")
    }
}

@Composable
internal fun Hint(text: String) = Text(text, style = MultiTheme.typography.secondary, color = MultiTheme.colors.muted)

/** When the phone last synced, and what is going on or went wrong since. Nothing before the first sync. */
@Composable
private fun SyncLines(sync: SyncStatus) {
    val colors = MultiTheme.colors
    val problem = sync.problem
    val synced = sync.syncedAt?.let { syncedText(LocalContext.current, it) }
    Column(
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (synced != null) Hint(synced)
        when {
            // The card under this one says how far an upload is.
            sync.running -> if (sync.firstUpload !is FirstUpload.Started) Hint("Syncing…")
            problem == SyncProblem.Unavailable -> Hint(problem.text())
            problem != null -> Text(problem.text(), style = MultiTheme.typography.secondary, color = colors.danger)
        }
    }
}

/** What AI Multi can't have as it is here, each with the reason. */
@Composable
private fun RefusedCard(refused: List<RefusedItem>) {
    MultiCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Only on this phone", style = MultiTheme.typography.cardTitle, modifier = Modifier.semantics { heading() })
            Text("These aren't on AI Multi as they are here. Once you change one, the app sends it again.", style = MultiTheme.typography.body)
            refused.forEach { item ->
                Column {
                    Text(item.title.ifBlank { "Untitled" }, style = MultiTheme.typography.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Hint(item.reason)
                }
            }
        }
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
private fun syncedText(context: Context, time: Long): String {
    val hour = DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_TIME)
    if (DateUtils.isToday(time)) return "Synced today at $hour."
    return "Synced on ${DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_DATE)} at $hour."
}

private fun SyncProblem.text() = when (this) {
    SyncProblem.Unavailable -> "This AI Multi doesn't sync with the app yet. Your work stays on this phone."
    SyncProblem.Unreachable -> "Couldn't reach AI Multi. $TRIES_AGAIN"
    SyncProblem.Busy -> "AI Multi is busy. $TRIES_AGAIN"
    SyncProblem.Unauthorized -> "AI Multi didn't accept this phone's sign-in. Sign out, then sign in again."
    SyncProblem.OtherAccount, SyncProblem.Expired, SyncProblem.Failed -> "Something went wrong while syncing. $TRIES_AGAIN"
}

private const val TRIES_AGAIN = "Your changes are safe here, and the app tries again when you change something or open it."

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AccountScreenPreview() {
    MultiTheme {
        AccountScreen(
            state = AccountUiState("ai-multi.example", AccountStatus.SignedOut, offersGoogle = true, notice = AccountNotice.Cancelled),
            signIn = SignInActions({}, {}, {}),
            onSignOut = {},
            onUpload = {},
        )
    }
}
