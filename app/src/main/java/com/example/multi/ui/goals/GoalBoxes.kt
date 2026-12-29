package com.example.multi.ui.goals

// The boxes of Weekly Goals' sheets, whose drafts are kept until they're saved (#757).

/** The box of the sheet that adds a goal. */
const val NEW_GOAL_BOX = "goal:new"

/** The box of goal [id]'s sheet. */
fun goalBox(id: Long) = "goal:$id"

/** The goal sheet's fields: the goal's name, why it matters, and how many days a week it's for. */
const val GOAL_NAME = "name"
const val GOAL_DESCRIPTION = "description"
const val GOAL_FREQUENCY = "frequency"

/** The goal whose sheet [box] is, or null if it's another box. */
fun goalIdOf(box: String): Long? = box.takeIf { it.startsWith("goal:") }?.removePrefix("goal:")?.toLongOrNull()

/** The box that goal [goalId]'s description had until it joined the goal's sheet (#763). Its field was [BOX_TEXT]. */
fun descriptionBox(goalId: Long) = "goal-description:$goalId"

/** The goal whose description [box] was, or null if it's another box. */
fun descriptionGoalOf(box: String): Long? =
    box.takeIf { it.startsWith("goal-description:") }?.removePrefix("goal-description:")?.toLongOrNull()

/** The box of the sheet that adds a mindset. */
const val NEW_MINDSET_BOX = "mindset:new"

/**
 * The box of the sheet that changes the mindset that says [text]. Mindsets
 * are kept as a plain list of texts, without IDs that last, so their text is
 * what tells them apart.
 */
fun mindsetBox(text: String) = "mindset:edit:$text"

/** The text of the mindset whose sheet [box] is, or null if it's another box. */
fun mindsetTextOf(box: String): String? = box.takeIf { it.startsWith("mindset:edit:") }?.removePrefix("mindset:edit:")

/** Whether [box] is one of these, for something that is only on the phone. */
fun isGoalsBox(box: String): Boolean = listOf("goal:", "goal-description:", "mindset:").any(box::startsWith)

/** The one field of a mindset's box. */
const val BOX_TEXT = "text"
