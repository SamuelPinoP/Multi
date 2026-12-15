package com.example.multi.ui.drafts

import com.example.multi.testutil.FakeDraftStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** What a screen's boxes keep of what was typed in them, and which one opens again (#757). */
class DraftsViewModelTest {

    private val store = FakeDraftStore()
    private val saved = mapOf("title" to "Dentist", "description" to "Check-up", "address" to "")

    private fun drafts(screen: String = "events") = DraftsViewModel(store, screen)

    @Test
    fun aBox_opensOnWhatItShowsWithNothingTyped_withWhatWasTypedOnTop() {
        val drafts = drafts()
        assertEquals(saved, drafts.opening("event:7", saved))

        store.keep("event:7", mapOf("description" to "Cleaning"))

        assertEquals(saved + ("description" to "Cleaning"), drafts.opening("event:7", saved))
    }

    @Test
    fun onlyWhatThePersonChanged_isKept() {
        val drafts = drafts()

        drafts.changed("event:7", saved, saved + ("address" to "Main St"))
        assertEquals(mapOf("address" to "Main St"), store.draft("event:7"))

        drafts.changed("event:7", saved, saved + mapOf("title" to "Dentist at 5", "address" to "Main St"))
        assertEquals(mapOf("title" to "Dentist at 5", "address" to "Main St"), store.draft("event:7"))

        // Typed back to what it was: nothing to keep.
        drafts.changed("event:7", saved, saved)
        assertNull(store.draft("event:7"))
    }

    @Test
    fun aBoxThatOpens_isKeptAsTheOneOpenOnItsScreen() {
        drafts("events").opened("event:new")
        drafts("goals").opened("mindset:new")

        assertEquals("event:new", drafts("events").leftOpen)
        assertEquals("mindset:new", drafts("goals").leftOpen)
        assertNull(drafts("events-calendar").leftOpen)
    }

    @Test
    fun closingABox_keepsWhatWasTyped_andItsNoLongerOpen() {
        val drafts = drafts()
        drafts.opened("event:new")
        drafts.changed("event:new", emptyMap(), mapOf("title" to "Dentist"))

        drafts.closed("event:new")

        assertNull(drafts().leftOpen)
        assertEquals(mapOf("title" to "Dentist"), drafts().opening("event:new", emptyMap()))
    }

    @Test
    fun closingABoxThatIsntTheOpenOne_leavesTheOpenOne() {
        val drafts = drafts()
        drafts.opened("event:7")

        drafts.closed("event:new")

        assertEquals("event:7", drafts().leftOpen)
    }

    @Test
    fun aBoxThatIsDone_dropsWhatWasTyped_andItsNoLongerOpen() {
        val drafts = drafts()
        drafts.opened("event:new")
        drafts.changed("event:new", emptyMap(), mapOf("title" to "Dentist"))
        drafts.changed("event:7", saved, saved + ("title" to "Dentist at 5"))

        drafts.done("event:new")

        assertNull(drafts().leftOpen)
        assertNull(store.draft("event:new"))
        assertEquals(mapOf("title" to "Dentist at 5"), store.draft("event:7"))
    }

    @Test
    fun theBoxLeftOpen_isTheOneOpenWhenTheScreenOpened() {
        store.setOpenBox("events", "event:new")
        val drafts = drafts()

        drafts.closed("event:new")

        assertEquals("event:new", drafts.leftOpen)
        assertNull(drafts().leftOpen)
    }
}
