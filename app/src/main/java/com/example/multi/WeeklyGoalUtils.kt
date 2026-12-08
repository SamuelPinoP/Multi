package com.example.multi

/**
 * Calculate how many completions exceed the weekly target.
 */
fun overageCount(completed: Int, target: Int): Int {
    return (completed - target).coerceAtLeast(0).coerceAtMost(20)
}

/**
 * True if any goal has fewer days done than its target, which is when the daily
 * reminder shows. It reads the days as saved, without starting a new week.
 */
fun hasIncompleteGoals(goals: List<WeeklyGoal>): Boolean =
    goals.any { it.completedDays < it.frequency }
