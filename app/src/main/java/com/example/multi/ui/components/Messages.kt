package com.example.multi.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Ease
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.example.multi.R
import com.example.multi.ui.theme.MultiMotion
import kotlin.math.roundToInt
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
 * are still there, each one leaves when its own time is over, and a tap on several [spreads them out][isSpread].
 *
 * @property scope what [say] shows lasts no longer than this.
 */
@Stable
class Messages(private val scope: CoroutineScope) {
    /** From the oldest, at the back, to the newest. */
    internal val shown = mutableStateListOf<ShownMessage>()

    /** Whether each one is above the newer one, with all that it says, instead of behind it. Their time stands still then. */
    internal var isSpread by mutableStateOf(false)
        private set

    /** So that the person can read and press each of them. One that is alone stays as it is. */
    internal fun spreadOut() {
        isSpread = shown.size > 1
    }

    /** Behind the newest one again. */
    internal fun putBack() {
        isSpread = false
    }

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
            if (!one.isDrawn) remove(one)
        }
    }

    /** What is over, and isn't on the screen any more. */
    internal fun remove(one: ShownMessage) {
        shown -= one
        if (shown.size < 2) putBack()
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

    /** How many newer ones are in front of it, or on their way there. */
    val depth = Animatable(0f)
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

/** From one message to the next once they're spread out, and how much of one shows over the newer one before. */
internal val MessageStep = 14.dp

/** How many there are on the screen at most. Older ones come up once newer ones have gone. */
internal const val MOST_MESSAGES = 3

/**
 * Draws the [messages] as AI Multi does (`ui/toaster.tsx`, #915), with the newest in front and the edges of up to two more
 * behind it. They're as wide as a phone's screen leaves, and at the right of a wider one. A tap on several spreads them out
 * (#1017), and one beside them puts them back: whatever is around them has [tapPutsBack] for that. They go up as far as what
 * they're in, such as a low sheet, and one that there's no room for shows once newer ones have gone.
 */
@Composable
fun MessageHost(messages: Messages, modifier: Modifier = Modifier) {
    val shown = messages.shown
    val spread = animateFloatAsState(
        targetValue = if (messages.isSpread) 1f else 0f,
        animationSpec = tween(MultiMotion.DurationMessage, easing = Ease),
        label = "spread",
    )
    Layout(
        content = {
            val stands = messages.isSpread || shown.any { it.isHeld }
            shown.forEachIndexed { index, one ->
                key(one) { MessageCard(one, messages, behind = shown.lastIndex - index, spread, stands, Modifier.layoutId(one)) }
            }
        },
        // So that TalkBack reads the newest one first, and then that there are more.
        modifier = modifier
            .fillMaxWidth()
            .semantics { isTraversalGroup = true },
    ) { cards, constraints ->
        val isWide = constraints.maxWidth > 600.dp.roundToPx()
        val side = (if (isWide) 24.dp else 16.dp).roundToPx()
        val widest = if (isWide) 356.dp.roundToPx() else (constraints.maxWidth - 2 * side).coerceAtLeast(0)
        val newest = cards.lastOrNull()?.measure(Constraints(maxWidth = widest))
        val height = newest?.height ?: 0
        // Those behind it are as tall as it is, until what they say shows.
        val older = cards.dropLast(1).map {
            val now = if (spread.value > 0) lerp(height, it.maxIntrinsicHeight(widest), spread.value) else height
            it.measure(Constraints(maxWidth = widest, minHeight = now, maxHeight = now))
        }
        layout(constraints.maxWidth, height) {
            val all = older + listOfNotNull(newest)
            // Each is above those that are newer, as far as they're there: so the others move along with one that comes or goes.
            val lifts = FloatArray(all.size)
            for (i in all.lastIndex - 1 downTo 0) {
                val newer = cards[i + 1].layoutId as ShownMessage
                lifts[i] = lifts[i + 1] + (all[i + 1].height + MessageStep.toPx()) * newer.presence.value
            }
            val room = coordinates?.positionInParent()?.y ?: 0f
            all.forEachIndexed { i, card ->
                val top = height - card.height - (lifts[i] * spread.value).roundToInt()
                // One that doesn't show mustn't take a tap either.
                if ((cards[i].layoutId as ShownMessage).depth.value >= MOST_MESSAGES || top < -room) return@forEachIndexed
                card.place(constraints.maxWidth - side - card.width, top)
            }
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
