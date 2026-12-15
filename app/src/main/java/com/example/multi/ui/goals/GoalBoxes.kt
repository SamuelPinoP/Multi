package com.example.multi.ui.goals

// The boxes of Weekly Goals and the goals calendar, whose drafts are kept until they're saved (#757).

/** The box of the dialog that adds a goal, on Weekly Goals and on the goals calendar. */
const val NEW_GOAL_BOX = "goal:new"

/** The box of the dialog that changes goal [id]'s name and how often it's done. */
fun goalBox(id: Long) = "goal:$id"

/** The goal dialog's fields: the goal's name and how many times a week it's done. */
const val GOAL_NAME = "name"
const val GOAL_FREQUENCY = "frequency"

/** The goal dialog's fields, as its box keeps them. */
fun goalFields(name: String, frequency: Int?) = mapOf(GOAL_NAME to name, GOAL_FREQUENCY to frequency?.toString().orEmpty())

/** The goal whose dialog [box] is, or null if it's another box. */
fun goalIdOf(box: String): Long? = box.takeIf { it.startsWith("goal:") }?.removePrefix("goal:")?.toLongOrNull()

/** The box of goal [goalId]'s description. */
fun descriptionBox(goalId: Long) = "goal-description:$goalId"

/** The goal whose description [box] is, or null if it's another box. */
fun descriptionGoalOf(box: String): Long? =
    box.takeIf { it.startsWith("goal-description:") }?.removePrefix("goal-description:")?.toLongOrNull()

/** The box of the dialog that adds a mindset. */
const val NEW_MINDSET_BOX = "mindset:new"

/**
 * The box of the dialog that changes the mindset that says [text]. Mindsets
 * are kept as a plain list of texts, without IDs that last, so their text is
 * what tells them apart.
 */
fun mindsetBox(text: String) = "mindset:edit:$text"

/** The text of the mindset whose dialog [box] is, or null if it's another box. */
fun mindsetTextOf(box: String): String? = box.takeIf { it.startsWith("mindset:edit:") }?.removePrefix("mindset:edit:")
