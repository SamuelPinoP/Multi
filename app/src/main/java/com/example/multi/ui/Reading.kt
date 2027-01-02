package com.example.multi.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * How a page reads what it lists from the phone's database (#915). When that fails, the page gets the failure, to say that
 * it couldn't load, and not that there's nothing yet; and its Try again reads everything [again].
 */
internal class Reading {
    private val tries = MutableStateFlow(0)

    fun again() = tries.update { it + 1 }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> of(source: () -> Flow<T>): Flow<Result<T>> =
        tries.flatMapLatest { source().map { Result.success(it) }.catch { emit(Result.failure(it)) } }
}
