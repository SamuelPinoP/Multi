package com.example.multi.ui.voice

import java.time.LocalDate
import java.time.LocalTime

/**
 * What the sheet for a new event starts with when it opens from the AI bar, with
 * what a sentence asked for (#738). The time in it is when the event starts
 * (#769), and its reminder is at that time too, as it was before events had one.
 */
data class EventPrefill(
    val title: String = "",
    val description: String = "",
    val date: LocalDate? = null,
    val reminder: LocalTime? = null,
    /** Why to check [date]: see [VoiceCommand.dateNote]. */
    val dateNote: String? = null,
    val startTime: LocalTime? = null,
)
