package com.example.multi

/**
 * A note in the trash bin, and when it was [deleted]. Its [id] is the note's
 * own, which it keeps when restored, and a voice note keeps its recordings,
 * [recordingSeconds] long together, until it is deleted for good.
 */
data class TrashedNote(
    var id: Long = 0L,
    var header: String = "",
    var content: String,
    var created: Long,
    var deleted: Long = System.currentTimeMillis(),
    var attachmentUri: String? = null,
    val recordingSeconds: Long? = null,
) {
    /** Whether it's a voice note. */
    val hasRecording: Boolean get() = recordingSeconds != null
}
