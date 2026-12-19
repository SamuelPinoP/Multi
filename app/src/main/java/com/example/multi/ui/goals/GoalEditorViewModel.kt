package com.example.multi.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.multi.WeeklyGoal
import com.example.multi.data.DraftStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the goal sheet holds: the goal's name, why it matters, and how many days a week it's for. */
data class GoalForm(val name: String = "", val description: String = "", val frequency: Int = USUAL_FREQUENCY) {

    val canSave: Boolean get() = name.isNotBlank()

    /** The form as its box keeps it. */
    fun fields(): Map<String, String> =
        mapOf(GOAL_NAME to name, GOAL_DESCRIPTION to description, GOAL_FREQUENCY to "$frequency")

    /** This form with [changes] on top, as its box kept them. What can't be read stays as it is. */
    fun with(changes: Map<String, String>) = GoalForm(
        name = changes[GOAL_NAME] ?: name,
        description = changes[GOAL_DESCRIPTION] ?: description,
        frequency = changes[GOAL_FREQUENCY]?.toIntOrNull()?.takeIf { it in FREQUENCIES } ?: frequency,
    )

    companion object {
        /** How many days a week a goal can be for. */
        val FREQUENCIES = 1..7

        /** What a new goal starts with. */
        private const val USUAL_FREQUENCY = 3
    }
}

/** A sheet open over Weekly Goals: a goal's or a mindset's, or a new one's. */
sealed interface GoalsSheet {
    /** Goes up each time a sheet opens, so one that comes back is drawn anew. */
    val opening: Int
    val isNew: Boolean
    val canSave: Boolean

    /** The sheet's name among the boxes that keep what was typed in them. */
    val box: String

    /** What the person changed, field by field. */
    val changes: Map<String, String>

    /** This sheet with [changes] on top of what it shows, as its box kept them. */
    fun with(changes: Map<String, String>): GoalsSheet

    /** This sheet, as the [opening]th one to open. */
    fun openedAs(opening: Int): GoalsSheet
}

/**
 * A goal's sheet.
 *
 * @property goalId the goal it edits, or null for a new one.
 * @property start what it shows before the person changes anything, and [form] what it shows now.
 */
data class GoalSheet(
    val goalId: Long?,
    val start: GoalForm,
    val form: GoalForm = start,
    override val opening: Int = 0,
) : GoalsSheet {
    override val isNew: Boolean get() = goalId == null
    override val canSave: Boolean get() = form.canSave
    override val box: String get() = goalId?.let(::goalBox) ?: NEW_GOAL_BOX
    override val changes: Map<String, String>
        get() {
            val before = start.fields()
            return form.fields().filter { (name, value) -> before[name] != value }
        }

    override fun with(changes: Map<String, String>) = copy(form = form.with(changes))
    override fun openedAs(opening: Int) = copy(opening = opening)
}

/**
 * A mindset's sheet.
 *
 * @property mindsetId the mindset it edits, or null for a new one.
 * @property start the mindset's text before the person changes it, and [text] what it is now.
 */
data class MindsetSheet(
    val mindsetId: Long?,
    val start: String,
    val text: String = start,
    override val opening: Int = 0,
) : GoalsSheet {
    override val isNew: Boolean get() = mindsetId == null
    override val canSave: Boolean get() = text.isNotBlank()
    override val box: String get() = if (isNew) NEW_MINDSET_BOX else mindsetBox(start)
    override val changes: Map<String, String> get() = if (text == start) emptyMap() else mapOf(BOX_TEXT to text)

    override fun with(changes: Map<String, String>) = copy(text = changes[BOX_TEXT] ?: text)
    override fun openedAs(opening: Int) = copy(opening = opening)
}

/** Immutable snapshot Weekly Goals' sheets render from. */
data class GoalEditorUiState(
    val sheet: GoalsSheet? = null,
    /** The sheet whose text Discard just threw away, for the screen to offer Undo. */
    val discarded: GoalsSheet? = null,
)

/**
 * Owns the sheet over Weekly Goals (#763), which creates and edits goals and
 * mindsets. [WeeklyGoalsViewModel] saves what it [finish]es with.
 *
 * What is typed is kept in [drafts] at every change, and which sheet is open
 * too, so it comes back after the app closes or the phone restarts (#757).
 * Closing the sheet keeps it for the next time that sheet opens; only saving,
 * Discard and deleting the item drop it.
 *
 * @param screen the name in [drafts] of the page the sheet opens over, which
 *   keeps the sheet left open there: Weekly Goals, or Search (#765).
 */
class GoalEditorViewModel(private val drafts: DraftStore, private val screen: String = SCREEN) : ViewModel() {

    private val _uiState = MutableStateFlow(GoalEditorUiState())
    val uiState: StateFlow<GoalEditorUiState> = _uiState.asStateFlow()

    private var openings = 0

    /** Opens the sheet of a new goal, with what was typed in it before if it was closed without saving. */
    fun newGoal() = openWithDraft(GoalSheet(goalId = null, start = GoalForm()))

    /** Opens [card]'s sheet, with the changes typed before if it was closed without saving. */
    fun openGoal(card: WeeklyGoalsCard.GoalCard) = openGoal(card.goal, card.description)

    /** Opens [goal]'s sheet, with why it matters, its [description]. */
    fun openGoal(goal: WeeklyGoal, description: String) {
        moveOldDescription(goal.id)
        openWithDraft(GoalSheet(goal.id, start = GoalForm(goal.header, description, goal.frequency)))
    }

    /** Opens the sheet of a new mindset, with what was typed in it before if it was closed without saving. */
    fun newMindset() = openWithDraft(MindsetSheet(mindsetId = null, start = ""))

    /** Opens [mindset]'s sheet, with the changes typed before if it was closed without saving. */
    fun openMindset(mindset: Mindset) = openWithDraft(MindsetSheet(mindset.id, start = mindset.text))

    /** The goal whose sheet was open when the app closed, for a page that has no cards to [reopen] it from. */
    val goalLeftOpen: Long? get() = if (_uiState.value.sheet == null) drafts.openBox(screen)?.let(::goalIdOf) else null

    /** Opens the sheet that was open when the app closed, as it was, if what it edits is still among [cards]. */
    fun reopen(cards: List<WeeklyGoalsCard>) {
        if (_uiState.value.sheet != null) return
        val box = drafts.openBox(screen) ?: return
        val goalId = goalIdOf(box) ?: descriptionGoalOf(box)
        val text = mindsetTextOf(box)
        when {
            box == NEW_GOAL_BOX -> newGoal()
            box == NEW_MINDSET_BOX -> newMindset()
            else -> when (val card = cards.firstOrNull { it.isOf(goalId, text) }) {
                is WeeklyGoalsCard.GoalCard -> openGoal(card)
                is WeeklyGoalsCard.MindsetCard -> openMindset(card.mindset)
                null -> drafts.setOpenBox(screen, null)
            }
        }
    }

    private fun WeeklyGoalsCard.isOf(goalId: Long?, text: String?): Boolean = when (this) {
        is WeeklyGoalsCard.GoalCard -> goal.id == goalId
        is WeeklyGoalsCard.MindsetCard -> mindset.text == text
    }

    private fun openWithDraft(sheet: GoalsSheet) = open(sheet.with(drafts.draft(sheet.box).orEmpty()))

    private fun open(sheet: GoalsSheet) {
        _uiState.update { it.copy(sheet = sheet.openedAs(++openings)) }
        drafts.setOpenBox(screen, sheet.box)
        keep(sheet)
    }

    private fun keep(sheet: GoalsSheet) = drafts.keep(sheet.box, sheet.changes)

    /**
     * [changed] is the open sheet with something typed or picked in it. What it
     * still sends once it has closed, such as the keyboard letting go of the
     * word being typed, changes nothing (#818).
     */
    fun change(changed: GoalsSheet) {
        val sheet = _uiState.value.sheet ?: return
        if (changed.opening != sheet.opening || changed == sheet) return
        _uiState.update { it.copy(sheet = changed) }
        keep(changed)
    }

    /** Closes the sheet with ×, Back or a swipe. What was typed stays for when it opens again. */
    fun close() {
        takeSheet()
    }

    /** Closes the sheet and throws away what was typed in it, with Undo when that was anything. */
    fun discard() {
        val sheet = finish() ?: return
        if (sheet.changes.isNotEmpty()) _uiState.update { it.copy(discarded = sheet) }
    }

    /** Brings back what Discard threw away: the [discarded] sheet opens again, or its text waits if another is open. */
    fun undoDiscard(discarded: GoalsSheet) = if (_uiState.value.sheet == null) open(discarded) else keep(discarded)

    fun consumeDiscarded() = _uiState.update { it.copy(discarded = null) }

    /** Closes the sheet for good, to save it or to delete what it edits: what was typed in it isn't kept. */
    fun finish(): GoalsSheet? = takeSheet()?.also { drafts.drop(it.box) }

    /** Takes the open sheet off the screen. */
    private fun takeSheet(): GoalsSheet? {
        val sheet = _uiState.value.sheet ?: return null
        _uiState.update { it.copy(sheet = null) }
        drafts.setOpenBox(screen, null)
        return sheet
    }

    /** What was typed in the box that goal [goalId]'s description had before #763 moves to the goal's own box. */
    private fun moveOldDescription(goalId: Long) {
        val old = descriptionBox(goalId)
        val text = drafts.draft(old)?.get(BOX_TEXT) ?: return
        drafts.keep(goalBox(goalId), mapOf(GOAL_DESCRIPTION to text) + drafts.draft(goalBox(goalId)).orEmpty())
        drafts.drop(old)
    }

    companion object {
        /** Weekly Goals' name in [DraftStore], which keeps the sheet open on each screen. */
        const val SCREEN = "goals"

        /** Factory so the screen can hand in the store from the [com.example.multi.di.ServiceLocator]. */
        fun factory(drafts: DraftStore, screen: String = SCREEN): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(GoalEditorViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return GoalEditorViewModel(drafts, screen) as T
                }
            }
    }
}
