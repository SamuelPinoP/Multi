package com.example.multi.ui.assistant

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.multi.data.assistant.Assistant
import com.example.multi.data.assistant.AssistantException
import com.example.multi.data.assistant.AssistantProblem
import com.example.multi.data.assistant.AssistantState
import com.example.multi.data.assistant.Availability
import com.example.multi.data.assistant.ChatSummary
import com.example.multi.data.assistant.MESSAGES_A_DAY
import com.example.multi.data.assistant.Proposal
import com.example.multi.data.assistant.choices
import com.example.multi.data.assistant.leftOutAtFirst
import com.example.multi.data.assistant.toggled
import com.example.multi.di.ServiceLocator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The list of the person's chats, while it's open. */
sealed interface ChatList {
    data object Loading : ChatList

    /** It couldn't be loaded, and [why]. */
    data class Failed(val why: String) : ChatList

    /** @property opening the id of the one that is being opened, or null. */
    data class Loaded(val chats: List<ChatSummary>, val opening: String? = null) : ChatList
}

/** Immutable snapshot that the AI bar's chat and the AI page render from. */
data class AssistantUiState(
    val assistant: AssistantState = AssistantState(),
    /** The steps that the person left out of each proposal, by its id. Without one here, only the suggested ones are out. */
    private val leftOut: Map<String, Set<Int>> = emptyMap(),
    val chats: ChatList? = null,
    /** Why something didn't work, to say once. */
    val message: String? = null,
) {
    fun leftOutOf(proposal: Proposal): Set<Int> = leftOut[proposal.id] ?: proposal.steps.leftOutAtFirst()
}

/**
 * The chat with AI Multi's assistant (#766), for the AI bar and the AI page,
 * which show the same one. The [assistant] has the chat, and [AiBarViewModel]
 * the text that the person writes to it.
 *
 * @param assistant null in a build without AI Multi's address, which then doesn't offer the chat.
 */
class AssistantViewModel(private val assistant: Assistant?) : ViewModel() {

    private data class Page(
        val leftOut: Map<String, Set<Int>> = emptyMap(),
        val chats: ChatList? = null,
        val message: String? = null,
    )

    private val page = MutableStateFlow(Page())
    private val state = assistant?.state ?: flowOf(AssistantState(Availability.NOT_CONNECTED))

    val uiState: StateFlow<AssistantUiState> = combine(page, state) { page, assistant ->
        AssistantUiState(assistant, page.leftOut, page.chats, page.message)
    }.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        AssistantUiState(assistant?.state?.value ?: AssistantState(Availability.NOT_CONNECTED)),
    )

    /** Whether this build of Multi has the AI page at all. */
    val isOffered: Boolean = assistant != null

    private var loading: Job? = null

    /** Picks a step of [proposal], or leaves it out, with the steps that need it. */
    fun toggle(proposal: Proposal, step: Int) = page.update {
        val leftOut = it.leftOut[proposal.id] ?: proposal.steps.leftOutAtFirst()
        it.copy(leftOut = it.leftOut + (proposal.id to proposal.steps.toggled(leftOut, step)))
    }

    /** Applies the steps that are picked. Only this changes anything on AI Multi. */
    fun apply(proposal: Proposal) {
        val choices = proposal.steps.choices(uiState.value.leftOutOf(proposal))
        val picked = choices.indices.filter { choices[it].isPicked }
        if (picked.isNotEmpty()) ask { apply(proposal, picked) }
    }

    fun cancel(proposal: Proposal) = ask { cancel(proposal) }

    fun startNewChat() {
        assistant?.startNewChat()
    }

    fun dismissProblem() {
        assistant?.dismissProblem()
    }

    /** Opens the list of chats, and asks AI Multi for it. */
    fun openChats() {
        loading?.cancel()
        page.update { it.copy(chats = ChatList.Loading) }
        loading = viewModelScope.launch {
            val chats = try {
                ChatList.Loaded(checkNotNull(assistant).chats())
            } catch (e: AssistantException) {
                ChatList.Failed(e.problem.words())
            }
            page.update { it.copy(chats = chats) }
        }
    }

    fun closeChats() {
        loading?.cancel()
        page.update { it.copy(chats = null) }
    }

    /** Opens a chat of the list, which closes once it's there. */
    fun open(chat: ChatSummary) {
        val list = page.value.chats as? ChatList.Loaded ?: return
        loading?.cancel()
        page.update { it.copy(chats = list.copy(opening = chat.id)) }
        loading = viewModelScope.launch {
            try {
                checkNotNull(assistant).open(chat.id)
                page.update { it.copy(chats = null) }
            } catch (e: AssistantException) {
                page.update { it.copy(chats = list, message = e.problem.words()) }
            }
        }
    }

    /** Gives the open chat another name, unless nothing is left of it. */
    fun rename(title: String) {
        val name = title.trim().replace(SPACES, " ")
        if (name.isNotEmpty()) ask { rename(name) }
    }

    fun delete() = ask { delete() }

    private fun ask(what: suspend Assistant.() -> Unit) {
        viewModelScope.launch {
            try {
                assistant?.what()
            } catch (e: AssistantException) {
                page.update { it.copy(message = e.problem.words()) }
            }
        }
    }

    fun consumeMessage() = page.update { it.copy(message = null) }

    companion object {
        /** As long as AI Multi lets a chat's name be. */
        const val TITLE_LENGTH = 100
        private val SPACES = Regex("\\s+")

        /** Factory so the shell can hand in what the [ServiceLocator] provides. */
        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(AssistantViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return AssistantViewModel(ServiceLocator.provideAssistant(appContext)) as T
                }
            }
        }
    }
}

/** What went wrong, for the person. AI Multi's own words when it has some. */
internal fun AssistantProblem.words(): String = when (this) {
    AssistantProblem.Unreachable -> "Couldn’t reach AI Multi. Check your connection and try again."
    AssistantProblem.UsedUp -> "This phone sends up to $MESSAGES_A_DAY messages a day, and today’s are used up. There are more tomorrow."
    AssistantProblem.Gone -> "This chat no longer exists. Start a new chat to ask again."
    AssistantProblem.Missing -> "AI Multi’s assistant isn’t available right now."
    is AssistantProblem.NeedsYes -> notice.title
    is AssistantProblem.Refused -> message
    AssistantProblem.Unauthorized, AssistantProblem.Failed -> "Something went wrong. Try again in a moment."
}
