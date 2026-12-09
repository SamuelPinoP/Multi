package com.example.multi

import androidx.room.*

@Entity(tableName = "daily_completions", indices = [Index(value = ["uuid"], unique = true)])
data class DailyCompletionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val goalId: Long,
    val goalHeader: String,
    val completionDate: String,
    val weekStart: String,
    val weekEnd: String,
    val uuid: String,
    val updatedAt: Long,
    /**
     * The `uuid` of the goal that was done, so the day can follow its goal to
     * another device. Null when the goal was deleted before database version 17.
     */
    val goalUuid: String?,
)
