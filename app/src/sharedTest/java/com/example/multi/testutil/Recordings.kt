package com.example.multi.testutil

import com.example.multi.data.NotesRepository
import com.example.multi.data.attachments.AttachedFiles
import com.example.multi.data.attachments.NewRecording
import com.example.multi.data.attachments.WordsEnd
import com.example.multi.data.newUuid

/**
 * Records a voice note (#907) as the app does, on the note [on] or on a new one, whose [words] were all in when it stopped,
 * and returns the recording's uuid.
 */
suspend fun NotesRepository.record(
    files: AttachedFiles,
    words: String = "",
    on: Long? = null,
    seconds: Long = 36,
    madeAt: Long = 1_800_000_000_000L,
    end: WordsEnd = WordsEnd.ALL_IN,
    bytes: ByteArray = "What was said: $words".toByteArray(),
): String {
    val recording = NewRecording(newUuid(), seconds, madeAt)
    files.start(recording.uuid).writeBytes(bytes)
    val note = addVoiceNote(on, words, recording)
    files.finish(recording.uuid)
    finishWords(note.id, recording.uuid, from = words, to = words, end)
    return recording.uuid
}
