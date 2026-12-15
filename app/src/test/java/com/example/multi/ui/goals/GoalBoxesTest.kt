package com.example.multi.ui.goals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The boxes of Weekly Goals and the goals calendar say what they edit, and no box is taken for another (#757). */
class GoalBoxesTest {

    @Test
    fun eachBox_givesBackWhatItEdits_andNothingForTheOthers() {
        assertEquals(7L, goalIdOf(goalBox(7)))
        assertNull(goalIdOf(NEW_GOAL_BOX))
        assertNull(goalIdOf(descriptionBox(7)))

        assertEquals(7L, descriptionGoalOf(descriptionBox(7)))
        assertNull(descriptionGoalOf(goalBox(7)))

        assertEquals("Be kind: always", mindsetTextOf(mindsetBox("Be kind: always")))
        assertEquals("new", mindsetTextOf(mindsetBox("new")))
        assertNull(mindsetTextOf(NEW_MINDSET_BOX))
        assertNull(mindsetTextOf(goalBox(7)))
    }

    @Test
    fun theGoalDialogsFields_keepTheNameAndHowOften() {
        assertEquals(mapOf("name" to "Run", "frequency" to "3"), goalFields("Run", 3))
        assertEquals(mapOf("name" to "", "frequency" to ""), goalFields("", null))
    }
}
