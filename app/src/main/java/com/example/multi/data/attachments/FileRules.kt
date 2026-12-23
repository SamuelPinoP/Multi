package com.example.multi.data.attachments

import java.util.Locale

// Which files AI Multi takes on a task or a note, and what it says about the others (#865). The phone goes by the same
// rules and says the same words, so a file that AI Multi would refuse never gets on its way.

/** The most files that one task or note can have. */
const val MAX_FILES = 20

private const val MB = 1024 * 1024L
private const val MAX_VIDEO_MB = 100
private const val MAX_OTHER_MB = 10

/** The longest name that a file keeps, its extension included. */
private const val MAX_NAME_LENGTH = 180
private const val MAX_EXTENSION_LENGTH = 20

/**
 * A kind of file that AI Multi takes.
 *
 * @property extension how its files' names end.
 * @property label what a person calls it.
 */
private class FileFormat(val extension: String, val type: String, val label: String)

/** Of a type with two extensions, the usual one comes first. */
private val FORMATS = listOf(
    FileFormat("jpg", "image/jpeg", "JPG image"),
    FileFormat("jpeg", "image/jpeg", "JPG image"),
    FileFormat("png", "image/png", "PNG image"),
    FileFormat("gif", "image/gif", "GIF image"),
    FileFormat("webp", "image/webp", "WEBP image"),
    FileFormat("mp4", "video/mp4", "MP4 video"),
    FileFormat("m4v", "video/x-m4v", "MP4 video"),
    FileFormat("mov", "video/quicktime", "MOV video"),
    FileFormat("webm", "video/webm", "WEBM video"),
    FileFormat("pdf", "application/pdf", "PDF document"),
    FileFormat("doc", "application/msword", "Word document"),
    FileFormat("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "Word document"),
    FileFormat("xls", "application/vnd.ms-excel", "Excel spreadsheet"),
    FileFormat("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel spreadsheet"),
    FileFormat("ppt", "application/vnd.ms-powerpoint", "PowerPoint presentation"),
    FileFormat("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", "PowerPoint presentation"),
    FileFormat("txt", "text/plain", "Text file"),
    FileFormat("csv", "text/csv", "CSV table"),
    FileFormat("json", "application/json", "JSON file"),
    FileFormat("zip", "application/zip", "ZIP archive"),
)

/** The photos that phones take and AI Multi doesn't. */
private val OTHER_PHOTOS = setOf("heic", "heif", "avif")

/** Characters that can't be seen, such as those that turn the text after them round and make "exe.jpg" of "gpj.exe". */
private val INVISIBLE = Regex("[\\u0000-\\u001f\\u007f-\\u009f\\u2028-\\u202e\\u2066-\\u2069]")

/** The end of [name] after its last dot, in lower case, or "" for a name without one, such as ".profile". */
internal fun fileExtension(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot > 0) name.substring(dot + 1).lowercase(Locale.ROOT) else ""
}

private fun formatOf(name: String): FileFormat? = fileExtension(name).let { extension -> FORMATS.find { it.extension == extension } }

/** The type of a file called [name], or the one of any bytes when AI Multi doesn't take such files. */
internal fun fileType(name: String): String = formatOf(name)?.type ?: "application/octet-stream"

/** What a file called [name] is, such as "PDF document". */
fun fileLabel(name: String): String = formatOf(name)?.label ?: "File"

internal fun isPhoto(type: String): Boolean = type.startsWith("image/")

internal fun isVideo(type: String): Boolean = type.startsWith("video/")

/**
 * [name] as AI Multi keeps it: without folders or characters that can't be seen, and not too long. AI Multi goes by the
 * name's extension, so when that says nothing and the [type] does, the name gets the type's: "scan" becomes "scan.pdf".
 */
internal fun cleanFileName(name: String, type: String? = null): String {
    val base = name.substringAfterLast('/').substringAfterLast('\\').replace(INVISIBLE, "").trim().ifEmpty { "attachment" }
    val extension = if (formatOf(base) == null) FORMATS.find { it.type == type }?.extension else null
    val full = if (extension == null) base else "$base.$extension"
    if (full.length <= MAX_NAME_LENGTH) return full
    val end = fileExtension(full).take(MAX_EXTENSION_LENGTH).let { if (it.isEmpty()) "" else ".$it" }
    return full.take(MAX_NAME_LENGTH - end.length).trimEnd() + end
}

/** How many bytes a file called [name] can have. */
internal fun maxFileSize(name: String): Long = maxMegabytes(name) * MB

private fun maxMegabytes(name: String): Int = if (isVideo(fileType(name))) MAX_VIDEO_MB else MAX_OTHER_MB

/**
 * Why AI Multi doesn't take a file called [name], in words for the person, or null when it does.
 *
 * @param size its bytes, or null while nobody knows.
 */
internal fun refusalOf(name: String, size: Long?): String? = when {
    fileExtension(name) in OTHER_PHOTOS ->
        "“$name” is a ${fileExtension(name).uppercase(Locale.ROOT)} photo, which can't be attached. JPG, PNG, GIF and WEBP ones can."
    formatOf(name) == null -> "“$name” can't be attached. Photos, videos, PDFs, Office files, text and ZIP files can."
    size == 0L -> "“$name” is empty, so it wasn't attached."
    size != null && size > maxFileSize(name) -> "“$name” is ${formatFileSize(size)}. It can be up to ${maxMegabytes(name)} MB."
    else -> null
}

/** What to say of a file that turned out too big while it was read, when nobody knows how big it is. */
internal fun tooBig(name: String): String = "“$name” is too big. It can be up to ${maxMegabytes(name)} MB."

/** What to say of a file that another app didn't let this one read. Its [name] may not be known then. */
internal fun unreadable(name: String?): String =
    "${if (name == null) "A file" else "“$name”"} couldn't be read, so it wasn't attached."

/** What to say of a file that the phone is too full for. */
internal fun noRoomFor(name: String): String = "There's no room for “$name” on this phone. Free some space, then try again."

/** What to say of the 21st file. */
internal fun tooMany(name: String): String = "There's room for $MAX_FILES files here, so “$name” wasn't attached."

/** [size] in bytes as a person reads it: "512 B", "2.4 MB". */
fun formatFileSize(size: Long, locale: Locale = Locale.getDefault()): String = when {
    size < 1024 -> "$size B"
    size < MB -> String.format(locale, "%.1f KB", size / 1024f)
    size < 1024 * MB -> String.format(locale, "%.1f MB", size.toFloat() / MB)
    else -> String.format(locale, "%.1f GB", size.toFloat() / (1024 * MB))
}
