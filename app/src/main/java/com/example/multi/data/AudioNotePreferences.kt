package com.example.multi.data

import android.content.Context
import androidx.core.content.edit

/** What the recording page remembers (#737). */
interface AudioNotePreferences {
    /** The way of making audio notes last chosen on a phone that offers a choice, or null before the first. */
    var mode: RecordingMode?
}

/** [AudioNotePreferences] in the app's SharedPreferences. */
class SharedAudioNotePreferences(context: Context) : AudioNotePreferences {

    private val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override var mode: RecordingMode?
        get() = preferences.getString(KEY_MODE, null)?.let { name -> RecordingMode.entries.firstOrNull { it.name == name } }
        set(value) = preferences.edit { putString(KEY_MODE, value?.name) }

    private companion object {
        const val FILE = "audio_notes"
        const val KEY_MODE = "mode"
    }
}
