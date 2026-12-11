package com.example.multi.testutil

import com.example.multi.data.AudioNotePreferences
import com.example.multi.data.RecordingMode

/** The recording page's remembered choice, in memory. */
class FakeAudioNotePreferences(override var mode: RecordingMode? = null) : AudioNotePreferences
