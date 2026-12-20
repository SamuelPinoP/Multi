package com.example.multi.data.assistant

import com.example.multi.TaskPriority
import com.example.multi.TaskStatus
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/*
 * What AI Multi's assistant says, as JSON (see ARCHITECTURE.md). What a newer
 * AI Multi adds is skipped, and what can't be read throws a JSONException.
 */

/** One line of an answer, or null for one that means nothing to the phone. */
internal fun toChatEvent(line: String): ChatEvent? {
    val json = JSONObject(line)
    return when (json.getString("type")) {
        "start" -> if (json.optString("mode") == "planner") ChatEvent.PlannerAnswers(json.getString("message")) else null
        "notice" -> ChatEvent.PlannerAnswers(json.getString("message"))
        "tool" -> ChatEvent.Looking(json.getString("label"))
        "sources" -> ChatEvent.Used(json.getJSONArray("items").toSources())
        "text" -> ChatEvent.Words(json.getString("text"))
        "proposal" -> ChatEvent.Proposed(json.getJSONObject("proposal").toProposal())
        "error" -> ChatEvent.WentWrong(json.getString("message"))
        "done" -> ChatEvent.Done(json.optJSONObject("chat")?.toChatSummary())
        else -> null
    }
}

internal fun JSONObject.toChatSummary() =
    ChatSummary(getString("id"), getString("title"), Instant.parse(getString("updatedAt")).toEpochMilli())

/** A chat with its messages, as AI Multi sends it and as the phone keeps it. */
internal fun JSONObject.toChat(): Chat {
    val turns = mutableListOf<Turn>()
    getJSONArray("messages").objects().forEach { message ->
        val content = message.getString("content")
        val role = message.getString("role")
        if (role == QUESTION) {
            turns += Turn(content)
        } else {
            val answer = Answer(
                text = content,
                notice = if (role == PLANNER) "Your planner answered this one instead of the AI." else null,
                proposal = message.optJSONObject("proposal")?.toProposal(),
                sources = message.optJSONArray("sources")?.toSources().orEmpty(),
                isDone = true,
            )
            turns.removeLastOrNull()?.let { turns += it.copy(answer = answer) }
        }
    }
    return Chat(text("id"), text("title"), turns.filter { it.answer.isDone })
}

/** The chat the way AI Multi sends one, with the answers that came to their end. */
internal fun Chat.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("title", title)
    .put(
        "messages",
        JSONArray(
            turns.filter { it.answer.isDone && it.answer.error == null }.flatMap { (question, answer) ->
                listOf(
                    JSONObject().put("role", QUESTION).put("content", question),
                    JSONObject()
                        .put("role", if (answer.notice == null) AI else PLANNER)
                        .put("content", answer.text)
                        .put("sources", JSONArray(answer.sources.map { it.toJson() }))
                        .put("proposal", answer.proposal?.let { JSONObject(it.json) }),
                )
            },
        ),
    )

private fun Source.toJson() = JSONObject().put("kind", kind.key).put("id", id).put("title", title)

private fun JSONArray.toSources(): List<Source> = objects().mapNotNull { json ->
    val kind = SourceKind.entries.find { it.key == json.getString("kind") }
    kind?.let { Source(it, json.getString("id"), json.getString("title")) }
}

internal fun JSONObject.toProposal(): Proposal = try {
    Proposal(
        id = getString("id"),
        state = ProposalState.entries.find { it.name.equals(getString("state"), ignoreCase = true) }
            ?: throw JSONException("An unknown state"),
        steps = getJSONArray("steps").objects().map { it.toStep() },
        applied = optJSONArray("applied")?.let { applied -> List(applied.length()) { applied.getInt(it) } }.orEmpty(),
        error = text("error"),
        json = toString(),
    )
} catch (e: DateTimeException) {
    // Not its cause, whose message has what the person wrote in it.
    throw JSONException("A day or a time that isn't one")
}

/** A step of a kind that this version of Multi doesn't know, or with a value that it doesn't, can't be shown. */
private fun JSONObject.toStep(): ProposalStep {
    val unknown = ProposalStep.Unknown(text("ref"))
    return when (getString("kind")) {
        "create_project" -> ProposalStep.NewProject(getString("ref"), getString("name"), text("description"))
        "create_task" -> ProposalStep.NewTask(
            makes = getString("ref"),
            title = getString("title"),
            description = text("description"),
            dueDate = text("dueDate")?.let(LocalDate::parse),
            priority = priority("priority") ?: return unknown,
            project = optJSONObject("project")?.toRef(),
            parent = optJSONObject("parent")?.toRef(),
            isSuggested = optBoolean("suggested"),
        )
        "update_task" -> ProposalStep.EditTask(
            task = getJSONObject("task").toExistingTask(),
            edits = getJSONArray("changes").objects().map { it.toEdit() ?: return unknown },
        )
        "complete_task" -> ProposalStep.FinishTask(getJSONObject("task").toExistingTask())
        "trash_task" -> ProposalStep.TrashTask(getJSONObject("task").toExistingTask())
        "create_event" -> ProposalStep.NewEvent(
            makes = getString("ref"),
            title = getString("title"),
            date = LocalDate.parse(getString("date")),
            start = text("startTime")?.let(LocalTime::parse),
            end = text("endTime")?.let(LocalTime::parse),
            description = text("description"),
            project = optJSONObject("project")?.toRef(),
        )
        "create_note" ->
            ProposalStep.NewNote(getString("ref"), getString("title"), text("content"), optJSONObject("project")?.toRef())
        else -> unknown
    }
}

/** Null for a field or a value that this version doesn't know. */
private fun JSONObject.toEdit(): TaskEdit? = when (getString("field")) {
    "title" -> TaskEdit.Title(getString("from"), getString("to"))
    "description" -> TaskEdit.Description(text("from"), text("to"))
    "dueDate" -> TaskEdit.DueDate(text("from")?.let(LocalDate::parse), text("to")?.let(LocalDate::parse))
    "priority" -> priority("from")?.let { from -> priority("to")?.let { TaskEdit.Priority(from, it) } }
    "status" -> status("from")?.let { from -> status("to")?.let { TaskEdit.Status(from, it) } }
    "project" -> TaskEdit.Project(optJSONObject("from")?.toRef(), optJSONObject("to")?.toRef())
    else -> null
}

private fun JSONObject.toRef() = ItemRef(getString("name"), madeBy = text("ref"))

private fun JSONObject.toExistingTask() =
    ExistingTask(getString("name"), text("project"), text("dueDate")?.let(LocalDate::parse))

private fun JSONObject.priority(name: String) = TaskPriority.entries.find { it.name == getString(name) }

private fun JSONObject.status(name: String) = TaskStatus.entries.find { it.name == getString(name) }

/** What AI Multi asks the person to agree to, or null without one. */
internal fun JSONObject.toNotice(): Notice? = optJSONObject("notice")?.let { notice ->
    val paragraphs = notice.getJSONArray("paragraphs")
    Notice(
        version = notice.getString("version"),
        title = notice.getString("title"),
        paragraphs = List(paragraphs.length()) { paragraphs.getString(it) },
        privacyUrl = notice.text("privacyUrl"),
    )
}

internal fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name)

internal fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

private const val QUESTION = "USER"
private const val AI = "ASSISTANT"
private const val PLANNER = "PLANNER"
