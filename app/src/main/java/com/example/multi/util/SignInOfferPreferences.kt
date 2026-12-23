package com.example.multi.util

import android.content.Context
import androidx.core.content.edit

/**
 * Keeps whether the person has answered the offer to sign in to AI Multi,
 * which the app makes the first time it opens (#850). The file stays out of
 * backups (`backup_rules.xml`, `data_extraction_rules.xml`): a new phone isn't
 * signed in, so it offers it again.
 */
object SignInOfferPreferences {
    private const val PREFS_NAME = "ai_multi_offer"
    private const val KEY_ANSWERED = "answered"

    private fun preferences(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAnswered(context: Context): Boolean = preferences(context).getBoolean(KEY_ANSWERED, false)

    /** Keeps the answer, or with false forgets it, so the next start makes the offer again. */
    fun setAnswered(context: Context, isAnswered: Boolean = true) =
        preferences(context).edit { putBoolean(KEY_ANSWERED, isAnswered) }
}
