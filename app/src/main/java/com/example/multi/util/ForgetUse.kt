package com.example.multi.util

import android.content.Context
import com.example.multi.data.DraftStore
import com.example.multi.ui.goals.isGoalsBox
import com.example.multi.ui.navigation.MenuPreferences

/**
 * Forgets what the app keeps of whoever uses it besides their work, so that it
 * opens as a new one does once they log out (#909): what they typed and didn't
 * save, the last screen, the projects that the menu shows open, what they said
 * to signing in, and the copies of notes that they shared.
 *
 * How the app looks stays, as it does on the web, and so does what is typed
 * for weekly goals, which are only ever on the phone.
 */
fun forgetUse(context: Context, drafts: DraftStore) {
    drafts.dropAllBut(::isGoalsBox)
    LastVisitedPreferences.forget(context)
    MenuPreferences.setOpenProjects(context, emptySet())
    SignInOfferPreferences.setAnswered(context, false)
    SignInOfferPreferences.setCardPutAway(context, false)
    context.cacheDir.listFiles { file -> file.isFile && file.name.startsWith(SHARED_NOTE) }?.forEach { it.delete() }
}

/** How the files start that a note is shared as, in the app's cache. */
const val SHARED_NOTE = "note_"
