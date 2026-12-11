package com.example.multi.util

/**
 * A length of time as a clock shows it: "0:05", "1:05", or "1:02:05" from an
 * hour. Only whole seconds count, so a recording shows 0:01 once a full second
 * has passed.
 */
fun formatDuration(millis: Long): String {
    val total = millis.coerceAtLeast(0L) / 1_000
    val hours = total / 3_600
    val minutes = (total / 60 % 60).toString()
    val seconds = (total % 60).toString().padStart(2, '0')
    return if (hours > 0) "$hours:${minutes.padStart(2, '0')}:$seconds" else "$minutes:$seconds"
}

/** The same length of time as TalkBack says it: "1 minute 5 seconds", or "0 seconds". */
fun spokenDuration(millis: Long): String {
    val total = millis.coerceAtLeast(0L) / 1_000
    return listOfNotNull(
        (total / 3_600).takeIf { it > 0 }?.let { counted(it, "hour") },
        (total / 60 % 60).takeIf { it > 0 }?.let { counted(it, "minute") },
        (total % 60).takeIf { it > 0 || total == 0L }?.let { counted(it, "second") },
    ).joinToString(" ")
}

private fun counted(count: Long, unit: String): String = if (count == 1L) "1 $unit" else "$count ${unit}s"
