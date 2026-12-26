package com.example.multi

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/** Light or dark, as the person chose on the account sheet (#900), in Settings or with the menu's switch (#758). */
enum class ThemeChoice(val label: String) {
    /** As the phone is set, until the person picks one. */
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

/**
 * Keeps the person's [ThemeChoice]. A pick is kept where the light and dark
 * switch has always kept it, so a phone that updates keeps its theme, and no
 * pick follows the phone.
 */
object ThemePreferences {
    private const val PREFS_NAME = "settings"
    private const val KEY_DARK_THEME = "dark_theme"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun choice(context: Context): ThemeChoice {
        val prefs = prefs(context)
        return when {
            !prefs.contains(KEY_DARK_THEME) -> ThemeChoice.SYSTEM
            prefs.getBoolean(KEY_DARK_THEME, false) -> ThemeChoice.DARK
            else -> ThemeChoice.LIGHT
        }
    }

    fun setChoice(context: Context, choice: ThemeChoice) {
        prefs(context).edit {
            when (choice) {
                ThemeChoice.SYSTEM -> remove(KEY_DARK_THEME)
                ThemeChoice.LIGHT -> putBoolean(KEY_DARK_THEME, false)
                ThemeChoice.DARK -> putBoolean(KEY_DARK_THEME, true)
            }
        }
    }
}
