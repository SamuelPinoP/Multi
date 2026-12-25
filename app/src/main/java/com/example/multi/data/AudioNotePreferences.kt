package com.example.multi.data

import android.content.Context
import androidx.core.content.edit

/** What the phone remembers about its voice notes (#737). */
interface AudioNotePreferences {
    /** The way of making voice notes last chosen on a phone that offers a choice, or null before the first. */
    var mode: RecordingMode?

    /** The recordings, by name, whose words aren't all written: they're still being written, or couldn't be (#905). */
    var withoutWords: Set<String>
}

/** [AudioNotePreferences] in the app's SharedPreferences. */
class SharedAudioNotePreferences(context: Context) : AudioNotePreferences {

    private val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override var mode: RecordingMode?
        get() = preferences.getString(KEY_MODE, null)?.let { name -> RecordingMode.entries.firstOrNull { it.name == name } }
        set(value) = preferences.edit { putString(KEY_MODE, value?.name) }

    override var withoutWords: Set<String>
        get() = preferences.getStringSet(KEY_WITHOUT_WORDS, null).orEmpty().toSet()
        set(value) = preferences.edit { putStringSet(KEY_WITHOUT_WORDS, value) }

    private companion object {
        const val FILE = "audio_notes"
        const val KEY_MODE = "mode"
        const val KEY_WITHOUT_WORDS = "without_words"
    }
}
