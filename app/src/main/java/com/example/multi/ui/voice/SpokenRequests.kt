package com.example.multi.ui.voice

import com.example.multi.data.assistant.MESSAGES_A_DAY
import kotlinx.coroutines.flow.StateFlow

/**
 * Where Home's spoken requests go first on a phone connected to AI Multi: its
 * assistant, in the AI bar's sheet (#744). Only the words go, as text. A
 * request it can't take comes back on [returned], with why, and the phone
 * understands it by itself, as it does without AI Multi (#738).
 */
interface SpokenRequests {

    /** Asks AI Multi's assistant for what was [heard], or says false when there is none to ask. */
    fun ask(heard: String): Boolean

    /** A request the assistant couldn't take after all, until the page has it. */
    val returned: StateFlow<ReturnedRequest?>

    /** The page has the [returned] request. */
    fun consumeReturned()
}

/**
 * What was [heard], back for the phone to understand by itself, and [why],
 * in words for the person, or null when there is nothing to say: an AI Multi
 * without an assistant for the app isn't news.
 */
data class ReturnedRequest(val heard: String, val why: String?)

/** Why a spoken request is understood on the phone after all (#744). */
internal object ReturnedWhy {
    const val OFFLINE = "Couldn’t reach AI Multi, so the app understood it on this phone"
    const val USED_UP = "Today’s $MESSAGES_A_DAY messages to the assistant are used up, so the app understood it on this phone"
    const val NO_AI = "AI Multi’s assistant can’t answer now, so the app understood it on this phone"
    const val BUSY = "The assistant is still answering, so the app understood it on this phone"
}
