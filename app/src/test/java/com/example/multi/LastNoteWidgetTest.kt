package com.example.multi

import android.app.Application
import android.content.Intent
import android.database.sqlite.SQLiteCantOpenDatabaseException
import androidx.test.core.app.ApplicationProvider
import com.example.multi.data.NotesRepository
import com.example.multi.di.ServiceLocator
import com.example.multi.testutil.FakeNotesRepository
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkedScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** A tap on the widget opens the last note. */
@RunWith(RobolectricTestRunner::class)
class LastNoteWidgetTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val notes = FakeNotesRepository(listOf(Note(id = 7, header = "Groceries", content = "Milk")))

    @After
    fun tearDown() = ServiceLocator.reset()

    /** The screen that a tap opens. */
    private fun tap(): Screen? {
        LastNoteWidget().onReceive(app, Intent(LastNoteWidget.ACTION_OPEN))
        repeat(200) { if (shadowOf(app).peekNextStartedActivity() == null) Thread.sleep(25) }
        return linkedScreen(shadowOf(app).nextStartedActivity?.data)
    }

    @Test
    fun aTap_opensTheLastNote() {
        ServiceLocator.setNotesRepository(notes)
        assertEquals(Screen.Note(7), tap())
    }

    /** That page says that it can't load (#1018). */
    @Test
    fun aTap_opensAllNotes_whenTheyCantBeRead() {
        ServiceLocator.setNotesRepository(object : NotesRepository by notes {
            override suspend fun getNotes(): List<Note> = throw SQLiteCantOpenDatabaseException()
        })
        assertEquals(Screen.Notes, tap())
    }
}
