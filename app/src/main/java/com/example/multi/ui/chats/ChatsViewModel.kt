package com.example.multi.ui.chats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.data.chats.ChatException
import com.example.multi.data.chats.ChatProblem
import com.example.multi.data.chats.ChatsState
import com.example.multi.data.chats.ProjectChat
import com.example.multi.data.chats.ProjectChats
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.Reading
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Immutable snapshot that the Chats page renders from. */
data class ChatsUiState(
    val availability: ChatAvailability = ChatAvailability.UNKNOWN,
    /** The chats that the phone knows of, the latest first, or null until it has looked. */
    val chats: List<ProjectChat>? = null,
    /** Whether AI Multi's answer is still on its way. */
    val isLoading: Boolean = true,
    /** Why the list isn't up to date, or null when it is. */
    val problem: ChatProblem? = null,
    /** Whether the phone couldn't read the chats that it has. */
    val loadFailed: Boolean = false,
) {
    /** Whether the page has something to show, and not only that it's loading. */
    val isWhole: Boolean
        get() = when (availability) {
            ChatAvailability.UNKNOWN -> false
            ChatAvailability.ON -> loadFailed || (chats != null && (chats.isNotEmpty() || !isLoading))
            else -> true
        }
}

/**
 * The Chats page (#858): the chats of the person's projects, as the phone
 * knows them, and what's new in them each time the page comes on the screen
 * and once the person signs in over it.
 *
 * @param chats null in a build without AI Multi's address, which has no chats.
 */
class ChatsViewModel(private val chats: ProjectChats?, private val reading: Reading = Reading()) : ViewModel() {

    private data class Asked(val isLoading: Boolean = true, val problem: ChatProblem? = null)

    private val asked = MutableStateFlow(Asked())
    private var asking: Job? = null

    val uiState: StateFlow<ChatsUiState> = combine(
        chats?.state ?: flowOf(ChatsState(ChatAvailability.NOT_CONNECTED)),
        reading.of { chats?.observeChats() ?: flowOf(emptyList()) },
        asked,
    ) { state, chats, asked ->
        ChatsUiState(state.availability, chats.getOrNull(), asked.isLoading, asked.problem, loadFailed = chats.isFailure)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), ChatsUiState())

    init {
        // The person signs in over the page (#902), and may be back on it before the phone has their account.
        if (chats != null) {
            viewModelScope.launch {
                chats.state.map { it.isSignedOut }.distinctUntilChanged().drop(1).collect { isSignedOut ->
                    if (isSignedOut) forgetAnswer() else refresh()
                }
            }
        }
    }

    /** Asks AI Multi for the list, unless it's being asked already or there's nobody to ask for. */
    fun refresh() {
        if (chats == null || chats.state.value.isSignedOut || asking?.isActive == true) return
        asked.value = Asked()
        asking = viewModelScope.launch {
            val problem = try {
                chats.refreshChats()
                null
            } catch (e: ChatException) {
                e.problem
            }
            asked.value = Asked(isLoading = false, problem = problem)
        }
    }

    /** The same once more, after a problem: also what the phone has, if it couldn't read that. */
    fun retry() {
        reading.again()
        refresh()
    }

    /** The answer was for whoever has just signed out. */
    private fun forgetAnswer() {
        asking?.cancel()
        asked.value = Asked()
    }

    private val ChatsState.isSignedOut get() = availability == ChatAvailability.NOT_CONNECTED

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        /** Factory so the page can hand in the chats from the [com.example.multi.di.ServiceLocator]. */
        fun factory(chats: ProjectChats?): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(ChatsViewModel::class.java)) { "Unknown ViewModel class: ${modelClass.name}" }
                return ChatsViewModel(chats, ServiceLocator.reading) as T
            }
        }
    }
}
