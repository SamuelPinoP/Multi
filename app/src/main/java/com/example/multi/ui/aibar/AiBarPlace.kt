package com.example.multi.ui.aibar

import android.content.Context
import androidx.core.content.edit

/** Where the AI bar waits on the pages (#759), as on AI Multi: a bar above the tabs, a ✦ button, or nowhere. */
enum class AiBarPlace(val label: String) {
    /** A bar above the tabs, the default. */
    BAR("Bar"),

    /** A ✦ button at the bottom right, above the tabs. */
    BUTTON("Button"),

    /** On no page. The + in the tabs still adds a task, and Settings brings the bar back. */
    HIDDEN("Hidden"),
}

/** Keeps where the person put the AI bar, on the phone, in the file that keeps the theme. Until they pick, it's a bar. */
object AiBarPreferences {
    private const val PREFS_NAME = "settings"
    private const val KEY_AI_BAR = "ai_bar"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun place(context: Context): AiBarPlace {
        val name = prefs(context).getString(KEY_AI_BAR, null)
        return AiBarPlace.entries.firstOrNull { it.name == name } ?: AiBarPlace.BAR
    }

    fun setPlace(context: Context, place: AiBarPlace) {
        prefs(context).edit { putString(KEY_AI_BAR, place.name) }
    }
}
