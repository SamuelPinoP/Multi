package com.example.multi.ui.account

import com.example.multi.data.sync.ItemCounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** How the AI Multi page says what an upload has in it (#743). */
class UploadWordsTest {

    @Test
    fun everyKindThatThereIsAnyOf_isSaid() {
        assertEquals("212 notes, 40 events and 18 tasks", ItemCounts(notes = 212, events = 40, tasks = 18).inWords())
        assertEquals("2 notes and 3 labels", ItemCounts(notes = 2, labels = 3).inWords())
        assertEquals(
            "1 note, 1 event, 1 task, 1 project and 1 label",
            ItemCounts(notes = 1, events = 1, tasks = 1, projects = 1, labels = 1).inWords(),
        )
        assertEquals("5 projects", ItemCounts(projects = 5).inWords())
    }

    @Test
    fun whatIsInTheTrash_isSaidToGoAlong_toTheAccountsTrash() {
        assertNull(ItemCounts(notes = 3).trashInWords())
        assertEquals(
            "What you add also takes along 1 item in this phone’s trash, to your account’s trash.",
            ItemCounts(tasks = 2, inTrash = 1).trashInWords(),
        )
        assertEquals(
            "What you add also takes along 12 items in this phone’s trash, to your account’s trash.",
            ItemCounts(notes = 20, inTrash = 12).trashInWords(),
        )
    }
}
