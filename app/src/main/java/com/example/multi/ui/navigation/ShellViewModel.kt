package com.example.multi.ui.navigation

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.ThemeChoice
import com.example.multi.ThemePreferences
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.TasksRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.account.LogOut
import com.example.multi.data.account.LogOutStep
import com.example.multi.data.account.heldDuring
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ProjectChats
import com.example.multi.data.sync.AiMultiSync
import com.example.multi.data.sync.SyncStatus
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.Reading
import com.example.multi.ui.account.AddNews
import com.example.multi.ui.account.Arrival
import com.example.multi.ui.account.ComingWork
import com.example.multi.ui.account.arrivalOf
import com.example.multi.ui.aibar.AiBarPlace
import com.example.multi.ui.aibar.AiBarPreferences
import com.example.multi.ui.calendar.CalendarPreferences
import com.example.multi.ui.orElse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Owns what the app's shell shows around every screen (#758): the theme,
 * which the account sheet and Settings change, what the menu lists and counts
 * (#901), where the AI bar waits on the pages (#759), which the bar and
 * Settings change, whether the calendar shows tasks (#761), which Settings
 * changes, who is signed in to AI Multi (#895), which the top bar and the
 * menu show, what signing in leads to (#908): the work on its way, and the
 * question about what is only on the phone, and the one that logging out asks
 * when something would be lost (#909).
 *
 * @param readTheme reads the person's [ThemeChoice], and [saveTheme] keeps a new one.
 * @param readAiBar reads where the person put the AI bar, and [saveAiBar] keeps a new place.
 * @param readCalendarTasks reads whether the calendar shows tasks, and [saveCalendarTasks] keeps a new choice.
 * @param readOpenProjects reads which projects the menu shows the pages of, by ID, and [saveOpenProjects] keeps them.
 * @param chats null in a build without AI Multi's address, which then has no project chats.
 * @param account null in that build too, as [sync] and [logOut] are.
 * @param reading the pages' too. What can't be read counts nothing here, and is back with the Try again of the page in front.
 */
class ShellViewModel(
    readTheme: () -> ThemeChoice,
    private val saveTheme: (ThemeChoice) -> Unit,
    notesRepository: NotesRepository,
    eventsRepository: EventsRepository,
    tasksRepository: TasksRepository,
    readAiBar: () -> AiBarPlace,
    private val saveAiBar: (AiBarPlace) -> Unit,
    readCalendarTasks: () -> Boolean,
    private val saveCalendarTasks: (Boolean) -> Unit,
    readOpenProjects: () -> Set<String>,
    private val saveOpenProjects: (Set<String>) -> Unit,
    chats: ProjectChats? = null,
    private val account: AiMultiAccount? = null,
    private val sync: AiMultiSync? = null,
    private val logOut: LogOut? = null,
    private val reading: Reading = Reading(),
) : ViewModel() {

    private val _theme = MutableStateFlow(readTheme())

    /** Light or dark, or as the phone is set. */
    val theme: StateFlow<ThemeChoice> = _theme.asStateFlow()

    private val trash: Flow<Int> =
        combine(
            orNone { notesRepository.observeTrash() },
            orNone { eventsRepository.observeTrash() },
            orNone { tasksRepository.observeTrash() },
        ) { trashes -> trashes.sumOf { it.size } }

    private val menuChats: Flow<MenuChats> =
        if (chats == null) {
            flowOf(MenuChats())
        } else {
            combine(
                chats.state,
                orNone { chats.observeChats() },
                reading.of { chats.observeProjectsWithChat() }.orElse(emptySet()),
            ) { state, all, projects ->
                MenuChats(
                    isOffered = state.availability != ChatAvailability.MISSING,
                    unread = if (state.isOn) all.associate { it.projectId to it.unread } else emptyMap(),
                    projects = projects,
                )
            }
        }

    /**
     * What the menu lists and counts. What can't be read counts nothing, instead of closing the app. The menu has Chats
     * unless this AI Multi has none: who isn't signed in finds there what they are.
     */
    val menu: StateFlow<MenuState> =
        combine(
            orNone { tasksRepository.observeTasks() }, orNone { tasksRepository.observeProjects() }, menuChats, trash, ::menuState,
        ).stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = MenuState(),
        )

    private fun <T> orNone(source: () -> Flow<List<T>>): Flow<List<T>> = reading.of(source).orElse(emptyList())

    private val _openProjects = MutableStateFlow(readOpenProjects())

    /** The projects whose pages the menu shows under them, by ID. */
    val openProjects: StateFlow<Set<String>> = _openProjects.asStateFlow()

    /** Shows the pages of the project [uuid] in the menu, or hides them. The ones that the menu doesn't list any more are forgotten. */
    fun showPagesOf(uuid: String, show: Boolean) {
        val listed = menu.value.projects.orEmpty().mapTo(HashSet()) { it.uuid }
        _openProjects.value = (if (show) _openProjects.value + uuid else _openProjects.value - uuid).intersect(listed)
        saveOpenProjects(_openProjects.value)
    }

    /** Whom the top bar shows as signed in, or null in a build without AI Multi's address. */
    val signedIn: StateFlow<WhoIsSignedIn>? =
        if (account == null || sync == null) {
            null
        } else {
            combine(account.status, reading.of { sync.accountId }.orElse(null)) { status, accountId ->
                when (status) {
                    null -> WhoIsSignedIn.Unknown
                    is AccountStatus.Connected -> WhoIsSignedIn.Person(status.name ?: status.email, accountId)
                    AccountStatus.SignedOut -> WhoIsSignedIn.Nobody
                    AccountStatus.Disconnected -> WhoIsSignedIn.SignedOutByAiMulti
                }
            }.heldDuring(logOut).stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = WhoIsSignedIn.Unknown,
            )
        }

    /** Whether to tell the person now that AI Multi ended their sign-in, until [signInEndTold]. */
    val signInEnded: StateFlow<Boolean> = account?.endToTell ?: MutableStateFlow(false)

    fun signInEndTold() {
        account?.endTold()
    }

    /** Whether the person closed the question without an answer, until [askAgain]. */
    private val isLater = MutableStateFlow(false)

    /** Whether the person has just added something to their account, until they have been told how that went. */
    private val isAdding = MutableStateFlow(false)

    /** What signing in leads to (#908). */
    val arrival: StateFlow<Arrival> =
        if (account == null || sync == null) {
            MutableStateFlow(Arrival())
        } else {
            combine(
                account.status,
                reading.of { sync.status }.orElse(SyncStatus()),
                reading.of { sync.accountId }.orElse(null),
                orNone { sync.apart },
                isAdding,
                ::arrivalOf,
            )
                .combine(isLater) { arrival, isLater ->
                    // Whoever signs in is asked about what is here then, whatever they did with the question before.
                    if (arrival.work != null) this.isLater.value = false
                    if (isLater) arrival.copy(question = null) else arrival
                }.heldDuring(logOut).stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                    initialValue = Arrival(),
                )
        }

    /** How the account's work comes, for the line under the top bar. */
    val comingWork: StateFlow<ComingWork?> = arrival.map { it.work }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = null,
    )

    /** How many items are only on this phone, which Settings lists (#908). */
    val apart: StateFlow<Int> = orNone { sync?.apart ?: flowOf(emptyList()) }.map { it.size }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = 0,
    )

    /** Tries again to get the account's work. */
    fun getWork() {
        sync?.onTryAgain()
    }

    /** The person adds what is only on the phone to their account: the item [uuid], or all of it. */
    fun addWork(uuid: String? = null) {
        isAdding.value = true
        sync?.onUpload(uuid)
    }

    /** The person leaves it out of their account. */
    fun leaveWorkOut() {
        sync?.onLeaveOut()
    }

    /** The person closed the question, which is no answer. */
    fun askLater() {
        isLater.value = true
    }

    /** The person left the app: it asks again when they're back. */
    fun askAgain() {
        isLater.value = false
    }

    /** The person has been told [news]. */
    fun told(news: AddNews) {
        isAdding.value = false
        if (news is AddNews.Added) sync?.onAddedTold()
    }

    /** How far logging out is, which the account sheet starts. */
    val logOutStep: StateFlow<LogOutStep> = logOut?.step ?: MutableStateFlow(LogOutStep.None)

    /** The person logs out, and loses what AI Multi doesn't have. */
    fun logOutAnyway() {
        logOut?.goOn()
    }

    fun stayLoggedIn() {
        logOut?.stay()
    }

    fun choose(theme: ThemeChoice) {
        _theme.value = theme
        saveTheme(theme)
    }

    private val _aiBar = MutableStateFlow(readAiBar())

    /** Where the AI bar waits on the pages: a bar, a ✦ button, or nowhere. */
    val aiBar: StateFlow<AiBarPlace> = _aiBar.asStateFlow()

    fun placeAiBar(place: AiBarPlace) {
        _aiBar.value = place
        saveAiBar(place)
    }

    private val _calendarTasks = MutableStateFlow(readCalendarTasks())

    /** Whether the calendar shows tasks on their due day. */
    val calendarTasks: StateFlow<Boolean> = _calendarTasks.asStateFlow()

    fun showCalendarTasks(show: Boolean) {
        _calendarTasks.value = show
        saveCalendarTasks(show)
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(ShellViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return ShellViewModel(
                        readTheme = { ThemePreferences.choice(appContext) },
                        saveTheme = { ThemePreferences.setChoice(appContext, it) },
                        notesRepository = ServiceLocator.provideNotesRepository(appContext),
                        eventsRepository = ServiceLocator.provideEventsRepository(appContext),
                        tasksRepository = ServiceLocator.provideTasksRepository(appContext),
                        readAiBar = { AiBarPreferences.place(appContext) },
                        saveAiBar = { AiBarPreferences.setPlace(appContext, it) },
                        readCalendarTasks = { CalendarPreferences.showsTasks(appContext) },
                        saveCalendarTasks = { CalendarPreferences.setShowsTasks(appContext, it) },
                        readOpenProjects = { MenuPreferences.openProjects(appContext) },
                        saveOpenProjects = { MenuPreferences.setOpenProjects(appContext, it) },
                        chats = ServiceLocator.provideProjectChats(appContext),
                        account = ServiceLocator.provideAiMultiAccount(appContext),
                        sync = ServiceLocator.provideAiMultiSync(appContext),
                        logOut = ServiceLocator.provideLogOut(appContext),
                        reading = ServiceLocator.reading,
                    ) as T
                }
            }
        }
    }
}
