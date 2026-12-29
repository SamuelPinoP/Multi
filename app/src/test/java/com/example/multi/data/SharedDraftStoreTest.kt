package com.example.multi.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What is typed in boxes stays in its own file until it's dropped, or left for over 7 days (#757). */
@RunWith(RobolectricTestRunner::class)
class SharedDraftStoreTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private var clock = START
    private val file get() = context.getSharedPreferences("drafts", Context.MODE_PRIVATE)

    /** A store as the app makes one each time it starts, on the same file and clock. */
    private fun store() = SharedDraftStore(context, now = { clock })

    @Before
    fun setUp() {
        file.edit().clear().commit()
    }

    @Test
    fun whatIsKept_isThere_alsoForTheAppStartedAgain_untilItsDropped() {
        val store = store()
        store.keep("event:new", mapOf("title" to "Dentist", "address" to "Main St"))
        store.keep("goal-description:7", mapOf("text" to "Before work"))

        assertEquals(mapOf("title" to "Dentist", "address" to "Main St"), store.draft("event:new"))
        assertEquals(mapOf("title" to "Dentist", "address" to "Main St"), store().draft("event:new"))

        store.drop("event:new")

        assertNull(store().draft("event:new"))
        assertEquals(mapOf("text" to "Before work"), store().draft("goal-description:7"))
        assertNull(store().draft("event:7"))
    }

    @Test
    fun keepingNewFields_replacesTheOldOnes_andKeepingNoneDropsThem() {
        val store = store()
        store.keep("event:new", mapOf("title" to "Dentist", "address" to "Main St"))

        store.keep("event:new", mapOf("title" to "Dentist at 5"))
        assertEquals(mapOf("title" to "Dentist at 5"), store.draft("event:new"))

        store.keep("event:new", emptyMap())
        assertNull(store.draft("event:new"))
        assertFalse(file.contains("draft:event:new"))
    }

    @Test
    fun anEmptyField_isKept_asTheTextThatWasDeleted() {
        store().keep("event:7", mapOf("description" to ""))

        assertEquals(mapOf("description" to ""), store().draft("event:7"))
    }

    @Test
    fun aDraft_isKeptFor7Days_fromItsLastChange_thenDropped() {
        val store = store()
        store.keep("event:new", mapOf("title" to "Dentist"))
        clock += 5 * DAY
        store.keep("event:new", mapOf("title" to "Dentist at 5"))

        clock += 7 * DAY
        assertEquals(mapOf("title" to "Dentist at 5"), store.draft("event:new"))

        clock += 1
        assertNull(store.draft("event:new"))
        assertFalse(file.contains("draft:event:new"))
    }

    @Test
    fun readingADraft_orKeepingTheSameFields_doesNotCountAsAChange() {
        val store = store()
        store.keep("event:new", mapOf("title" to "Dentist"))
        clock += 6 * DAY
        store.draft("event:new")
        store.keep("event:new", mapOf("title" to "Dentist"))

        clock += DAY + 1
        assertNull(store.draft("event:new"))
    }

    @Test
    fun theOpenBox_isKeptPerScreen_untilItCloses() {
        val store = store()
        store.setOpenBox("events", "event:new")
        store.setOpenBox("goals", "mindset:new")

        assertEquals("event:new", store().openBox("events"))
        assertEquals("mindset:new", store().openBox("goals"))
        assertNull(store().openBox("events-calendar"))

        store.setOpenBox("events", "event:7")
        assertEquals("event:7", store().openBox("events"))

        store.setOpenBox("events", null)
        assertNull(store().openBox("events"))
        assertEquals("mindset:new", store().openBox("goals"))
    }

    /** Someone logs out (#909). */
    @Test
    fun droppingAllBoxesButSome_leavesThoseAndNothingElse() {
        val store = store()
        store.keep("event:new", mapOf("title" to "Dentist"))
        store.keep("goal:new", mapOf("name" to "Run"))
        store.setOpenBox("events", "event:new")
        store.setOpenBox("goals", "goal:new")

        store.dropAllBut { it.startsWith("goal:") }

        assertNull(store.draft("event:new"))
        assertNull(store.openBox("events"))
        assertEquals(mapOf("name" to "Run"), store().draft("goal:new"))
        assertEquals("goal:new", store().openBox("goals"))
        assertEquals(setOf("draft:goal:new", "open:goals"), file.all.keys)
    }

    @Test
    fun anOpenBox_isForgotten_after7Days() {
        store().setOpenBox("events", "event:new")

        clock += 7 * DAY
        assertEquals("event:new", store().openBox("events"))
        clock += 1
        assertNull(store().openBox("events"))
    }

    @Test
    fun theFirstUse_dropsEveryOldOrUnreadableEntry_andLeavesTheRest() {
        val old = store()
        old.keep("event:3", mapOf("title" to "Old"))
        old.setOpenBox("goals", "goal:3")
        clock += 3 * DAY
        old.keep("event:new", mapOf("title" to "Dentist"))
        file.edit().putString("draft:event:4", "not what a draft looks like").putString("theme", "dark").commit()
        clock += 5 * DAY

        store().draft("event:new")

        assertEquals(setOf("draft:event:new", "theme"), file.all.keys)
    }

    @Test
    fun aDraftKeptByAnotherVersion_thatCantBeRead_isNoDraft() {
        file.edit().putString("draft:event:new", "{\"fields\": 3}").putString("open:events", "[]").commit()

        assertNull(store().draft("event:new"))
        assertNull(store().openBox("events"))
        assertTrue(file.all.isEmpty())
    }

    private companion object {
        const val DAY = 24 * 60 * 60 * 1000L
        const val START = 1_765_000_000_000L
    }
}
