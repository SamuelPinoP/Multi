package com.example.multi

/**
 * Simple model representing a note entry. An audio note (#737) also has a
 * recording: [audioFile] is its name among the app's recordings
 * ([com.example.multi.data.AudioFiles]), and the text is its transcript.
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
    var audioFile: String? = null,
    val updatedAt: Long = 0L,
)
