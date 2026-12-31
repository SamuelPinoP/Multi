package com.example.multi.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every way the phone and AI Multi can have changed the same item, and what comes of it. */
class SyncMergeTest {

    private val task = mapOf(
        TITLE to "Pay the bill", DESCRIPTION to "Before the 10th", STATUS to "TODO", COMPLETED_AT to null, PRIORITY to "NONE",
        DUE_DATE to "2026-12-10", PROJECT_ID to null, LABEL_IDS to setOf("home"), CREATED_AT to "2026-12-01T08:00:00Z",
    )
    private val note = mapOf(TITLE to "Groceries", CONTENT to "Milk. Eggs.", CREATED_AT to "2026-12-01T08:00:00Z")
    private val event = mapOf(
        TITLE to "Dentist", DESCRIPTION to "", LOCATION to "1 Main Street", DATE to "2026-12-20", START_TIME to "09:30", REPEATS to "NONE",
    )

    private fun copy(fields: Fields, deleted: Boolean = false) = ItemCopy(fields, deleted)

    /** [changedAt] is after [earlier]'s. */
    private fun later(fields: Fields, deleted: Boolean = false) = Side(fields, deleted, changedAt = 2_000)

    private fun earlier(fields: Fields, deleted: Boolean = false) = Side(fields, deleted, changedAt = 1_000)

    @Test
    fun changesToDifferentFields_areBothKept_whoeverWasLater() {
        val phone = task + (TITLE to "Pay the electricity bill")
        val server = task + (DUE_DATE to "2026-12-12")

        for (sides in listOf(earlier(phone) to later(server), later(phone) to earlier(server))) {
            val merged = SyncKind.TASK.merge(copy(task), sent = null, sides.first, sides.second)

            assertEquals(task + (TITLE to "Pay the electricity bill") + (DUE_DATE to "2026-12-12"), merged.fields)
            assertTrue(merged.unsent)
            assertFalse(merged.deleted)
        }
    }

    @Test
    fun aChangeFromAiMultiOnly_isTaken_andNothingIsLeftToSend() {
        val merged = SyncKind.TASK.merge(copy(task), null, later(task), earlier(task + (PRIORITY to "HIGH")))

        assertEquals("HIGH", merged.fields[PRIORITY])
        assertFalse(merged.unsent)
    }

    @Test
    fun theSameFieldChangedOnBothSides_keepsTheLaterChange() {
        val phone = task + (TITLE to "From the phone")
        val server = task + (TITLE to "From AI Multi")

        val phoneLater = SyncKind.TASK.merge(copy(task), null, later(phone), earlier(server))
        assertEquals("From the phone", phoneLater.fields[TITLE])
        assertTrue(phoneLater.unsent)

        val serverLater = SyncKind.TASK.merge(copy(task), null, earlier(phone), later(server))
        assertEquals("From AI Multi", serverLater.fields[TITLE])
        assertFalse(serverLater.unsent)
    }

    @Test
    fun theSameChangeOnBothSides_isNoConflict() {
        val changed = note + (CONTENT to "Milk. Eggs. Bread.")

        val merged = SyncKind.NOTE.merge(copy(note), null, earlier(changed), later(changed))

        assertEquals(changed, merged.fields)
        assertFalse(merged.unsent)
        assertNull(merged.lostText)
    }

    @Test
    fun aNotesTextChangedOnBothSides_keepsTheLaterOne_andTheOtherAsLost() {
        val phone = note + (CONTENT to "Milk. Eggs. Butter.")
        val server = note + (CONTENT to "Milk. Eggs. Flour.")

        val phoneLater = SyncKind.NOTE.merge(copy(note), null, later(phone), earlier(server))
        assertEquals("Milk. Eggs. Butter.", phoneLater.fields[CONTENT])
        assertEquals("Milk. Eggs. Flour.", phoneLater.lostText)

        val serverLater = SyncKind.NOTE.merge(copy(note), null, earlier(phone), later(server))
        assertEquals("Milk. Eggs. Flour.", serverLater.fields[CONTENT])
        assertEquals("Milk. Eggs. Butter.", serverLater.lostText)
    }

    @Test
    fun aNotesTextThatIsStillInTheLaterOne_isntLost() {
        val phone = note + (CONTENT to "Milk. Eggs. Butter. Flour.")
        val server = note + (CONTENT to "Milk. Eggs. Butter.")

        assertNull(SyncKind.NOTE.merge(copy(note), null, later(phone), earlier(server)).lostText)
        assertNull(SyncKind.NOTE.merge(copy(note), null, later(note + (CONTENT to "Rice.")), earlier(note + (CONTENT to ""))).lostText)
    }

    @Test
    fun aNoteThatWasOnlyOpened_whichStartsItsSentencesWithCapitals_isntAChange() {
        val written = mapOf(TITLE to "groceries", CONTENT to "milk. eggs.\nbread", CREATED_AT to null)
        val opened = mapOf(TITLE to "Groceries", CONTENT to "Milk. Eggs.\nBread", CREATED_AT to null)

        assertEquals(emptyMap<String, Any?>(), SyncKind.NOTE.changes(copy(written), opened))

        // So a later change on AI Multi has nothing to argue with.
        val merged = SyncKind.NOTE.merge(copy(written), null, later(opened), earlier(written + (CONTENT to "milk. eggs.\nbread. rice")))
        assertEquals("milk. eggs.\nbread. rice", merged.fields[CONTENT])
        assertEquals("What is the same stays as the phone has it", "Groceries", merged.fields[TITLE])
        assertFalse(merged.unsent)
        assertNull(merged.lostText)
    }

    /** Until #1004, opening a note also put capitals in its links and after its numbers. AI Multi never got those. */
    @Test
    fun capitalsFromBefore1004_inANoteThatWasOnlyOpened_arentAChange() {
        val written = mapOf(TITLE to "5 km run", CONTENT to "see https://example.com/map.html", CREATED_AT to null)
        val opened = mapOf(TITLE to "5 Km run", CONTENT to "See https://example.Com/map.Html", CREATED_AT to null)

        assertEquals(emptyMap<String, Any?>(), SyncKind.NOTE.changes(copy(written), opened))
        assertEquals("Only the title", mapOf(TITLE to "6 km run"), SyncKind.NOTE.changes(copy(written), opened + (TITLE to "6 km run")))

        // Whatever AI Multi changes in the note, its link is whole again on the phone too, also when nobody knows what both had.
        val renamed = written + (TITLE to "6 km run")
        for ((onAiMulti, known) in listOf(renamed to copy(written), written to null)) {
            val merged = SyncKind.NOTE.merge(known, null, later(opened), earlier(onAiMulti))
            assertEquals(onAiMulti, merged.fields)
            assertFalse(merged.unsent)
            assertNull(merged.lostText)
        }
    }

    @Test
    fun aLinkThatIsPutRightOnOneSide_isRightOnTheOther() {
        val broken = note + (CONTENT to "See https://example.Com/map.Html")
        val right = note + (CONTENT to "See https://example.com/map.html")

        assertEquals(mapOf(CONTENT to right[CONTENT]), SyncKind.NOTE.changes(copy(broken), right))
        val onThePhone = SyncKind.NOTE.merge(copy(broken), null, earlier(right), later(broken + (TITLE to "Map")))
        assertEquals(right + (TITLE to "Map"), onThePhone.fields)
        assertTrue(onThePhone.unsent)

        val onAiMulti = SyncKind.NOTE.merge(copy(broken), null, later(broken), earlier(right))
        assertEquals(right, onAiMulti.fields)
        assertFalse(onAiMulti.unsent)
        assertNull(onAiMulti.lostText)
    }

    @Test
    fun aStatusKeepsTheTimeItWasDone() {
        val donePhone = task + mapOf(STATUS to "DONE", COMPLETED_AT to "2026-12-09T10:00:00Z")
        val startedOnAiMulti = task + (STATUS to "IN_PROGRESS")

        val phoneLater = SyncKind.TASK.merge(copy(task), null, later(donePhone), earlier(startedOnAiMulti))
        assertEquals("DONE" to "2026-12-09T10:00:00Z", phoneLater.fields[STATUS] to phoneLater.fields[COMPLETED_AT])

        val serverLater = SyncKind.TASK.merge(copy(task), null, earlier(donePhone), later(startedOnAiMulti))
        assertEquals("IN_PROGRESS" to null, serverLater.fields[STATUS] to serverLater.fields[COMPLETED_AT])
    }

    @Test
    fun aTasksLabels_keepWhatEachSideAddedAndTookAway() {
        val before = task + (LABEL_IDS to setOf("home", "bills"))
        val phone = task + (LABEL_IDS to setOf("bills", "urgent")) // Took home away and added urgent.
        val server = task + (LABEL_IDS to setOf("home", "bills", "bank")) // Added bank.

        val merged = SyncKind.TASK.merge(copy(before), null, earlier(phone), later(server))

        assertEquals(setOf("bills", "urgent", "bank"), merged.fields[LABEL_IDS])
        assertTrue(merged.unsent)
    }

    @Test
    fun anItemDeletedOnOneSideAndUntouchedOnTheOther_isDeleted() {
        val byPhone = SyncKind.NOTE.merge(copy(note), null, later(note, deleted = true), earlier(note))
        assertTrue(byPhone.deleted)
        assertTrue(byPhone.unsent)

        val byAiMulti = SyncKind.NOTE.merge(copy(note), null, earlier(note), later(note, deleted = true))
        assertTrue(byAiMulti.deleted)
        assertFalse(byAiMulti.unsent)
    }

    @Test
    fun anItemDeletedOnOneSideAndChangedOnTheOther_comesBack() {
        val changed = note + (CONTENT to "Milk. Eggs. Bread.")

        val deletedByAiMulti = SyncKind.NOTE.merge(copy(note), null, earlier(changed), later(note, deleted = true))
        assertFalse(deletedByAiMulti.deleted)
        assertEquals("Milk. Eggs. Bread.", deletedByAiMulti.fields[CONTENT])
        assertTrue(deletedByAiMulti.unsent)

        val deletedByPhone = SyncKind.NOTE.merge(copy(note), null, later(note, deleted = true), earlier(changed))
        assertFalse(deletedByPhone.deleted)
        assertEquals("Milk. Eggs. Bread.", deletedByPhone.fields[CONTENT])
        assertFalse(deletedByPhone.unsent)
    }

    @Test
    fun aNoteDeletedForGoodOnThePhone_andChangedOnAiMulti_comesBackWithAiMultisText() {
        val changed = note + (CONTENT to "Milk. Eggs. Bread.")

        // A tombstone has no text left, which isn't a change to it.
        val merged = SyncKind.NOTE.merge(copy(note), null, later(emptyMap(), deleted = true), earlier(changed))

        assertFalse(merged.deleted)
        assertEquals(changed, merged.fields)
        assertFalse(merged.unsent)
    }

    @Test
    fun anEventDeletedOnThePhone_andMovedToAnotherTimeOnAiMulti_comesBack() {
        for (change in listOf(START_TIME to "10:00", END_DATE to "2026-12-22")) {
            val merged = SyncKind.EVENT.merge(copy(event), null, later(event - REPEATS, deleted = true), earlier(event + change))

            assertFalse("Also when the phone doesn't show it: $change", merged.deleted)
        }
    }

    /** As an AI Multi that doesn't take the phone's start times (#769), but says its own. */
    @Test
    fun whatAiMultiDoesntTake_staysOnThePhone_untilItChangesThere() {
        val onPhone = event + (START_TIME to "10:00")
        fun merged(server: Fields, deleted: Boolean = false) = SyncKind.EVENT.merge(
            copy(event), null, Side(onPhone, deleted = false, changedAt = 1_000, notTaken = setOf(START_TIME)), later(server, deleted),
        )

        val moved = merged(event + (DATE to "2026-12-21"))
        assertEquals(onPhone + (DATE to "2026-12-21"), moved.fields)
        assertFalse("There's nothing to send", moved.unsent)
        assertEquals("11:00", merged(event + (START_TIME to "11:00")).fields[START_TIME])
        assertTrue("It's no change that brings back what was deleted there", merged(event, deleted = true).deleted)
    }

    @Test
    fun anItemTakenOutOfTheTrash_isBackOnBothSides() {
        val byPhone = SyncKind.TASK.merge(copy(task, deleted = true), null, later(task), earlier(task, deleted = true))
        assertFalse(byPhone.deleted)
        assertTrue(byPhone.unsent)

        val byAiMulti = SyncKind.TASK.merge(copy(task, deleted = true), null, earlier(task, deleted = true), later(task))
        assertFalse(byAiMulti.deleted)
        assertFalse(byAiMulti.unsent)
    }

    @Test
    fun aLabelDeletedOnOneSide_staysDeleted_evenIfTheOtherSideRenamedIt() {
        val label = mapOf(NAME to "Bills", COLOR to "#2563eb")
        val renamed = label + (NAME to "Utilities")

        assertTrue(SyncKind.LABEL.merge(copy(label), null, later(renamed), earlier(label, deleted = true)).deleted)
        val byPhone = SyncKind.LABEL.merge(copy(label), null, earlier(emptyMap(), deleted = true), later(renamed))
        assertTrue(byPhone.deleted)
        assertTrue(byPhone.unsent)
    }

    @Test
    fun aChangeWhoseAnswerWasLost_isKnownAsThePhonesOwn() {
        val sent = copy(mapOf(CONTENT to "Milk. Eggs. Bread."))
        val server = note + (CONTENT to "Milk. Eggs. Bread.")

        // Written on since: no conflict, though AI Multi's copy is later than what the phone knew.
        val writtenOn = SyncKind.NOTE.merge(copy(note), sent, earlier(note + (CONTENT to "Milk. Eggs. Rice.")), later(server))
        assertEquals("Milk. Eggs. Rice.", writtenOn.fields[CONTENT])
        assertTrue(writtenOn.unsent)
        assertNull(writtenOn.lostText)

        // Changed back since: the phone's latest wish goes out too.
        val changedBack = SyncKind.NOTE.merge(copy(note), sent, earlier(note), later(server))
        assertEquals("Milk. Eggs.", changedBack.fields[CONTENT])
        assertTrue(changedBack.unsent)

        // AI Multi never got it, or it changed again there: an ordinary conflict.
        val changedThere = SyncKind.NOTE.merge(
            copy(note), sent, earlier(note + (CONTENT to "Milk. Eggs. Bread.")), later(note + (CONTENT to "Tea.")),
        )
        assertEquals("Tea.", changedThere.fields[CONTENT])
        assertEquals("Milk. Eggs. Bread.", changedThere.lostText)
    }

    @Test
    fun aNewItemWhoseAnswerWasLost_startsFromWhatWasSent() {
        val changedThere = SyncKind.NOTE.merge(null, copy(note), earlier(note), later(note + (TITLE to "Shopping")))
        assertEquals("Shopping", changedThere.fields[TITLE])
        assertFalse(changedThere.unsent)

        val changedHere = SyncKind.NOTE.merge(null, copy(note), earlier(note + (TITLE to "Shopping")), later(note))
        assertEquals("Shopping", changedHere.fields[TITLE])
        assertTrue(changedHere.unsent)
    }

    @Test
    fun aDeleteWhoseAnswerWasLost_canStillBeTakenBack() {
        val merged = SyncKind.NOTE.merge(copy(note), copy(emptyMap(), deleted = true), earlier(note), later(note, deleted = true))

        assertFalse(merged.deleted)
        assertTrue(merged.unsent)
    }

    @Test
    fun anItemBothSidesHaveWithoutACommonCopy_losesNothing() {
        val merged = SyncKind.NOTE.merge(null, null, earlier(note), later(note + (CONTENT to "Flour."), deleted = true))

        assertFalse(merged.deleted)
        assertEquals("Flour.", merged.fields[CONTENT])
        assertEquals("Milk. Eggs.", merged.lostText)
    }

    @Test
    fun whatThePhoneDoesntKnow_staysAsAiMultiHasIt() {
        val server = event + mapOf(DATE to "2026-12-21", END_DATE to "2026-12-22")
        val phone = event - REPEATS

        val merged = SyncKind.EVENT.merge(copy(event), null, later(phone + (TITLE to "Dentist, Dr. Lee")), earlier(server))
        assertEquals(server + (TITLE to "Dentist, Dr. Lee"), merged.fields)

        // A phone event without a day says nothing about the day.
        val everyMonday = SyncKind.EVENT.merge(copy(event), null, later(phone - DATE), earlier(server))
        assertEquals("2026-12-21", everyMonday.fields[DATE])
        assertFalse(everyMonday.unsent)
    }

    @Test
    fun changes_areOnlyWhatAiMultiDoesntHave() {
        assertEquals("Everything, for an item AI Multi doesn't have", task, SyncKind.TASK.changes(null, task))
        assertEquals(emptyMap<String, Any?>(), SyncKind.TASK.changes(copy(task), task + (TITLE to " Pay the bill ")))
        assertEquals(
            mapOf(STATUS to "DONE", COMPLETED_AT to "2026-12-09T10:00:00Z", LABEL_IDS to emptySet<String>()),
            SyncKind.TASK.changes(
                copy(task),
                task + mapOf(STATUS to "DONE", COMPLETED_AT to "2026-12-09T10:00:00Z", LABEL_IDS to emptySet<String>()),
            ),
        )
        assertEquals(
            "Empty is the same as nothing",
            emptyMap<String, Any?>(),
            SyncKind.EVENT.changes(copy(event + (DESCRIPTION to null)), event + (DESCRIPTION to "")),
        )
    }
}
