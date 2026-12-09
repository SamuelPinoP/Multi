package com.example.multi

/** An event in the trash bin, and when it was [deleted]. Its [id] is the event's own, which it keeps when restored. */
data class TrashedEvent(
    var id: Long = 0L,
    var title: String,
    var description: String,
    var date: String?,
    var address: String? = null,
    var deleted: Long = System.currentTimeMillis()
)
