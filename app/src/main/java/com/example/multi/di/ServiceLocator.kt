package com.example.multi.di

import android.content.Context
import com.example.multi.data.AlarmEventReminders
import com.example.multi.data.EventDatabase
import com.example.multi.data.EventReminders
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository

/**
 * Minimal dependency-injection container.
 *
 * The app is small enough that a hand-rolled service locator buys the main
 * benefit of a DI framework — a single wiring point and swappable
 * implementations in tests — without the Hilt/Dagger build cost. Overrides
 * (see [setNotesRepository], [setEventsRepository] and [setEventReminders])
 * let instrumentation tests substitute fakes.
 */
object ServiceLocator {

    @Volatile
    private var notesRepositoryOverride: NotesRepository? = null

    @Volatile
    private var notesRepositoryInstance: NotesRepository? = null

    @Volatile
    private var eventsRepositoryOverride: EventsRepository? = null

    @Volatile
    private var eventsRepositoryInstance: EventsRepository? = null

    @Volatile
    private var eventRemindersOverride: EventReminders? = null

    fun provideNotesRepository(context: Context): NotesRepository {
        notesRepositoryOverride?.let { return it }
        return notesRepositoryInstance ?: synchronized(this) {
            notesRepositoryInstance ?: createNotesRepository(context).also {
                notesRepositoryInstance = it
            }
        }
    }

    private fun createNotesRepository(context: Context): NotesRepository {
        val db = EventDatabase.getInstance(context.applicationContext)
        return RoomNotesRepository(db.noteDao(), db.trashedNoteDao())
    }

    fun provideEventsRepository(context: Context): EventsRepository {
        eventsRepositoryOverride?.let { return it }
        return eventsRepositoryInstance ?: synchronized(this) {
            eventsRepositoryInstance ?: createEventsRepository(context).also {
                eventsRepositoryInstance = it
            }
        }
    }

    private fun createEventsRepository(context: Context): EventsRepository {
        val db = EventDatabase.getInstance(context.applicationContext)
        return RoomEventsRepository(db.eventDao(), db.trashedEventDao())
    }

    fun provideEventReminders(context: Context): EventReminders =
        eventRemindersOverride ?: AlarmEventReminders(context.applicationContext)

    /** Test hook: force a specific repository implementation. */
    fun setNotesRepository(repository: NotesRepository?) {
        notesRepositoryOverride = repository
    }

    /** Test hook: force a specific repository implementation. */
    fun setEventsRepository(repository: EventsRepository?) {
        eventsRepositoryOverride = repository
    }

    /** Test hook: replace the AlarmManager reminders, for example with a fake. */
    fun setEventReminders(reminders: EventReminders?) {
        eventRemindersOverride = reminders
    }

    /** Test hook: drop cached singletons so each test starts clean. */
    fun reset() {
        notesRepositoryOverride = null
        notesRepositoryInstance = null
        eventsRepositoryOverride = null
        eventsRepositoryInstance = null
        eventRemindersOverride = null
    }
}
