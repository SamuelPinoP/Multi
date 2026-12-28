package com.example.multi.ui.navigation

import android.content.Context
import androidx.core.content.edit

/** Which projects the menu shows the pages of (#901), kept on the phone, as the web keeps them in the browser. */
object MenuPreferences {
    private const val PREFS_NAME = "settings"
    private const val KEY_OPEN_PROJECTS = "menu_open_projects"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun openProjects(context: Context): Set<String> = prefs(context).getStringSet(KEY_OPEN_PROJECTS, null).orEmpty().toSet()

    fun setOpenProjects(context: Context, uuids: Set<String>) {
        prefs(context).edit { putStringSet(KEY_OPEN_PROJECTS, uuids) }
    }
}
