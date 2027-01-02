package com.example.multi.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.example.multi.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What a [Message] says happened, which is the icon it starts with. */
enum class MessageKind(@DrawableRes internal val icon: Int) {
    DONE(R.drawable.ic_message_done),
    ERROR(R.drawable.ic_message_error),
    INFO(R.drawable.ic_message_info),
}

/**
 * A short message at the bottom of the screen, such as "Task completed" with Undo.
 *
 * @property detail a second line, such as the task's title.
 * @property action what its button says, such as "Undo".
 * @property link where something went, such as the AI page. Then it's a small message in one line, and a tap on the link opens it.
 * @property millis how long it stays. It's longer for people who set Android to give them more time.
 */
data class Message(
    val text: String,
    val detail: String? = null,
    val kind: MessageKind = MessageKind.DONE,
    val action: String? = null,
    val link: MessageLink? = null,
    val millis: Int = 4_000,
)

data class MessageLink(val name: String, val onOpen: () -> Unit)

/** What every sheet says after Discard, when there was something in it. */
internal val DraftDiscarded = Message("Draft discarded", action = "Undo")

/** What the person hears once a task, an event or a note with this [title] is in the trash. */
internal fun movedToTrash(title: String) = Message("Moved to Trash", title, action = "Undo")

/**
 * The messages at the bottom of the screen, which a [MessageHost] draws. As on the web, a new one goes in front of those that
 * are still there, and each one leaves when its own time is over.
 *
 * @property scope what [say] shows lasts no longer than this.
 */
@Stable
class Messages(private val scope: CoroutineScope) {
    /** From the oldest, at the back, to the newest. */
    internal val shown = mutableStateListOf<ShownMessage>()

    /** Shows [message], and does [onAction] when the person presses its action, on whatever page they are by then. */
    fun say(message: Message, onAction: suspend () -> Unit = {}) {
        scope.launch { if (show(message)) onAction() }
    }

    /**
     * Shows [message] and waits until it's over. True when the person pressed its action. When the coroutine is canceled, the
     * message goes too: so a page says with this what only makes sense on that page.
     */
    suspend fun show(message: Message): Boolean {
        val one = ShownMessage(message)
        shown += one
        try {
            return one.answer.await()
        } finally {
            one.isLeaving = true
            if (!one.isDrawn) shown -= one
        }
    }

    /** Takes away what says [text], if it's still there: it isn't so any more. */
    fun takeAway(text: String) = shown.filter { it.message.text == text }.forEach { it.close() }
}

/** The [Messages] of this part of the app, which go when it goes. */
@Composable
fun rememberMessages(): Messages {
    val scope = rememberCoroutineScope()
    return remember { Messages(scope) }
}

/** A [message] on the screen. It stays the same one when another [MessageHost] goes on with it, such as that of a sheet that opens. */
@Stable
internal class ShownMessage(val message: Message) {
    /** Whether the person pressed its action, once it's over. */
    val answer = CompletableDeferred<Boolean>()

    /** Whether it's over and on its way off the screen. */
    var isLeaving by mutableStateOf(false)
    var isDrawn = false

    /** From 0, before it comes and once it's gone, to 1. */
    val presence = Animatable(0f)
    var millisShown = 0

    /** Whether a finger is on it, and how far the finger has moved it. */
    var isHeld by mutableStateOf(false)
    val moved = Animatable(Offset.Zero, Offset.VectorConverter)

    /** The side that a finger sent it off to, as 1 or -1 across or down. */
    var sentTo by mutableStateOf<Offset?>(null)

    fun close(isAction: Boolean = false) {
        answer.complete(isAction)
    }
}

/** From the messages to what they're over, such as the tabs. */
internal val MessageGap = 24.dp

/**
 * Draws the [messages] as AI Multi does (`ui/toaster.tsx`, #915), with the newest in front and the edges of up to two more
 * behind it. They're as wide as a phone's screen leaves, and at the right of a wider one.
 */
@Composable
fun MessageHost(messages: Messages, modifier: Modifier = Modifier) {
    val shown = messages.shown
    Layout(
        content = {
            val isHeld = shown.any { it.isHeld }
            shown.forEachIndexed { index, one ->
                key(one) { MessageCard(one, behind = shown.lastIndex - index, isHeld, onGone = { shown -= one }) }
            }
        },
        modifier = modifier.fillMaxWidth(),
    ) { cards, constraints ->
        val isWide = constraints.maxWidth > 600.dp.roundToPx()
        val side = (if (isWide) 24.dp else 16.dp).roundToPx()
        val widest = if (isWide) 356.dp.roundToPx() else (constraints.maxWidth - 2 * side).coerceAtLeast(0)
        val newest = cards.lastOrNull()?.measure(Constraints(maxWidth = widest))
        val height = newest?.height ?: 0
        // Those behind it are as tall as it is.
        val older = cards.dropLast(1).map { it.measure(Constraints(maxWidth = widest, minHeight = height, maxHeight = height)) }
        layout(constraints.maxWidth, height) {
            (older + listOfNotNull(newest)).forEach { it.place(constraints.maxWidth - side - it.width, 0) }
        }
    }
}

/**
 * The [messages] in a column, right before what they stay over, such as a chat's box or a sheet's buttons. They float over
 * what comes before it and take no room, so nothing moves when one comes.
 */
@Composable
internal fun FloatingMessages(messages: Messages) = MessageHost(
    messages,
    Modifier
        .layout { host, constraints ->
            val all = host.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
            layout(all.width, 0) { all.place(0, -all.height) }
        }
        .padding(bottom = MessageGap),
)
