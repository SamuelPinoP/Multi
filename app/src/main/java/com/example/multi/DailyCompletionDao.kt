package com.example.multi

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface DailyCompletionDao {
    @Query("SELECT * FROM daily_completions WHERE completionDate = :date")
    suspend fun getCompletionsForDate(date: String): List<DailyCompletionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(completion: DailyCompletionEntity)

    @Query("DELETE FROM daily_completions WHERE goalId = :goalId AND completionDate = :date")
    suspend fun deleteCompletion(goalId: Long, date: String)

    /** Emits the days goals were done from [startDate] to [endDate] (ISO dates, both included), and re-emits on every change. */
    @Query("SELECT * FROM daily_completions WHERE completionDate BETWEEN :startDate AND :endDate")
    fun observeCompletionsInRange(startDate: String, endDate: String): Flow<List<DailyCompletionEntity>>
}
