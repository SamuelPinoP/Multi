package com.example.multi.data

import android.content.Context
import androidx.core.content.edit
import com.example.multi.util.GoalCelebrationPrefs
import com.example.multi.util.MindsetPrefs
import java.time.LocalDate

/**
 * What the Weekly Goals screen keeps in SharedPreferences rather than Room: the
 * mindset cards, each goal's description, the order of the cards and the week
 * whose goals were all done. An interface, so the ViewModel can be tested with
 * a fake instead of a device.
 */
interface WeeklyGoalsPreferences {

    /** The mindset cards' texts, in order. */
    fun mindsets(): List<String>

    /** Whether each mindset card is open, in the same order as [mindsets]. May be shorter. */
    fun mindsetsExpanded(): List<Boolean>

    /** Saves every mindset card's text and whether it is open. */
    fun saveMindsets(texts: List<String>, expanded: List<Boolean>)

    /** Goal [goalId]'s description, or "" if it has none. */
    fun goalDescription(goalId: Long): String

    fun setGoalDescription(goalId: Long, text: String)

    /** Whether goal [goalId]'s description is open. */
    fun isGoalExpanded(goalId: Long): Boolean

    fun setGoalExpanded(goalId: Long, expanded: Boolean)

    /** The cards' keys in the order last saved (see `WeeklyGoalsCard.key`). */
    fun cardOrder(): List<String>

    fun setCardOrder(keys: List<String>)

    /** True if every goal was done in [today]'s week (Sunday to Saturday). */
    fun isWeekCelebrated(today: LocalDate): Boolean

    /** Remembers that every goal was done in [today]'s week. */
    fun celebrateWeek(today: LocalDate)
}

/**
 * [WeeklyGoalsPreferences] in the same SharedPreferences files and keys the
 * screen has always used, so nothing saved before is lost.
 */
class SharedWeeklyGoalsPreferences(private val context: Context) : WeeklyGoalsPreferences {

    private val goalNotes get() = context.getSharedPreferences(GOAL_NOTES_FILE, Context.MODE_PRIVATE)
    private val cardOrderPrefs get() = context.getSharedPreferences(CARD_ORDER_FILE, Context.MODE_PRIVATE)

    override fun mindsets(): List<String> = MindsetPrefs.getMindsets(context)

    override fun mindsetsExpanded(): List<Boolean> = MindsetPrefs.getExpandedStates(context)

    override fun saveMindsets(texts: List<String>, expanded: List<Boolean>) {
        MindsetPrefs.setMindsets(context, texts)
        MindsetPrefs.setExpandedStates(context, expanded)
    }

    override fun goalDescription(goalId: Long): String = goalNotes.getString("text_$goalId", "") ?: ""

    override fun setGoalDescription(goalId: Long, text: String) {
        goalNotes.edit { putString("text_$goalId", text) }
    }

    override fun isGoalExpanded(goalId: Long): Boolean = goalNotes.getBoolean("expanded_$goalId", false)

    override fun setGoalExpanded(goalId: Long, expanded: Boolean) {
        goalNotes.edit { putBoolean("expanded_$goalId", expanded) }
    }

    override fun cardOrder(): List<String> =
        cardOrderPrefs.getString(CARD_ORDER_KEY, "")?.split('|')?.filter { it.isNotBlank() } ?: emptyList()

    override fun setCardOrder(keys: List<String>) {
        cardOrderPrefs.edit { putString(CARD_ORDER_KEY, keys.joinToString("|")) }
    }

    override fun isWeekCelebrated(today: LocalDate): Boolean = GoalCelebrationPrefs.isActive(context, today)

    override fun celebrateWeek(today: LocalDate) {
        GoalCelebrationPrefs.activateForCurrentWeek(context, today)
    }

    private companion object {
        const val GOAL_NOTES_FILE = "goal_notes_prefs"
        const val CARD_ORDER_FILE = "dashboard_order_prefs"
        const val CARD_ORDER_KEY = "order"
    }
}
