package com.example.multi.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * How the pages, and the shell around them, read what they show from the phone's database (#915). When that fails, a page
 * gets the failure, to say that it couldn't load, and not that there's nothing yet; and its Try again reads everything
 * [again]. The app has one of these, so that this brings back what the shell shows too, such as the menu's counts (#1018).
 */
class Reading {
    private val _tries = MutableStateFlow(0)

    /** Another one with each Try again. */
    val tries: StateFlow<Int> = _tries.asStateFlow()

    fun again() = _tries.update { it + 1 }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> of(source: () -> Flow<T>): Flow<Result<T>> =
        _tries.flatMapLatest { source().map { Result.success(it) }.catch { emit(Result.failure(it)) } }
}

/** For what a page can do without: shows [instead] of it while it can't be read. */
fun <T> Flow<Result<T>>.orElse(instead: T): Flow<T> = map { it.getOrDefault(instead) }
