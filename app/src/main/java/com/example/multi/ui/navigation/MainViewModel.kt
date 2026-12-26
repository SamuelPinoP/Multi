package com.example.multi.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.multi.data.EventsRepository
import com.example.multi.data.NotesRepository
import com.example.multi.data.TasksRepository
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.account.AiMultiAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The screen the app opens on, and the [section] it opens in (#758).
 * [isLink] when the widget or a notification asked for it: then the screen
 * shows, not the AI bar left open over it (#759). [isReopened] when it's where
 * the person left off: then the task sheet left open over it comes back too
 * (#816). After a crash nobody knows where that was, and the sheet stays
 * closed, so one that can't open never keeps the person out of the app. While
 * [offersSignIn], the offer to sign in to AI Multi shows first, in its place
 * (#850).
 */
data class FirstScreen(
    val screen: Screen,
    val section: Section = screen.section(),
    val isLink: Boolean = false,
    val isReopened: Boolean = false,
    val offersSignIn: Boolean = false,
)

/**
 * Owns what happens when the app opens: it chooses the first screen, offers to
 * sign in to AI Multi before it the first time (#850), then drops what has
 * been in the notes, events and tasks trash for over 30 days.
 *
 * The first screen is the one that a link asks for, in its own section, or
 * else the one that the person was on when they left, in the same tab or
 * section (#756, #758). If that one has nothing to show any more, its list
 * opens, or the home screen.
 *
 * The offer comes before it until the person signs in or says not now, but
 * never before a link's screen.
 *
 * @param link the screen that the widget or a notification asks for ([linkIntent]).
 * @param lastRoute the route of the screen that the person left, or null if there is none.
 * @param lastSection the section that screen was in, or null when none was kept.
 * @param isMakingAudioNote whether a voice note records or saves now, which
 *   goes on while the app is closed.
 * @param account the person's AI Multi account, or null in a build without
 *   the AI Multi page, the AI page and the project chats.
 * @param isOfferAnswered whether the person has answered the offer to sign in,
 *   and [answerOffer] keeps that they have.
 */
class MainViewModel(
    link: Screen?,
    lastRoute: String?,
    lastSection: Section?,
    private val notesRepository: NotesRepository,
    private val eventsRepository: EventsRepository,
    private val tasksRepository: TasksRepository,
    private val isMakingAudioNote: () -> Boolean,
    private val account: AiMultiAccount?,
    isOfferAnswered: Boolean,
    private val answerOffer: () -> Unit,
) : ViewModel() {

    private val _firstScreen = MutableStateFlow<FirstScreen?>(null)

    /** The screen to open on. Null until it's chosen, which only takes a moment for a note: it may be deleted. */
    val firstScreen: StateFlow<FirstScreen?> = _firstScreen.asStateFlow()

    init {
        viewModelScope.launch {
            val first = if (link != null) FirstScreen(link, isLink = true) else reopened(lastRoute?.let(::screenAt), lastSection)
            if (account == null || isOfferAnswered) {
                _firstScreen.value = first
            } else {
                // A link's screen has the person's attention. The next time the app opens will do for the offer.
                _firstScreen.value = first.copy(offersSignIn = link == null && account.isSignedOut())
                viewModelScope.launch { answerOnceSignedIn(account) }
            }
            // Only now, so the first screen never waits for it.
            runCatching { notesRepository.purgeExpiredTrash() }
            runCatching { eventsRepository.purgeExpiredTrash() }
            runCatching { tasksRepository.purgeExpiredTrash() }
        }
    }

    /** The person would rather not sign in, or not now. Settings has the same choices. */
    fun declineOffer() {
        answerOffer()
        hideOffer()
    }

    /** Makes room for the screen of a link that arrives while the offer shows. The next start makes it again. */
    fun hideOffer() = _firstScreen.update { it?.copy(offersSignIn = false) }

    /** Known in a moment. Should the phone take longer to read its tokens, the app opens as it always has. */
    private suspend fun AiMultiAccount.isSignedOut(): Boolean =
        withTimeoutOrNull(STATUS_TIMEOUT_MS) { status.first { it != null } } == AccountStatus.SignedOut

    /** Signing in answers the offer, on it or in Settings, and so does a phone that was signed in before there was one. */
    private suspend fun answerOnceSignedIn(account: AiMultiAccount) {
        // Before signing in, after which sync brings what's on AI Multi.
        val hadItems = viewModelScope.async { isOffering && hasItems() }
        account.status.first { it is AccountStatus.Connected || it == AccountStatus.Disconnected }
        answerOffer()
        // The AI Multi page asks whether to upload what was on the phone before (#743).
        if (hadItems.await() && isOffering) _firstScreen.value = FirstScreen(Screen.Account)
        hideOffer()
    }

    private val isOffering: Boolean get() = _firstScreen.value?.offersSignIn == true

    /** Whether there's anything on the phone that signing in asks about, in use or in the trash. */
    private suspend fun hasItems(): Boolean = try {
        listOf(
            notesRepository.observeNotes(), eventsRepository.observeEvents(), tasksRepository.observeTasks(),
            tasksRepository.observeProjects(), tasksRepository.observeLabels(),
            notesRepository.observeTrash(), eventsRepository.observeTrash(), tasksRepository.observeTrash(),
        ).any { it.first().isNotEmpty() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        true // It can't be read, and the AI Multi page asks if there is.
    }

    /** What opens for a person who was on [last], in [section]: that, or what shows in its place in its own section. */
    private suspend fun reopened(last: Screen?, section: Section?): FirstScreen {
        val screen = reopened(last)
        val first = if (screen == last && section != null) FirstScreen(screen, section) else FirstScreen(screen)
        return first.copy(isReopened = last != null)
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
                is Screen.AudioNote -> if (isMakingAudioNote()) last else Screen.Notes
                Screen.Account -> if (account != null) last else Screen.Settings
                Screen.Assistant, Screen.Chats, is Screen.Chat -> if (account != null) last else Screen.Home
                else -> last
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Screen.Home // The notes can't be read, and the app still opens.
        }

    private companion object {
        const val STATUS_TIMEOUT_MS = 3_000L
    }
}
