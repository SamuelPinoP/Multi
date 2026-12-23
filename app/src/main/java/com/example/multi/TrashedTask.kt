package com.example.multi

/** A [task] in the trash bin, with its project and labels, and when it was [deleted]. It keeps its ID when restored. */
data class TrashedTask(val task: Task, val deleted: Long)
