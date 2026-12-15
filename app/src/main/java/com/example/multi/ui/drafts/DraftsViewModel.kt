package com.example.multi.ui.drafts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.multi.data.DraftStore

/**
 * The drafts of the boxes on one screen (#757). A box that doesn't save as
 * you type, such as the new-event form, hands each change here, and what was
 * typed stays on the phone until the box is saved, cancelled or discarded.
 * Which box is open is kept too, so the screen opens it again when the person
 * comes back to it, also after the app was closed.
 *
 * A box's draft is what the person changed in it: the fields that differ from
 * what it opened with, an empty form or the saved item. So a box that edits an
 * item opens again on the item as it is now, which sync may have changed, with
 * the person's changes on top.
 *
 * @param screen the screen's route, such as "events": which box is open is kept per screen.
 */
class DraftsViewModel(private val store: DraftStore, private val screen: String) : ViewModel() {

    /**
     * The box that was open on this screen when the person last left it, or
     * null. The screen opens it again, or says it [closed] when it can't.
     */
    val leftOpen: String? = store.openBox(screen)

    /** What [box] opens with: [saved], what it shows when nothing was typed in it, with what was typed on top. */
    fun opening(box: String, saved: Map<String, String>): Map<String, String> = saved + store.draft(box).orEmpty()

    /** [box] is open on this screen. */
    fun opened(box: String) = store.setOpenBox(screen, box)

    /** [box], which opened on [saved], shows [fields] now: what the person changed is kept. */
    fun changed(box: String, saved: Map<String, String>, fields: Map<String, String>) =
        store.keep(box, fields.filter { (name, value) -> saved[name] != value })

    /** [box] closed without saving, with Back or a tap outside it: what was typed in it stays for next time. */
    fun closed(box: String) {
        if (store.openBox(screen) == box) store.setOpenBox(screen, null)
    }

    /** [box] was saved, cancelled or discarded: what was typed in it goes. */
    fun done(box: String) {
        store.drop(box)
        closed(box)
    }

    companion object {
        /** Factory so a screen can hand in the store from the [com.example.multi.di.ServiceLocator] and its route. */
        fun factory(store: DraftStore, screen: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(DraftsViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return DraftsViewModel(store, screen) as T
                }
            }
    }
}

/**
 * Keeps what [box] shows while it's on screen, as [fields] says, and that it's
 * open: each change goes to [drafts] as it's made. [saved] is what the box
 * opened with when nothing had been typed in it.
 */
@Composable
fun KeepDraft(drafts: DraftsViewModel, box: String, saved: Map<String, String>, fields: () -> Map<String, String>) {
    LaunchedEffect(drafts, box) {
        drafts.opened(box)
        snapshotFlow(fields).collect { drafts.changed(box, saved, it) }
    }
}
