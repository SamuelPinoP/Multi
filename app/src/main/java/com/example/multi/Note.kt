package com.example.multi

/**
 * Simple model representing a note entry. An audio note (#737) also has a
 * recording: [audioFile] is its name among the app's recordings
 * ([com.example.multi.data.AudioFiles]), and the text is its transcript.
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
)
