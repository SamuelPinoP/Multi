package com.example.multi.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.Label
import com.example.multi.Note
import com.example.multi.Project
import com.example.multi.Task
import com.example.multi.TaskPriority
import com.example.multi.WeeklyGoal
import com.example.multi.completedDays
import com.example.multi.data.DraftStore
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.TasksRepository
import com.example.multi.data.WeeklyGoalsPreferences
import com.example.multi.data.WeeklyGoalsRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import com.example.multi.data.chats.ProjectChat
import com.example.multi.data.chats.ProjectChats
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.Reading
import com.example.multi.ui.goals.cardOrder
import com.example.multi.ui.goals.goalKey
import com.example.multi.ui.orElse
import com.example.multi.ui.planner.PLANNER_NOTES
import com.example.multi.ui.planner.plannerSuggestions
import com.example.multi.ui.tasks.STAT_DAYS
import com.example.multi.ui.tasks.TaskFamily
import com.example.multi.ui.tasks.TaskStat
import com.example.multi.ui.tasks.completedOn
import com.example.multi.ui.voice.VoiceTarget
import com.example.multi.ui.voice.VoiceWords
import com.example.multi.ui.voice.parseVoiceCommand
import com.example.multi.ui.voice.voiceWordsFor
import com.example.multi.util.EventDays
import com.example.multi.weekNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.Locale

/** The box the quick add line keeps its text in (see [DraftStore]). */
const val QUICK_ADD_BOX = "quick-add"

/** A weekly goal as Home shows it: the days [done] this week, out of the [target] days a week. */
data class GoalProgress(val id: Long, val name: String, val done: Int, val target: Int) {
    /** What TalkBack reads: "Run, 1 of 3 days done this week". */
    val description: String get() = "$name, $done of $target ${if (target == 1) "day" else "days"} done this week"
}

/**
 * The task the quick add line would add, as typed: the [title] and
 * [description], and the day and priority read in what is typed or picked
 * with its buttons. [dateNote] says why to check a day that was a guess.
 */
data class QuickAddUiState(
    val title: String = "",
    val description: String = "",
    val dueDate: LocalDate? = null,
    val dateNote: String? = null,
    val priority: TaskPriority = TaskPriority.NONE,
) {
    /** A task needs a title. */
    val canAdd: Boolean get() = title.isNotBlank()
}

/** What Home tells the person after the quick add line. */
sealed interface HomeMessage {
    /** [task] was added; Edit opens it. */
    data class Added(val task: Task) : HomeMessage

    data class Error(val text: String) : HomeMessage
}

/**
 * Immutable snapshot Home renders from (#760): the day, what to do now and
 * next, the tasks due today, overdue and done this week, the Focus list, this
 * week's goals and the quick add line. Each number has one more for each of the
 * last [STAT_DAYS] days, oldest first and today's last, which its bars show.
 *
 * @property band what to do now, the next event today and the planner's suggestion (#904).
 * @property dueToday the open tasks due today; [dueByDay] counts the tasks due on each day, done or not.
 * @property overdue the open tasks that are overdue; [overdueByDay] counts those that were at the end of each day.
 * @property doneThisWeek the tasks done in the last [STAT_DAYS] days; [doneByDay] counts those done on each.
 * @property focus the open tasks, the most pressing first, [FOCUS_LIMIT] at most: empty only when none is open.
 * @property loadFailed the tasks couldn't be read, which most of Home is made of.
 * @property isOnlyHere whether to say that the person's work is only on this phone (#902).
 */
data class HomeUiState(
    val today: LocalDate,
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val band: NowAndNext = NowAndNext(),
    val dueToday: Int = 0,
    val dueByDay: List<Int> = List(STAT_DAYS) { 0 },
    val overdue: Int = 0,
    val overdueByDay: List<Int> = List(STAT_DAYS) { 0 },
    val doneThisWeek: Int = 0,
    val doneByDay: List<Int> = List(STAT_DAYS) { 0 },
    val focus: List<Task> = emptyList(),
    val labels: List<Label> = emptyList(),
    val projects: List<Project> = emptyList(),
    val goals: List<GoalProgress> = emptyList(),
    val isOnlyHere: Boolean = false,
    val quickAdd: QuickAddUiState = QuickAddUiState(),
    val message: HomeMessage? = null,
    /** Every task in use, for what a row in [focus] says about its subtasks or the task it's part of. */
    val tasks: List<Task> = emptyList(),
) {
    val family = TaskFamily(tasks, projects)

    private val projectsByUuid: Map<String, Project> = projects.associateBy { it.uuid }

    /** [task]'s project, unless it's gone. */
    fun projectOf(task: Task): Project? = task.projectUuid?.let(projectsByUuid::get)

    /** [task]'s labels, by name, leaving out any that is gone. */
    fun labelsOf(task: Task): List<Label> = labels.filter { it.uuid in task.labelUuids }
}

/**
 * Home's line on the tasks, as AI Multi words it: "3 tasks due today and 1
 * overdue." Its [overdue] part stands out, between [before] and [after].
 */
data class TaskSummary(val before: String, val overdue: String = "", val after: String = "") {
    val text: String get() = before + overdue + after
}

fun taskSummary(dueToday: Int, overdue: Int): TaskSummary = when {
    dueToday == 0 && overdue == 0 -> TaskSummary("Nothing is due today.")
    dueToday == 0 -> TaskSummary("", "${tasks(overdue)} overdue", ".")
    overdue == 0 -> TaskSummary("${tasks(dueToday)} due today.")
    else -> TaskSummary("${tasks(dueToday)} due today and ", "$overdue overdue", ".")
}

private fun tasks(count: Int): String = if (count == 1) "1 task" else "$count tasks"

/** Ticks at the start of each minute by [clock]. */
internal fun everyMinute(clock: Clock): Flow<Unit> = flow {
    while (true) {
        delay(MINUTE_MS - clock.millis() % MINUTE_MS)
        emit(Unit)
    }
}

/**
 * Owns Home (#760): today at a glance and the quick add line. Everything
 * follows the events, tasks, notes, chats and goals as they change anywhere in
 * the app, and the day and what is now and next follow the clock while Home is
 * open. A slice that can't be read shows its empty value, instead of closing the
 * app.
 *
 * The quick add line reads a day in what is typed, as a spoken request is
 * read (#738); a day or priority picked with its buttons wins. What is typed
 * and picked is kept until the task is added (DESIGN.md's rule 2).
 *
 * To someone who isn't signed in to AI Multi, Home says that their work is only
 * on this phone (#902), until they put that away.
 *
 * @param chats the chats of the person's projects, or null for an app that AI Multi can't be connected to.
 * @param account the person's AI Multi account, or null in that app too.
 * @param isCardPutAway whether the person has put away what says that, and [keepCardPutAway] keeps that they have.
 * @param minutes ticks when the minute changes: tests tick it themselves.
 * @param words the words the quick add line reads days with, in the phone's language.
 */
class HomeViewModel(
    private val tasks: TasksRepository,
    events: EventsRepository,
    notes: NotesRepository,
    chats: ProjectChats?,
    goals: WeeklyGoalsRepository,
    private val goalsPreferences: WeeklyGoalsPreferences,
    private val drafts: DraftStore,
    account: AiMultiAccount?,
    isCardPutAway: Boolean,
    private val keepCardPutAway: () -> Unit,
    private val clock: Clock = Clock.systemDefaultZone(),
    minutes: Flow<Unit> = everyMinute(clock),
    private val words: () -> VoiceWords = { voiceWordsFor(Locale.getDefault()) },
    private val reading: Reading = Reading(),
) : ViewModel() {

    /** What the quick add line's buttons picked. They win over what is typed. */
    private data class Picks(
        /** Whether a day was picked: [date] then, or null for No date. */
        val datePicked: Boolean = false,
        val date: LocalDate? = null,
        val priority: TaskPriority = TaskPriority.NONE,
    )

    private class Library(val tasks: List<Task>?, val labels: List<Label>, val projects: List<Project>, val events: EventDays)

    /** What the planner's suggestions also come from. */
    private class News(val notes: List<Note>, val chats: List<ProjectChat>)

    private class QuickAddInput(val text: String, val picks: Picks)

    private val kept = drafts.draft(QUICK_ADD_BOX)
    private val text = MutableStateFlow(kept?.get(TEXT).orEmpty())
    private val picks = MutableStateFlow(
        Picks(
            datePicked = kept?.containsKey(DATE) == true,
            date = kept?.get(DATE)?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            priority = TaskPriority.entries.firstOrNull { it.name == kept?.get(PRIORITY) } ?: TaskPriority.NONE,
        ),
    )
    private val message = MutableStateFlow<HomeMessage?>(null)
    private val shown = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The words just added, which the keyboard can still send once the line is empty (#818). */
    private var justAdded: String? = null

    /**
     * The quick add line's text, apart from [uiState], so that the field shows
     * each key as it's typed.
     */
    val quickAddText: StateFlow<String> = text.asStateFlow()

    /** Now, and again at the start of each minute and each time Home shows. */
    private val now: Flow<ZonedDateTime> = merge(minutes, shown)
        .onStart { emit(Unit) }
        .map { ZonedDateTime.now(clock) }

    private val library = combine(
        reading.of { tasks.observeTasks() }.map { it.getOrNull() },
        reading.of { tasks.observeLabels() }.orElse(emptyList()),
        reading.of { tasks.observeProjects() }.orElse(emptyList()),
        reading.of { events.observeEvents().map(::EventDays) }.orElse(EventDays()),
        ::Library,
    )

    private val news = combine(
        reading.of { notes.observeLastEdited(PLANNER_NOTES) }.orElse(emptyList()),
        reading.of { chats?.observeChats() ?: flowOf(emptyList()) }.orElse(emptyList()),
        ::News,
    )

    /** Home without its quick add line and message, so that typing there doesn't count and sort every task again. */
    private val glance: Flow<HomeUiState> = combine(
        library,
        news,
        reading.of { goals.observeGoals() }.orElse(emptyList()),
        now,
    ) { library, news, goals, now -> homeState(library, news, goals, now) }

    private val isPutAway = MutableStateFlow(isCardPutAway)

    /**
     * Whether the person isn't signed in, which the phone knows in a moment. Home waits for it, so that the card that says
     * so comes with the others and doesn't push them down, but it doesn't wait long. When AI Multi ended the sign-in,
     * their work is there too.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val isSignedOut: Flow<Boolean> = account?.status?.transformLatest { status ->
        if (status == null) delay(LONGEST_LOOK_MS)
        emit(status == AccountStatus.SignedOut)
    } ?: flowOf(false)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val isOnlyHere: Flow<Boolean> = isPutAway.flatMapLatest { if (it) flowOf(false) else isSignedOut }

    val uiState: StateFlow<HomeUiState> =
        combine(glance, combine(text, picks, ::QuickAddInput), message, isOnlyHere) { glance, input, message, isOnlyHere ->
            glance.copy(quickAdd = quickAdd(input.text, input.picks, glance.today), message = message, isOnlyHere = isOnlyHere)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = LocalDate.now(clock).let { today ->
                HomeUiState(today = today, quickAdd = quickAdd(text.value, picks.value, today))
            },
        )

    /** Reads everything again, after the tasks couldn't be. */
    fun retry() = reading.again()

    /** Home is in front again: the day and the goals' order are read again. */
    fun shown() {
        shown.tryEmit(Unit)
    }

    /**
     * The quick add line's text is now [typed]. Returns false, changing
     * nothing, when it's the keyboard sending the words just added once more,
     * after the line was emptied (#818).
     */
    fun typeQuickAdd(typed: String): Boolean {
        if (text.value.isEmpty() && typed == justAdded) return false
        justAdded = null
        text.value = typed
        keep()
        return true
    }

    /** Picks the new task's due day, or no day when [date] is null: it wins over a day typed. */
    fun pickQuickAddDate(date: LocalDate?) {
        picks.update { it.copy(datePicked = true, date = date) }
        keep()
    }

    fun pickQuickAddPriority(priority: TaskPriority) {
        picks.update { it.copy(priority = priority) }
        keep()
    }

    /**
     * Adds the task the quick add line makes, and empties the line at once for
     * the next one. Returns false, adding nothing, when it has no title. When
     * the task can't be saved, the line gets back what was in it, unless
     * something new was typed or picked since.
     */
    fun addQuickTask(): Boolean {
        val typed = text.value
        val picked = picks.value
        val draft = quickAdd(typed, picked, LocalDate.now(clock))
        if (!draft.canAdd) return false
        val task = Task(
            title = draft.title.trim(),
            description = draft.description.trim(),
            priority = draft.priority,
            dueDate = draft.dueDate,
        )
        justAdded = typed
        text.value = ""
        picks.value = Picks()
        drafts.drop(QUICK_ADD_BOX)
        viewModelScope.launch {
            try {
                val id = tasks.insert(task)
                message.value = HomeMessage.Added(tasks.getTask(id) ?: task.copy(id = id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (text.value.isEmpty() && picks.value == Picks()) {
                    justAdded = null
                    text.value = typed
                    picks.value = picked
                    keep()
                }
                message.value = HomeMessage.Error("Couldn't add the task")
            }
        }
        return true
    }

    fun consumeMessage() {
        message.value = null
    }

    /** Not now: Home doesn't say again on this phone that the work is only here. The top bar and the menu go on saying it. */
    fun putCardAway() {
        isPutAway.value = true
        keepCardPutAway()
    }

    /** Keeps what is typed and picked in the quick add line, or nothing once it's empty. */
    private fun keep() {
        val picked = picks.value
        drafts.keep(
            QUICK_ADD_BOX,
            buildMap {
                text.value.takeIf { it.isNotEmpty() }?.let { put(TEXT, it) }
                if (picked.datePicked) put(DATE, picked.date?.toString().orEmpty())
                if (picked.priority != TaskPriority.NONE) put(PRIORITY, picked.priority.name)
            },
        )
    }

    private fun quickAdd(typed: String, picked: Picks, today: LocalDate): QuickAddUiState {
        val command = typed.takeIf { it.isNotBlank() }?.let { parseVoiceCommand(it, today, VoiceTarget.TASK, words()) }
        return QuickAddUiState(
            title = command?.title.orEmpty(),
            description = command?.description.orEmpty(),
            dueDate = if (picked.datePicked) picked.date else command?.date,
            dateNote = command?.dateNote.takeIf { !picked.datePicked },
            priority = picked.priority,
        )
    }

    private fun homeState(library: Library, news: News, goals: List<WeeklyGoal>, now: ZonedDateTime): HomeUiState {
        val today = now.toLocalDate()
        val zone = clock.zone
        val all = library.tasks.orEmpty()
        val focus = focusTasks(all)
        fun count(stat: TaskStat) = all.count { stat.counts(it, today, zone) }
        return HomeUiState(
            today = today,
            isLoading = false,
            loadFailed = library.tasks == null,
            band = nowAndNext(library.events.today(now), focus, plannerSuggestions(all, library.projects, news.notes, news.chats, now), now),
            dueToday = count(TaskStat.DUE_TODAY),
            dueByDay = dailyCounts(all.mapNotNull { it.dueDate }, today),
            overdue = count(TaskStat.OVERDUE),
            overdueByDay = overdueCounts(all, today, zone),
            doneThisWeek = count(TaskStat.DONE_THIS_WEEK),
            doneByDay = dailyCounts(all.filter { it.isDone }.mapNotNull { it.completedOn(zone) }, today),
            focus = focus,
            labels = library.labels,
            projects = library.projects,
            goals = goalProgress(goals, today),
            tasks = all,
        )
    }

    /**
     * This week's goals, in the order Weekly Goals shows them. A goal whose
     * week is over, which Weekly Goals hasn't started again yet, has no day
     * done this week.
     */
    private fun goalProgress(goals: List<WeeklyGoal>, today: LocalDate): List<GoalProgress> {
        val week = weekNumber(today)
        val byKey = goals.associateBy { goalKey(it.id) }
        return cardOrder(goalsPreferences.cardOrder(), mindsetKeys = emptyList(), goalKeys = byKey.keys.toList())
            .map(byKey::getValue)
            .map { goal ->
                GoalProgress(
                    id = goal.id,
                    name = goal.header,
                    done = if (goal.weekNumber == week) goal.completedDays.coerceAtMost(goal.frequency) else 0,
                    target = goal.frequency,
                )
            }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L
        private const val LONGEST_LOOK_MS = 1_000L
        private const val TEXT = "text"
        private const val DATE = "date"
        private const val PRIORITY = "priority"

        /** Factory so the screen can hand in what the [com.example.multi.di.ServiceLocator] provides. */
        fun factory(
            tasks: TasksRepository,
            events: EventsRepository,
            notes: NotesRepository,
            chats: ProjectChats?,
            goals: WeeklyGoalsRepository,
            goalsPreferences: WeeklyGoalsPreferences,
            drafts: DraftStore,
            account: AiMultiAccount?,
            isCardPutAway: () -> Boolean,
            keepCardPutAway: () -> Unit,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(HomeViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return HomeViewModel(
                        tasks, events, notes, chats, goals, goalsPreferences, drafts, account, isCardPutAway(), keepCardPutAway,
                        reading = ServiceLocator.reading,
                    ) as T
                }
            }
    }
}

private const val MINUTE_MS = 60_000L
