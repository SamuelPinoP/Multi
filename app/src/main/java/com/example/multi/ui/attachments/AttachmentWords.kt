package com.example.multi.ui.attachments

import com.example.multi.data.attachments.Attachment
import com.example.multi.data.attachments.FileState
import com.example.multi.data.attachments.MissingReason
import com.example.multi.data.attachments.VOICE_NOTE
import com.example.multi.data.attachments.fileLabel
import com.example.multi.data.attachments.formatFileSize

// What the app says about the files on tasks and notes (#865), in AI Multi's words.

/** What the file is and how big: "PDF document · 1.2 MB". */
internal fun Attachment.about(): String = "${fileLabel(name)} · ${formatFileSize(size)}"

/** What's going on with the file, or null when it's simply here. */
internal fun Attachment.news(): String? = problem ?: when (val state = state) {
    is FileState.Here -> when {
        state.sending != null -> "Sending…"
        state.waitsForRoom -> WAITS_FOR_ROOM
        else -> null
    }
    is FileState.Adding -> "Adding…"
    is FileState.Coming -> "Getting it…"
    is FileState.Missing -> state.reason.words()
    FileState.Removed -> "Removed from this phone. Tap to get it again"
    FileState.Unknown -> null
}

/** Why a file isn't on the phone. */
internal fun MissingReason?.words(): String = when (this) {
    null -> "Not on this phone yet. Tap to get it"
    MissingReason.Waiting -> "Waiting for a device that has this file"
    MissingReason.Gone -> "This file is gone: no device has it any more"
    MissingReason.OnWifi -> "Downloads on Wi-Fi. Tap to get it now"
    MissingReason.PhoneFull -> "This phone is almost full. Tap to try again"
    MissingReason.Failed -> "Couldn't get it. Tap to try again"
    MissingReason.NotConnected -> "Not on this phone. Connect to AI Multi to get it"
}

internal const val WAITS_FOR_ROOM = "Stays on this phone until there's room in the cloud for it"

/** What TalkBack says of a photo or a video, whose tile is only a picture. */
internal fun Attachment.spoken(): String = listOfNotNull(name, about(), news()).joinToString(", ")

/** "2 files", for how many there are. */
internal fun filesCount(count: Int): String = if (count == 1) "1 file" else "$count files"

/**
 * What to call a note with nothing on it but [files], or null without any: after the first one, as "Rent contract" for
 * "Rent contract.pdf". A photo's own name is often just a number. A note with a recording is a voice note (#907).
 */
internal fun titleOf(files: List<Attachment>): String? = files.firstOrNull()?.let { first ->
    when {
        files.any { it.recording != null } -> VOICE_NOTE
        first.isPhoto -> "Photo"
        first.isVideo -> "Video"
        else -> first.name.substringBeforeLast('.').ifBlank { first.name }
    }
}

/** Why files weren't attached, in one message. */
internal fun refusalMessage(refusals: List<String>): String? = when (refusals.size) {
    0 -> null
    1 -> refusals.single()
    else -> "${refusals.first()} ${refusals.size - 1} more couldn't be attached either."
}
