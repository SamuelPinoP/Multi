package com.example.multi.di

import android.content.Context
import com.example.multi.data.AlarmEventReminders
import com.example.multi.data.AndroidSpeechToText
import com.example.multi.data.EventDatabase
import com.example.multi.data.EventReminders
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.SharedWeeklyGoalsPreferences
import com.example.multi.data.SpeechToText
import com.example.multi.data.TasksRepository
import com.example.multi.data.WeeklyGoalsPreferences
import com.example.multi.data.WeeklyGoalsRepository

/**
 * Minimal dependency-injection container.
 *
 * The app is small enough that a hand-rolled service locator buys the main
 * benefit of a DI framework — a single wiring point and swappable
 * implementations in tests — without the Hilt/Dagger build cost. Overrides
 * (see [setNotesRepository], [setEventsRepository], [setEventReminders],
 * [setWeeklyGoalsRepository], [setWeeklyGoalsPreferences],
 * [setTasksRepository] and [setSpeechToText]) let instrumentation tests
 * substitute fakes.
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

    @Volatile
    private var weeklyGoalsRepositoryOverride: WeeklyGoalsRepository? = null

    @Volatile
    private var weeklyGoalsRepositoryInstance: WeeklyGoalsRepository? = null

    @Volatile
    private var weeklyGoalsPreferencesOverride: WeeklyGoalsPreferences? = null

    @Volatile
    private var tasksRepositoryOverride: TasksRepository? = null

    @Volatile
    private var tasksRepositoryInstance: TasksRepository? = null

    @Volatile
    private var speechToTextOverride: SpeechToText? = null

    fun provideNotesRepository(context: Context): NotesRepository {
        notesRepositoryOverride?.let { return it }
        return notesRepositoryInstance ?: synchronized(this) {
            notesRepositoryInstance ?: createNotesRepository(context).also {
                notesRepositoryInstance = it
            }
        }
    }

    private fun createNotesRepository(context: Context): NotesRepository {
        return RoomNotesRepository(EventDatabase.getInstance(context.applicationContext))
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
        return RoomEventsRepository(EventDatabase.getInstance(context.applicationContext))
    }

    fun provideEventReminders(context: Context): EventReminders =
        eventRemindersOverride ?: AlarmEventReminders(context.applicationContext)

    fun provideWeeklyGoalsRepository(context: Context): WeeklyGoalsRepository {
        weeklyGoalsRepositoryOverride?.let { return it }
        return weeklyGoalsRepositoryInstance ?: synchronized(this) {
            weeklyGoalsRepositoryInstance ?: RoomWeeklyGoalsRepository(
                EventDatabase.getInstance(context.applicationContext)
            ).also { weeklyGoalsRepositoryInstance = it }
        }
    }

    fun provideWeeklyGoalsPreferences(context: Context): WeeklyGoalsPreferences =
        weeklyGoalsPreferencesOverride ?: SharedWeeklyGoalsPreferences(context.applicationContext)

    fun provideTasksRepository(context: Context): TasksRepository {
        tasksRepositoryOverride?.let { return it }
        return tasksRepositoryInstance ?: synchronized(this) {
            tasksRepositoryInstance ?: RoomTasksRepository(
                EventDatabase.getInstance(context.applicationContext)
            ).also { tasksRepositoryInstance = it }
        }
    }

    /** Android's speech recognition, one per screen that listens, since each stops only its own. */
    fun provideSpeechToText(context: Context): SpeechToText =
        speechToTextOverride ?: AndroidSpeechToText(context.applicationContext)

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

    /** Test hook: force a specific repository implementation. */
    fun setWeeklyGoalsRepository(repository: WeeklyGoalsRepository?) {
        weeklyGoalsRepositoryOverride = repository
    }

    /** Test hook: replace the SharedPreferences the Weekly Goals screen uses, for example with a fake. */
    fun setWeeklyGoalsPreferences(preferences: WeeklyGoalsPreferences?) {
        weeklyGoalsPreferencesOverride = preferences
    }

    /** Test hook: force a specific repository implementation. */
    fun setTasksRepository(repository: TasksRepository?) {
        tasksRepositoryOverride = repository
    }

    /** Test hook: replace Android's speech recognition, for example with a fake. */
    fun setSpeechToText(speechToText: SpeechToText?) {
        speechToTextOverride = speechToText
    }

    /** Test hook: drop cached singletons so each test starts clean. */
    fun reset() {
        notesRepositoryOverride = null
        notesRepositoryInstance = null
        eventsRepositoryOverride = null
        eventsRepositoryInstance = null
        eventRemindersOverride = null
        weeklyGoalsRepositoryOverride = null
        weeklyGoalsRepositoryInstance = null
        weeklyGoalsPreferencesOverride = null
        tasksRepositoryOverride = null
        tasksRepositoryInstance = null
        speechToTextOverride = null
    }
}
