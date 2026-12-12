package com.example.multi.di

import android.content.Context
import com.example.multi.ServiceRecordingForeground
import com.example.multi.data.AlarmEventReminders
import com.example.multi.data.AndroidAudioRecorder
import com.example.multi.data.AndroidSpeechToText
import com.example.multi.data.AudioFiles
import com.example.multi.data.AudioNotePreferences
import com.example.multi.data.AudioNoteRecorder
import com.example.multi.data.AudioPlayer
import com.example.multi.data.AudioRecorder
import com.example.multi.data.EventDatabase
import com.example.multi.data.EventReminders
import com.example.multi.data.EventsRepository
import com.example.multi.data.MediaAudioPlayer
import com.example.multi.data.NotesRepository
import com.example.multi.data.PrivateAudioFiles
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.SharedAudioNotePreferences
import com.example.multi.data.SharedWeeklyGoalsPreferences
import com.example.multi.data.SpeechToText
import com.example.multi.data.TasksRepository
import com.example.multi.data.WeeklyGoalsPreferences
import com.example.multi.data.WeeklyGoalsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Minimal dependency-injection container.
 *
 * The app is small enough that a hand-rolled service locator buys the main
 * benefit of a DI framework — a single wiring point and swappable
 * implementations in tests — without the Hilt/Dagger build cost. Overrides
 * (see [setNotesRepository], [setEventsRepository], [setEventReminders],
 * [setWeeklyGoalsRepository], [setWeeklyGoalsPreferences],
 * [setTasksRepository], [setSpeechToText], [setAudioFiles],
 * [setAudioRecorder] and [setAudioPlayer]) let instrumentation tests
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

    @Volatile
    private var audioFilesOverride: AudioFiles? = null

    @Volatile
    private var audioFilesInstance: AudioFiles? = null

    @Volatile
    private var audioRecorderOverride: AudioRecorder? = null

    @Volatile
    private var audioNoteRecorderInstance: AudioNoteRecorder? = null

    @Volatile
    private var audioPlayerOverride: (() -> AudioPlayer)? = null

    fun provideNotesRepository(context: Context): NotesRepository {
        notesRepositoryOverride?.let { return it }
        return notesRepositoryInstance ?: synchronized(this) {
            notesRepositoryInstance ?: createNotesRepository(context).also {
                notesRepositoryInstance = it
            }
        }
    }

    private fun createNotesRepository(context: Context): NotesRepository {
        return RoomNotesRepository(EventDatabase.getInstance(context.applicationContext), provideAudioFiles(context))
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

    /** Where audio notes keep their recordings: `files/audio/` in the app's private storage. */
    fun provideAudioFiles(context: Context): AudioFiles {
        audioFilesOverride?.let { return it }
        return audioFilesInstance ?: synchronized(this) {
            audioFilesInstance ?: PrivateAudioFiles(context.applicationContext).also { audioFilesInstance = it }
        }
    }

    /**
     * The audio note being recorded, one for the whole app, since recording
     * goes on when its screen closes (#737).
     */
    fun provideAudioNoteRecorder(context: Context): AudioNoteRecorder {
        return audioNoteRecorderInstance ?: synchronized(this) {
            audioNoteRecorderInstance ?: createAudioNoteRecorder(context.applicationContext).also {
                audioNoteRecorderInstance = it
            }
        }
    }

    private fun createAudioNoteRecorder(context: Context) = AudioNoteRecorder(
        recorder = audioRecorderOverride ?: AndroidAudioRecorder(context),
        speech = provideSpeechToText(context),
        files = provideAudioFiles(context),
        notes = provideNotesRepository(context),
        foreground = ServiceRecordingForeground(context),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    ).also { it.deleteLeftovers() }

    /** A player for one screen's recording. */
    fun provideAudioPlayer(): AudioPlayer = audioPlayerOverride?.invoke() ?: MediaAudioPlayer()

    fun provideAudioNotePreferences(context: Context): AudioNotePreferences =
        SharedAudioNotePreferences(context.applicationContext)

    /**
     * Test hook: force a specific repository implementation. Set [setAudioFiles]
     * with it: the notes list deletes the recordings that its notes don't keep.
     */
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

    /** Test hook: keep recordings somewhere else, for example in a test's own folder. */
    fun setAudioFiles(files: AudioFiles?) {
        audioFilesOverride = files
    }

    /** Test hook: record with [recorder] instead of the microphone, in an audio note recorder made again. */
    fun setAudioRecorder(recorder: AudioRecorder?) {
        audioRecorderOverride = recorder
        audioNoteRecorderInstance = null
    }

    /** Test hook: play recordings with players from [player] instead of Android's MediaPlayer. */
    fun setAudioPlayer(player: (() -> AudioPlayer)?) {
        audioPlayerOverride = player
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
        audioFilesOverride = null
        audioFilesInstance = null
        audioRecorderOverride = null
        audioNoteRecorderInstance = null
        audioPlayerOverride = null
    }
}
