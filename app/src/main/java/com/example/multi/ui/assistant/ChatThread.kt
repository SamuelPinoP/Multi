package com.example.multi.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.data.assistant.Answer
import com.example.multi.data.assistant.AssistantProblem
import com.example.multi.data.assistant.Notice
import com.example.multi.data.assistant.Proposal
import com.example.multi.data.assistant.ProposalState
import com.example.multi.ui.aibar.AiBarViewModel
import com.example.multi.ui.aibar.Spark
import com.example.multi.ui.components.ButtonKind
import com.example.multi.ui.components.MultiButton
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.theme.MultiTheme
import java.time.LocalDate

/** What the person can do in the chat, besides writing. */
internal class ChatActions(
    val onToggleStep: (Proposal, step: Int) -> Unit,
    val onApply: (Proposal) -> Unit,
    val onCancel: (Proposal) -> Unit,
    /** Agrees to the notice, and sends the question that it came for. */
    val onAgree: (Notice) -> Unit,
    val onNotNow: () -> Unit,
    val onOpenPrivacy: (url: String) -> Unit,
)

/** The chat's actions, on the AI page and in the open AI bar. */
@Composable
internal fun rememberChatActions(bar: AiBarViewModel, chat: AssistantViewModel): ChatActions {
    val browser = LocalUriHandler.current
    return remember(bar, chat, browser) {
        ChatActions(
            onToggleStep = { proposal, step -> chat.toggle(proposal, step) },
            onApply = { chat.apply(it) },
            onCancel = { chat.cancel(it) },
            onAgree = { bar.send(agreesTo = it) },
            onNotNow = { chat.dismissProblem() },
            // Nothing happens on a phone without a browser.
            onOpenPrivacy = { url -> if (url.startsWith("https://")) runCatching { browser.openUri(url) } },
        )
    }
}

/**
 * The chat: the person's messages on the right, and the assistant's answers
 * with what it looked at, the changes it proposes and what it used. Then why
 * the last message got no answer, if it didn't, and [after], such as the card
 * of what the phone makes of the text by itself. TalkBack says an answer once,
 * when it has all arrived.
 */
@Composable
internal fun ChatThread(
    state: AssistantUiState,
    today: LocalDate,
    actions: ChatActions,
    modifier: Modifier = Modifier,
    after: (@Composable () -> Unit)? = null,
) {
    val assistant = state.assistant
    val chat = assistant.chat
    val scroll = rememberScrollState()
    var followsEnd by remember { mutableStateOf(true) }
    LaunchedEffect(scroll) {
        scroll.interactionSource.interactions.collect { if (it is DragInteraction.Start) followsEnd = false }
    }
    // A new message goes back to the end, and what comes after it stays in view until the person scrolls.
    LaunchedEffect(chat.turns.size, after == null) { followsEnd = true }
    LaunchedEffect(scroll.maxValue, followsEnd) { if (followsEnd) scroll.scrollTo(scroll.maxValue) }
    SayNews(state)
    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        chat.turns.forEachIndexed { index, (question, answer) ->
            Bubble(question)
            AnswerRow(answer, isArriving = assistant.isAnswering && index == chat.turns.lastIndex) {
                answer.proposal?.let { proposal ->
                    ProposalCard(
                        proposal = proposal,
                        leftOut = state.leftOutOf(proposal),
                        decision = assistant.decision?.takeIf { it.proposalId == proposal.id },
                        canWrite = assistant.canWrite,
                        today = today,
                        onToggle = { actions.onToggleStep(proposal, it) },
                        onApply = { actions.onApply(proposal) },
                        onCancel = { actions.onCancel(proposal) },
                    )
                }
            }
        }
        when (val problem = assistant.problem) {
            null -> Unit
            is AssistantProblem.NeedsYes -> NoticeCard(problem.notice, actions)
            else -> Remark(problem.words())
        }
        after?.invoke()
    }
}

/** What the person wrote, on the right. */
@Composable
internal fun Bubble(text: String) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        Text(
            text = text,
            style = MultiTheme.typography.body.copy(lineHeight = 21.sp),
            color = MultiTheme.colors.ink,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .widthIn(max = maxWidth * 0.8f)
                .background(MultiTheme.colors.sunken, BubbleShape)
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .semantics { contentDescription = "You: $text" },
        )
    }
}

private val BubbleShape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 6.dp, bottomStart = 18.dp)

/** An answer next to the ✦: what it looked at, the planner's notice, the text, [changes], what it used, and what failed. */
@Composable
private fun AnswerRow(answer: Answer, isArriving: Boolean, changes: @Composable () -> Unit) {
    val isLooking = isArriving && answer.text.isEmpty()
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Spark(22.dp, Modifier.semantics { contentDescription = "AI Multi" })
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (answer.steps.isNotEmpty()) {
                Column {
                    answer.steps.forEachIndexed { index, step ->
                        Quiet(if (isLooking && index == answer.steps.lastIndex) "$step…" else finished(step))
                    }
                }
            } else if (isLooking) {
                Quiet("Thinking…")
            }
            answer.notice?.let { Remark(it) }
            if (answer.text.isNotBlank()) AnswerText(answer.text)
            changes()
            if (answer.isDone && answer.sources.isNotEmpty()) {
                Quiet("Used to answer: " + answer.sources.joinToString(", ") { it.title })
            }
            answer.error?.let { Text(it, style = MultiTheme.typography.body, color = MultiTheme.colors.danger) }
        }
    }
}

@Composable
private fun AnswerText(text: String) {
    val blocks = remember(text) { answerBlocks(text) }
    val style = MultiTheme.typography.body
    val color = MultiTheme.colors.ink
    // To copy a part of it.
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            blocks.forEach { block ->
                if (block.marker == null) {
                    Text(block.text, style = style, color = color)
                } else {
                    Row(Modifier.semantics(mergeDescendants = true) {}) {
                        Text(
                            text = block.marker,
                            style = style,
                            color = color,
                            modifier = Modifier
                                .widthIn(min = 18.dp)
                                .padding(end = 6.dp),
                        )
                        Text(block.text, style = style, color = color, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun Quiet(text: String) = Text(text, style = MultiTheme.typography.secondary, color = MultiTheme.colors.muted)

/** Something to know about the answer, or why there is none, in a box of its own. */
@Composable
private fun Remark(text: String) {
    val colors = MultiTheme.colors
    Text(
        text = text,
        style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp),
        color = colors.ink,
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface, MaterialTheme.shapes.small)
            .border(1.dp, colors.line, MaterialTheme.shapes.small)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    )
}

/** What AI Multi asks the person to agree to before their first question. Nothing went to the AI yet. */
@Composable
private fun NoticeCard(notice: Notice, actions: ChatActions) {
    val colors = MultiTheme.colors
    MultiCard(contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = notice.title,
                style = MultiTheme.typography.cardTitle,
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            notice.paragraphs.forEach {
                Text(it, style = MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = colors.ink)
            }
            notice.privacyUrl?.let { url ->
                TextButton(onClick = { actions.onOpenPrivacy(url) }, contentPadding = PaddingValues(0.dp)) { Text("Privacy Policy") }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                modifier = Modifier.fillMaxWidth(),
            ) {
                TextButton(onClick = actions.onNotNow) { Text("Not now") }
                MultiButton("Agree and send", onClick = { actions.onAgree(notice) }, kind = ButtonKind.PRIMARY, isSmall = true)
            }
        }
    }
}

/**
 * A chat with nothing in it yet: what it's for, and a few things to ask.
 *
 * @param onSuggest puts one of them in the box. Only Send sends it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChatIntro(onSuggest: (String) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Spark(44.dp)
            Text(
                text = "What do you want to get done?",
                style = MultiTheme.typography.cardTitle.copy(fontSize = 17.5.sp, lineHeight = 24.sp, letterSpacing = (-0.01).em),
                color = MultiTheme.colors.ink,
                textAlign = TextAlign.Center,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SUGGESTIONS.forEach { suggestion -> MultiButton(suggestion, onClick = { onSuggest(suggestion) }, isRound = true) }
            }
        }
    }
}

/** The web's, but for the one about its Analytics page, which the phone doesn't have. */
private val SUGGESTIONS = listOf("What’s overdue?", "What’s on my calendar this week?")

/** Has TalkBack say what is new in the chat. */
@Composable
private fun SayNews(state: AssistantUiState) {
    val view = LocalView.current
    val news = news(state)
    var said by remember { mutableStateOf(news) }
    LaunchedEffect(news) {
        if (news != said && news.isNotEmpty()) view.announceForAccessibility(news)
        said = news
    }
}

/** What there is to say once nothing is on its way: the answer, what became of the changes, or what went wrong. */
internal fun news(state: AssistantUiState): String {
    val assistant = state.assistant
    assistant.problem?.let { return it.words() }
    assistant.decision?.let { return it.problem?.decisionWords().orEmpty() }
    val answer = assistant.chat.turns.lastOrNull()?.answer?.takeIf { !assistant.isAnswering } ?: return ""
    val proposal = answer.proposal
        ?: return listOfNotNull(answer.notice, answer.text, answer.error).filter { it.isNotBlank() }.joinToString(" ")
    if (proposal.state != ProposalState.PENDING) return proposal.result()
    val count = if (proposal.steps.size == 1) "1 change" else "${proposal.steps.size} changes"
    return "${answer.text} $count to confirm.".trim()
}

/** A step once it's over: "Checked your open tasks" for "Checking your open tasks". */
internal fun finished(step: String): String {
    val first = step.substringBefore(' ')
    return FINISHED[first]?.let { it + step.removePrefix(first) } ?: step
}

private val FINISHED = mapOf(
    "Checking" to "Checked",
    "Counting" to "Counted",
    "Searching" to "Searched",
    "Looking" to "Looked",
    "Reading" to "Read",
    "Preparing" to "Prepared",
)
