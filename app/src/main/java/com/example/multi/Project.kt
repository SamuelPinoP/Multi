package com.example.multi

/**
 * A project, shaped like AI Multi's `Project` so that sync can map one to the
 * other: a [name], a [color] from the label palette ([LabelColor]) and a
 * [status]. A task is in at most one project.
 *
 * AI Multi's projects also have a description and a priority. The database
 * keeps both for sync, and the phone doesn't edit them yet.
 *
 * @property uuid the project's permanent ID, by which its tasks and labels
 *   refer to it. The repository gives it when the project is created and never
 *   changes it.
 * @property color the value AI Multi stores, such as `#0f9488`, or null for none, as AI Multi allows.
 * @property members the people in it, by name, when it's shared on AI Multi: its tasks can be assigned to them (#855).
 *   The phone only reads them.
 * @property updatedAt when it last changed, here or on AI Multi. The repository sets it on every write.
 */
data class Project(
    val uuid: String,
    val name: String,
    val color: String?,
    val status: ProjectStatus = ProjectStatus.ACTIVE,
    val members: List<ProjectMember> = emptyList(),
    val updatedAt: Long = 0L,
)

/** Someone in a shared project: the [id] AI Multi has for them in that project, and the [name] it shows. */
data class ProjectMember(val id: String, val name: String)

/** Where a project is, with AI Multi's names, which the database stores as they are. */
enum class ProjectStatus { ACTIVE, COMPLETED, ARCHIVED }

/** The longest name a project can have, as on AI Multi. */
const val PROJECT_NAME_MAX = 120

/** The [name] a project is saved with: trimmed, and null when that's empty or longer than [PROJECT_NAME_MAX]. */
fun cleanProjectName(name: String): String? = name.trim().takeIf { it.isNotEmpty() && it.length <= PROJECT_NAME_MAX }
