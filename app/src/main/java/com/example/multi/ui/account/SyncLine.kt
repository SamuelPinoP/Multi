package com.example.multi.ui.account

import com.example.multi.data.sync.FirstUpload
import com.example.multi.data.sync.SyncProblem
import com.example.multi.data.sync.SyncStatus
import com.example.multi.data.sync.WaitingItem

/**
 * The account sheet's line about sync (#900).
 *
 * @property opensPage whether there's more to say than fits here, which is on the AI Multi page: what is waiting and
 *   why, or something that the person can do about it.
 */
internal data class SyncLine(val look: Look, val title: String, val detail: String? = null, val opensPage: Boolean = false) {
    /** What the line's icon shows. */
    enum class Look { DONE, RUNNING, OFFLINE, PROBLEM }
}

/**
 * How [sync] is going, for someone who is signed in, in one line.
 *
 * @param canWrite whether the app may change anything on AI Multi. If it may not, nothing here waits to go there.
 * @param lastSynced when the phone last synced, in words, or null if it hasn't yet.
 */
internal fun syncLine(sync: SyncStatus, canWrite: Boolean, isPhoneFull: Boolean, lastSynced: String?): SyncLine {
    val upload = sync.firstUpload
    val waiting = if (canWrite) sync.waiting.size + ((upload as? FirstUpload.Started)?.left?.total ?: 0) else 0
    val refused = sync.refused.size
    return when {
        sync.problem == SyncProblem.Unavailable -> SyncLine(
            SyncLine.Look.PROBLEM, "Not syncing", "This AI Multi doesn't sync with the app yet", opensPage = true,
        )
        // Without a problem, what waits goes in a few seconds, and so does the first sync of all.
        sync.running || (sync.problem == null && (waiting > 0 || sync.syncedAt == null)) -> SyncLine(
            SyncLine.Look.RUNNING,
            "Syncing…",
            detail = (upload as? FirstUpload.Started)?.let { "${it.total - it.left.total} of ${it.total} uploaded" },
            opensPage = upload is FirstUpload.Started,
        )
        sync.problem == SyncProblem.Unreachable -> SyncLine(
            SyncLine.Look.OFFLINE,
            "Offline" + changesWaiting(waiting),
            detail = if (waiting > 0) "Safe on this phone until you're online" else lastSynced,
            opensPage = true,
        )
        sync.problem != null -> SyncLine(
            SyncLine.Look.PROBLEM,
            "Couldn't sync" + changesWaiting(waiting),
            detail = if (waiting > 0) "Safe on this phone" else lastSynced,
            opensPage = true,
        )
        refused > 0 -> SyncLine(
            SyncLine.Look.PROBLEM,
            if (refused == 1) "1 change wasn't accepted" else "$refused changes weren't accepted",
            detail = "Only on this phone",
            opensPage = true,
        )
        !canWrite -> SyncLine(SyncLine.Look.DONE, UP_TO_DATE, "What you change here stays on this phone", opensPage = true)
        isPhoneFull -> SyncLine(SyncLine.Look.DONE, UP_TO_DATE, "This phone is almost full, so new files don't come", opensPage = true)
        upload is FirstUpload.Offered -> SyncLine(
            SyncLine.Look.DONE,
            UP_TO_DATE,
            "${upload.items.inWords()} ${if (upload.items.total == 1) "is" else "are"} only on this phone",
            opensPage = true,
        )
        else -> SyncLine(SyncLine.Look.DONE, UP_TO_DATE, "Same on this phone and on the web")
    }
}

private const val UP_TO_DATE = "Up to date"

private fun changesWaiting(count: Int): String = when (count) {
    0 -> ""
    1 -> ": 1 change waiting"
    else -> ": $count changes waiting"
}

/** "New task", "Changed note" or "Deleted event". */
internal fun WaitingItem.whatHappened(): String = when {
    isDeleted -> "Deleted $kind"
    isNew -> "New $kind"
    else -> "Changed $kind"
}
