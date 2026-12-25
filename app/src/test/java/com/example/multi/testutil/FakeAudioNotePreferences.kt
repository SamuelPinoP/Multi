package com.example.multi.testutil

import com.example.multi.data.AudioNotePreferences
import com.example.multi.data.RecordingMode

/** What the phone remembers about its voice notes, in memory. */
class FakeAudioNotePreferences(
    override var mode: RecordingMode? = null,
    override var withoutWords: Set<String> = emptySet(),
) : AudioNotePreferences
