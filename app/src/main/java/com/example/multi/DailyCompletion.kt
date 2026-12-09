package com.example.multi

data class DailyCompletion(
    val goalId: Long,
    val goalHeader: String,
    val completionDate: String, // ISO date string
    val weekStart: String,
    val weekEnd: String
)

// Extension functions

/** The row for this day, with the [uuid], [updatedAt] and [goalUuid] its repository gives it. */
fun DailyCompletion.toEntity(uuid: String, updatedAt: Long, goalUuid: String?) = DailyCompletionEntity(
    goalId = goalId,
    goalHeader = goalHeader,
    completionDate = completionDate,
    weekStart = weekStart,
    weekEnd = weekEnd,
    uuid = uuid,
    updatedAt = updatedAt,
    goalUuid = goalUuid,
)

fun DailyCompletionEntity.toModel() = DailyCompletion(
    goalId = goalId,
    goalHeader = goalHeader,
    completionDate = completionDate,
    weekStart = weekStart,
    weekEnd = weekEnd
)
