package com.example.multi.di

import android.content.Context
import android.text.format.DateFormat
import androidx.core.net.toUri
import com.example.multi.BuildConfig
import com.example.multi.ChatNotifier
import com.example.multi.ChatSendService
import com.example.multi.ServiceRecordingForeground
import com.example.multi.SyncSendService
import com.example.multi.data.AlarmEventReminders
import com.example.multi.data.AndroidAudioRecorder
import com.example.multi.data.AndroidRecordingListener
import com.example.multi.data.AndroidSpeechToText
import com.example.multi.data.AudioNotePreferences
import com.example.multi.data.AudioNoteRecorder
import com.example.multi.data.AudioPlayer
import com.example.multi.data.AudioRecorder
import com.example.multi.data.DraftStore
import com.example.multi.data.DueReminders
import com.example.multi.data.EventDatabase
import com.example.multi.data.EventReminders
import com.example.multi.data.EventsRepository
import com.example.multi.data.MediaAudioPlayer
import com.example.multi.data.NotesRepository
import com.example.multi.data.RecordedWords
import com.example.multi.data.RecordingListener
import com.example.multi.data.RoomEventsRepository
import com.example.multi.data.RoomNotesRepository
import com.example.multi.data.RoomTasksRepository
import com.example.multi.data.RoomWeeklyGoalsRepository
import com.example.multi.data.SharedAudioNotePreferences
import com.example.multi.data.SharedDraftStore
import com.example.multi.data.SharedWeeklyGoalsPreferences
import com.example.multi.data.SpeechToText
import com.example.multi.data.TasksRepository
import com.example.multi.data.WeeklyGoalsPreferences
import com.example.multi.data.WeeklyGoalsRepository
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.AiMultiLogOut
import com.example.multi.data.account.AuthServer
import com.example.multi.data.account.CredentialManagerGoogleAccounts
import com.example.multi.data.account.EncryptedAccountStore
import com.example.multi.data.account.GoogleAccounts
import com.example.multi.data.account.KeystoreTokenCipher
import com.example.multi.data.account.LogOut
import com.example.multi.data.account.OAuthAiMultiAccount
import com.example.multi.data.assistant.AiMultiAssistant
import com.example.multi.data.assistant.Assistant
import com.example.multi.data.assistant.AssistantServer
import com.example.multi.data.attachments.AiMultiFiles
import com.example.multi.data.attachments.AttachedFiles
import com.example.multi.data.attachments.AttachmentServer
import com.example.multi.data.attachments.AttachmentsRepository
import com.example.multi.data.attachments.ContentPickedFiles
import com.example.multi.data.attachments.PrivateAttachedFiles
import com.example.multi.data.attachments.RoomAiMultiFiles
import com.example.multi.data.attachments.RoomAttachmentsRepository
import com.example.multi.data.attachments.ScheduledFileJobs
import com.example.multi.data.attachments.SmallPreviews
import com.example.multi.data.attachments.isOnUnmeteredConnection
import com.example.multi.data.chats.ChatFiles
import com.example.multi.data.chats.ChatServer
import com.example.multi.data.chats.ProjectChats
import com.example.multi.data.chats.RoomProjectChats
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.ApartWork
import com.example.multi.data.sync.ChangeBundles
import com.example.multi.data.sync.FirebasePushMessages
import com.example.multi.data.sync.RoomAiMultiSync
import com.example.multi.data.sync.RoomApartWork
import com.example.multi.data.sync.SyncServer
import com.example.multi.data.sync.SyncedWork
import com.example.multi.ui.Reading
import com.example.multi.util.forgetUse
import com.example.multi.util.isOnline
import com.example.multi.util.timeOfDay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex

/**
 * Minimal dependency-injection container.
 *
 * The app is small enough that a hand-rolled service locator buys the main
 * benefit of a DI framework — a single wiring point and swappable
 * implementations in tests — without the Hilt/Dagger build cost. Overrides
 * (see [setNotesRepository], [setEventsRepository], [setEventReminders],
 * [setWeeklyGoalsRepository], [setWeeklyGoalsPreferences],
 * [setTasksRepository], [setSpeechToText], [setAttachedFiles],
 * [setAttachmentsRepository], [setAudioRecorder], [setAudioPlayer],
 * [setAiMultiAccount], [setGoogleAccounts],
 * [setAiMultiSync], [setAiMultiFiles], [setAssistant], [setProjectChats],
 * [setLogOut] and [setDraftStore]) let instrumentation tests substitute fakes.
 */
object ServiceLocator {

    /** What the pages and the shell read the phone's database with: one for the app, so that Try again reads all of it. */
    val reading = Reading()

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
    private var attachedFilesOverride: AttachedFiles? = null

    @Volatile
    private var attachedFilesInstance: AttachedFiles? = null

    @Volatile
    private var attachmentsRepositoryOverride: AttachmentsRepository? = null

    @Volatile
    private var attachmentsRepositoryInstance: AttachmentsRepository? = null

    @Volatile
    private var audioRecorderOverride: AudioRecorder? = null

    @Volatile
    private var audioNoteRecorderInstance: AudioNoteRecorder? = null

    @Volatile
    private var audioPlayerOverride: (() -> AudioPlayer)? = null

    @Volatile
    private var recordingListenerOverride: RecordingListener? = null

    @Volatile
    private var recordedWordsInstance: RecordedWords? = null

    @Volatile
    private var aiMultiAccountOverride: AiMultiAccount? = null

    @Volatile
    private var aiMultiAccountInstance: AiMultiAccount? = null

    @Volatile
    private var googleAccountsOverride: GoogleAccounts? = null

    @Volatile
    private var aiMultiSyncOverride: AiMultiSync? = null

    @Volatile
    private var apartWorkOverride: ApartWork? = null

    @Volatile
    private var aiMultiSyncInstance: AiMultiSync? = null

    @Volatile
    private var aiMultiFilesOverride: AiMultiFiles? = null

    @Volatile
    private var aiMultiFilesInstance: AiMultiFiles? = null

    /** What sync and the files on tasks and notes hold in turn, so neither undoes what the other just did on AI Multi. */
    private val aiMultiChanges = Mutex()

    @Volatile
    private var assistantOverride: Assistant? = null

    @Volatile
    private var assistantInstance: Assistant? = null

    @Volatile
    private var projectChatsOverride: ProjectChats? = null

    @Volatile
    private var projectChatsInstance: ProjectChats? = null

    @Volatile
    private var logOutOverride: LogOut? = null

    @Volatile
    private var logOutInstance: LogOut? = null

    @Volatile
    private var draftStoreOverride: DraftStore? = null

    @Volatile
    private var draftStoreInstance: DraftStore? = null

    fun provideNotesRepository(context: Context): NotesRepository {
        notesRepositoryOverride?.let { return it }
        return notesRepositoryInstance ?: synchronized(this) {
            notesRepositoryInstance ?: createNotesRepository(context).also {
                notesRepositoryInstance = it
            }
        }
    }

    private fun createNotesRepository(context: Context): NotesRepository {
        val app = context.applicationContext
        return RoomNotesRepository(
            EventDatabase.getInstance(app), provideAttachedFiles(app),
            timeOf = { timeOfDay(it, is24Hour = DateFormat.is24HourFormat(app)) },
        )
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

    /** What sets the events' reminders again after the phone restarted (#1018). */
    fun provideDueReminders(context: Context): DueReminders =
        DueReminders(context.applicationContext, provideEventsRepository(context), provideEventReminders(context))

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
                EventDatabase.getInstance(context.applicationContext), provideAttachedFiles(context),
            ).also { tasksRepositoryInstance = it }
        }
    }

    /** Android's speech recognition, one per screen that listens, since each stops only its own. */
    fun provideSpeechToText(context: Context): SpeechToText =
        speechToTextOverride ?: AndroidSpeechToText(context.applicationContext)

    /**
     * Where the files attached to tasks and notes are (#864), voice notes' recordings among them (#907):
     * `files/attachments/` in the app's private storage.
     */
    fun provideAttachedFiles(context: Context): AttachedFiles {
        attachedFilesOverride?.let { return it }
        return attachedFilesInstance ?: synchronized(this) {
            attachedFilesInstance ?: PrivateAttachedFiles(context.applicationContext).also { attachedFilesInstance = it }
        }
    }

    /** The files on tasks and notes for their pages (#865), one for the whole app: a file goes on being added when its page closes. */
    fun provideAttachmentsRepository(context: Context): AttachmentsRepository {
        attachmentsRepositoryOverride?.let { return it }
        return attachmentsRepositoryInstance ?: synchronized(this) {
            attachmentsRepositoryInstance ?: createAttachmentsRepository(context.applicationContext).also {
                attachmentsRepositoryInstance = it
            }
        }
    }

    private fun createAttachmentsRepository(context: Context) = RoomAttachmentsRepository(
        database = EventDatabase.getInstance(context),
        files = provideAttachedFiles(context),
        picked = ContentPickedFiles(context),
        previews = SmallPreviews(),
        sync = provideAiMultiFiles(context),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    /**
     * The voice note being recorded, one for the whole app, since recording
     * goes on when its screen closes (#737). The first time, it also finishes
     * the recordings that the last run of the app left unfinished.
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
        files = provideAttachedFiles(context),
        notes = provideNotesRepository(context),
        preferences = provideAudioNotePreferences(context),
        foreground = ServiceRecordingForeground(context),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        onFinished = { provideAiMultiFiles(context)?.onChanged() },
    ).also { it.finishLeftovers() }

    /** What has this phone write the words of recordings that have none (#907), one for the whole app, since it goes on when the note closes. */
    fun provideRecordedWords(context: Context): RecordedWords {
        return recordedWordsInstance ?: synchronized(this) {
            recordedWordsInstance ?: createRecordedWords(context.applicationContext).also { recordedWordsInstance = it }
        }
    }

    private fun createRecordedWords(context: Context) = RecordedWords(
        listener = recordingListenerOverride ?: AndroidRecordingListener(context),
        notes = provideNotesRepository(context),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        check = { provideAiMultiSync(context)?.sync() },
        onWritten = { provideAiMultiFiles(context)?.onChanged() },
    )

    /** A player for one of a note's recordings. */
    fun provideAudioPlayer(): AudioPlayer = audioPlayerOverride?.invoke() ?: MediaAudioPlayer()

    fun provideAudioNotePreferences(context: Context): AudioNotePreferences =
        SharedAudioNotePreferences(context.applicationContext)

    /**
     * The person's AI Multi account (#740), one for the whole app, since its refresh token works once.
     * Null in a build without AI Multi's address, which then doesn't offer to sign in.
     */
    fun provideAiMultiAccount(context: Context): AiMultiAccount? {
        aiMultiAccountOverride?.let { return it }
        if (BuildConfig.AI_MULTI_URL.isEmpty()) return null
        return aiMultiAccountInstance ?: synchronized(this) {
            aiMultiAccountInstance ?: createAiMultiAccount(context.applicationContext).also { aiMultiAccountInstance = it }
        }
    }

    private fun createAiMultiAccount(context: Context) = OAuthAiMultiAccount(
        server = AuthServer(BuildConfig.AI_MULTI_URL),
        store = EncryptedAccountStore(context, KeystoreTokenCipher()),
        // The scheme that AndroidManifest.xml gives AppAuth's RedirectUriReceiverActivity.
        redirectUri = "${context.packageName}:/oauth2redirect".toUri(),
        onOtherAccount = {
            provideProjectChats(context)?.forgetAccount()
            provideAssistant(context)?.forgetAccount()
        },
    )

    /** Google's list of the phone's accounts, to sign in to AI Multi with one (#850). */
    fun provideGoogleAccounts(context: Context): GoogleAccounts =
        googleAccountsOverride ?: CredentialManagerGoogleAccounts(context.applicationContext)

    /**
     * Sync with AI Multi (#741), one for the whole app, since it goes on when the person leaves the app.
     * Null in a build without AI Multi's address.
     */
    fun provideAiMultiSync(context: Context): AiMultiSync? {
        aiMultiSyncOverride?.let { return it }
        val account = provideAiMultiAccount(context) ?: return null
        return aiMultiSyncInstance ?: synchronized(this) {
            aiMultiSyncInstance ?: createAiMultiSync(context.applicationContext, account).also { aiMultiSyncInstance = it }
        }
    }

    private fun createAiMultiSync(context: Context, account: AiMultiAccount): AiMultiSync {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        return RoomAiMultiSync(
            database = EventDatabase.getInstance(context),
            account = account,
            server = SyncServer(BuildConfig.AI_MULTI_URL, isOnline = context::isOnline),
            messages = FirebasePushMessages(context),
            reminders = provideEventReminders(context),
            files = checkNotNull(provideAiMultiFiles(context)),
            bundles = ChangeBundles(scope),
            outbox = SyncSendService.Outbox(context),
            lock = aiMultiChanges,
            scope = scope,
        )
    }

    /** What is on the phone but not in the account (#908), to read and to delete. */
    fun provideApartWork(context: Context): ApartWork =
        apartWorkOverride ?: RoomApartWork(
            EventDatabase.getInstance(context), provideAttachedFiles(context), provideEventReminders(context),
        )

    /**
     * Keeps the files on tasks and notes in step with AI Multi (#864), one for the whole app, since it goes on when the
     * person leaves the app. Null in a build without AI Multi's address.
     */
    fun provideAiMultiFiles(context: Context): AiMultiFiles? {
        aiMultiFilesOverride?.let { return it }
        val account = provideAiMultiAccount(context) ?: return null
        return aiMultiFilesInstance ?: synchronized(this) {
            aiMultiFilesInstance ?: createAiMultiFiles(context.applicationContext, account).also { aiMultiFilesInstance = it }
        }
    }

    private fun createAiMultiFiles(context: Context, account: AiMultiAccount): AiMultiFiles = RoomAiMultiFiles(
        database = EventDatabase.getInstance(context),
        files = provideAttachedFiles(context),
        account = account,
        server = AttachmentServer(BuildConfig.AI_MULTI_URL),
        jobs = ScheduledFileJobs(context),
        changes = aiMultiChanges,
        isUnmetered = context::isOnUnmeteredConnection,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    )

    /**
     * The chat with AI Multi's assistant (#766), one for the whole app: the AI bar and the AI page show the same one.
     * Null in a build without AI Multi's address.
     */
    fun provideAssistant(context: Context): Assistant? {
        assistantOverride?.let { return it }
        val account = provideAiMultiAccount(context) ?: return null
        val sync = provideAiMultiSync(context) ?: return null
        return assistantInstance ?: synchronized(this) {
            assistantInstance ?: AiMultiAssistant(
                account = account,
                server = AssistantServer(BuildConfig.AI_MULTI_URL),
                sync = sync,
                store = SharedDraftStore(context.applicationContext, name = "ai_multi_chat"),
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            ).also { assistantInstance = it }
        }
    }

    /**
     * The chats of the person's projects on AI Multi (#858), one for the whole app, since a message goes on to AI Multi
     * when its screen closes. Null in a build without AI Multi's address.
     */
    fun provideProjectChats(context: Context): ProjectChats? {
        projectChatsOverride?.let { return it }
        val account = provideAiMultiAccount(context) ?: return null
        val drafts = provideDraftStore(context)
        return projectChatsInstance ?: synchronized(this) {
            projectChatsInstance ?: RoomProjectChats(
                database = EventDatabase.getInstance(context.applicationContext),
                account = account,
                server = ChatServer(BuildConfig.AI_MULTI_URL, isOnline = context.applicationContext::isOnline),
                drafts = drafts,
                notifications = ChatNotifier(context.applicationContext),
                outbox = ChatSendService.Outbox(context.applicationContext),
                files = ChatFiles(context.applicationContext),
                picked = ContentPickedFiles(context.applicationContext),
                cloud = AttachmentServer(BuildConfig.AI_MULTI_URL),
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            ).also { projectChatsInstance = it }
        }
    }

    /**
     * Logging out of AI Multi (#909), one for the whole app, since it goes on when its sheet closes. Null in a build without
     * AI Multi's address.
     */
    fun provideLogOut(context: Context): LogOut? {
        logOutOverride?.let { return it }
        val account = provideAiMultiAccount(context) ?: return null
        return logOutInstance ?: synchronized(this) {
            logOutInstance ?: createLogOut(context.applicationContext, account).also { logOutInstance = it }
        }
    }

    private fun createLogOut(context: Context, account: AiMultiAccount): LogOut = AiMultiLogOut(
        account = account,
        googleAccounts = provideGoogleAccounts(context),
        sync = checkNotNull(provideAiMultiSync(context)),
        files = checkNotNull(provideAiMultiFiles(context)),
        chats = checkNotNull(provideProjectChats(context)),
        assistant = checkNotNull(provideAssistant(context)),
        work = SyncedWork(EventDatabase.getInstance(context), provideAttachedFiles(context), provideEventReminders(context)),
        lock = aiMultiChanges,
        forgetUse = { forgetUse(context, provideDraftStore(context)) },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    )

    /** What is typed in the boxes that don't save as you type (#757): one for the app, so it drops old drafts once. */
    fun provideDraftStore(context: Context): DraftStore {
        draftStoreOverride?.let { return it }
        return draftStoreInstance ?: synchronized(this) {
            draftStoreInstance ?: SharedDraftStore(context.applicationContext).also { draftStoreInstance = it }
        }
    }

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

    /** Test hook: keep attached files somewhere else, for example in a test's own folder. */
    fun setAttachedFiles(files: AttachedFiles?) {
        attachedFilesOverride = files
    }

    /** Test hook: force a specific repository implementation. */
    fun setAttachmentsRepository(repository: AttachmentsRepository?) {
        attachmentsRepositoryOverride = repository
    }

    /** Test hook: record with [recorder] instead of the microphone, in a voice note recorder made again. */
    fun setAudioRecorder(recorder: AudioRecorder?) {
        audioRecorderOverride = recorder
        audioNoteRecorderInstance = null
    }

    /** Test hook: have recordings listened to by [listener] instead of Android's speech recognition. */
    fun setRecordingListener(listener: RecordingListener?) {
        recordingListenerOverride = listener
        recordedWordsInstance = null
    }

    /** Test hook: play recordings with players from [player] instead of Android's MediaPlayer. */
    fun setAudioPlayer(player: (() -> AudioPlayer)?) {
        audioPlayerOverride = player
    }

    /**
     * Test hook: replace the AI Multi account, for example with a fake. What was
     * made with the one before, such as the chats, is made again with this one.
     */
    fun setAiMultiAccount(account: AiMultiAccount?) {
        aiMultiAccountOverride = account
        aiMultiSyncInstance = null
        aiMultiFilesInstance = null
        attachmentsRepositoryInstance = null
        assistantInstance = null
        projectChatsInstance = null
        logOutInstance = null
    }

    /** Test hook: replace Google's list of accounts, which a test can't tap, for example with a fake. */
    fun setGoogleAccounts(accounts: GoogleAccounts?) {
        googleAccountsOverride = accounts
    }

    /** Test hook: replace sync with AI Multi, for example with a fake. */
    fun setAiMultiSync(sync: AiMultiSync?) {
        aiMultiSyncOverride = sync
    }

    /** Test hook: replace what is only on the phone, for example with a fake. */
    fun setApartWork(work: ApartWork?) {
        apartWorkOverride = work
    }

    /** Test hook: replace how files keep in step with AI Multi, for example with a fake. */
    fun setAiMultiFiles(files: AiMultiFiles?) {
        aiMultiFilesOverride = files
    }

    /** Test hook: replace AI Multi's assistant, for example with a fake. */
    fun setAssistant(assistant: Assistant?) {
        assistantOverride = assistant
    }

    /** Test hook: replace the chats of the person's projects, for example with a fake. */
    fun setProjectChats(chats: ProjectChats?) {
        projectChatsOverride = chats
    }

    /** Test hook: replace logging out, for example with a fake. */
    fun setLogOut(logOut: LogOut?) {
        logOutOverride = logOut
    }

    /** Test hook: keep drafts somewhere else, for example in a test's own file. */
    fun setDraftStore(store: DraftStore?) {
        draftStoreOverride = store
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
        attachedFilesOverride = null
        attachedFilesInstance = null
        attachmentsRepositoryOverride = null
        attachmentsRepositoryInstance = null
        audioRecorderOverride = null
        audioNoteRecorderInstance = null
        recordingListenerOverride = null
        recordedWordsInstance = null
        audioPlayerOverride = null
        aiMultiAccountOverride = null
        aiMultiAccountInstance = null
        googleAccountsOverride = null
        aiMultiSyncOverride = null
        apartWorkOverride = null
        aiMultiSyncInstance = null
        aiMultiFilesOverride = null
        aiMultiFilesInstance = null
        assistantOverride = null
        assistantInstance = null
        projectChatsOverride = null
        projectChatsInstance = null
        logOutOverride = null
        logOutInstance = null
        draftStoreOverride = null
        draftStoreInstance = null
    }
}
