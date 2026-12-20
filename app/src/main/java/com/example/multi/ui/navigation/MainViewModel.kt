package com.example.multi.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.TasksRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The screen the app opens on, and the [section] it opens in (#758).
 * [isLink] when the widget or a notification asked for it: then the screen
 * shows, not the AI bar left open over it (#759).
 */
data class FirstScreen(val screen: Screen, val section: Section = screen.section(), val isLink: Boolean = false)

/**
 * Owns what happens when the app opens: it chooses the first screen, then
 * drops what has been in the notes, events and tasks trash for over 30 days.
 *
 * The first screen is the one that a link asks for, in its own section, or
 * else the one that the person was on when they left, in the same tab or
 * section (#756, #758). If that one has nothing to show any more, its list
 * opens, or the home screen.
 *
 * @param link the screen that the widget or a notification asks for ([linkIntent]).
 * @param lastRoute the route of the screen that the person left, or null if there is none.
 * @param lastSection the section that screen was in, or null when none was kept.
 * @param isMakingAudioNote whether an audio note records or saves now, which
 *   goes on while the app is closed.
 * @param offersAccount whether this build has the AI Multi page and the AI page.
 */
class MainViewModel(
    link: Screen?,
    lastRoute: String?,
    lastSection: Section?,
    private val notesRepository: NotesRepository,
    eventsRepository: EventsRepository,
    tasksRepository: TasksRepository,
    private val isMakingAudioNote: () -> Boolean,
    private val offersAccount: Boolean,
) : ViewModel() {

    private val _firstScreen = MutableStateFlow<FirstScreen?>(null)

    /** The screen to open on. Null until it's chosen, which only takes a moment for a note: it may be deleted. */
    val firstScreen: StateFlow<FirstScreen?> = _firstScreen.asStateFlow()

    init {
        viewModelScope.launch {
            _firstScreen.value = if (link != null) FirstScreen(link, isLink = true) else reopened(lastRoute?.let(::screenAt), lastSection)
            // Only now, so the first screen never waits for it.
            runCatching { notesRepository.purgeExpiredTrash() }
            runCatching { eventsRepository.purgeExpiredTrash() }
            runCatching { tasksRepository.purgeExpiredTrash() }
        }
    }

    /** What opens for a person who was on [last], in [section]: that, or what shows in its place in its own section. */
    private suspend fun reopened(last: Screen?, section: Section?): FirstScreen {
        val screen = reopened(last)
        return if (screen == last && section != null) FirstScreen(screen, section) else FirstScreen(screen)
    }

    /** What opens for a person who was on [last]. */
    private suspend fun reopened(last: Screen?): Screen =
        try {
            when (last) {
                null -> Screen.Home
                is Screen.Note -> if (notesRepository.getNote(last.id) != null) last else Screen.Notes
                is Screen.TrashedNote ->
                    if (notesRepository.observeTrash().first().any { it.id == last.id }) last else Screen.Trash()
                is Screen.NewNote -> Screen.Notes
                Screen.AudioNote -> if (isMakingAudioNote()) last else Screen.Notes
                Screen.Account -> if (offersAccount) last else Screen.Settings
                Screen.Assistant -> if (offersAccount) last else Screen.Home
                else -> last
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Screen.Home // The notes can't be read, and the app still opens.
        }
}
