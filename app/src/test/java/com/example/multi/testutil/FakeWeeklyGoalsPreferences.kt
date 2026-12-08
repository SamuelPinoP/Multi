package com.example.multi.testutil

import com.example.multi.data.WeeklyGoalsPreferences
import com.example.multi.startOfWeek
import java.time.LocalDate

/** In-memory [WeeklyGoalsPreferences] for unit tests. Its fields are what was saved. */
class FakeWeeklyGoalsPreferences(
    var mindsetTexts: List<String> = emptyList(),
    var mindsetsOpen: List<Boolean> = emptyList(),
    var savedOrder: List<String> = emptyList(),
    /** The Sunday of the week whose goals were all done, as the real preferences keep it. */
    var celebratedWeekStart: LocalDate? = null,
) : WeeklyGoalsPreferences {

    val descriptions = mutableMapOf<Long, String>()
    val descriptionsOpen = mutableMapOf<Long, Boolean>()

    override fun mindsets(): List<String> = mindsetTexts

    override fun mindsetsExpanded(): List<Boolean> = mindsetsOpen

    override fun saveMindsets(texts: List<String>, expanded: List<Boolean>) {
        mindsetTexts = texts
        mindsetsOpen = expanded
    }

    override fun goalDescription(goalId: Long): String = descriptions[goalId] ?: ""

    override fun setGoalDescription(goalId: Long, text: String) {
        descriptions[goalId] = text
    }

    override fun isGoalExpanded(goalId: Long): Boolean = descriptionsOpen[goalId] ?: false

    override fun setGoalExpanded(goalId: Long, expanded: Boolean) {
        descriptionsOpen[goalId] = expanded
    }

    override fun cardOrder(): List<String> = savedOrder

    override fun setCardOrder(keys: List<String>) {
        savedOrder = keys
    }

    override fun isWeekCelebrated(today: LocalDate): Boolean = celebratedWeekStart == startOfWeek(today)

    override fun celebrateWeek(today: LocalDate) {
        celebratedWeekStart = startOfWeek(today)
    }
}
