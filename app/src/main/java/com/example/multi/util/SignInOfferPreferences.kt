package com.example.multi.util

import android.content.Context
import androidx.core.content.edit

/**
 * Keeps what the person said to signing in to AI Multi: whether they answered
 * the offer that the app makes the first time it opens (#850), and whether they
 * put away Home's card that says that their work is only on this phone (#902).
 * The file stays out of backups (`backup_rules.xml`,
 * `data_extraction_rules.xml`): a new phone isn't signed in, so it says both
 * again.
 */
object SignInOfferPreferences {
    private const val PREFS_NAME = "ai_multi_offer"
    private const val KEY_ANSWERED = "answered"
    private const val KEY_CARD_PUT_AWAY = "card_put_away"

    private fun preferences(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAnswered(context: Context): Boolean = preferences(context).getBoolean(KEY_ANSWERED, false)

    /** Keeps the answer, or with false forgets it, so the next start makes the offer again. */
    fun setAnswered(context: Context, isAnswered: Boolean = true) =
        preferences(context).edit { putBoolean(KEY_ANSWERED, isAnswered) }

    fun isCardPutAway(context: Context): Boolean = preferences(context).getBoolean(KEY_CARD_PUT_AWAY, false)

    /** Keeps that the person put the card away, which is for good, or with false forgets it. */
    fun setCardPutAway(context: Context, isPutAway: Boolean = true) =
        preferences(context).edit { putBoolean(KEY_CARD_PUT_AWAY, isPutAway) }
}
