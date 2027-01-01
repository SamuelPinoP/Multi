package com.example.multi

/**
 * Simple model representing a note entry. A voice note (#737) also has one or
 * more recordings, which are among the files on it (#907): together they're
 * [recordingSeconds] long, or it's null for a note without one. While the words
 * of the last one are still coming in, it [isWriting]. Nothing saves either of
 * the two with the note.
 *
 * [updatedAt] is when its title or text last changed, here or on AI Multi, as
 * its repository keeps it: what the notes list and the editor show as
 * "Edited" (#762). The repository sets it on every write, whatever a note
 * passed to it says.
 */
data class Note(
    var id: Long = 0L,
    var header: String = "",
    var content: String,
    var created: Long = System.currentTimeMillis(),
    var lastOpened: Long = System.currentTimeMillis(),
    var scroll: Int = 0,
    var cursor: Int = 0,
    var attachmentUri: String? = null,
    val recordingSeconds: Long? = null,
    val isWriting: Boolean = false,
    val updatedAt: Long = 0L,
) {
    /** Whether it's a voice note. */
    val hasRecording: Boolean get() = recordingSeconds != null
}
