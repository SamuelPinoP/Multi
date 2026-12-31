package com.example.multi.util

/**
 * This text with a capital where a sentence starts: at its start, on a new line, and after a period, `!`, `?` or `;` with
 * a space after it. AI Multi does the same with the words of a voice note.
 *
 * Links, email addresses and file names stay as they were written, also where a sentence starts: with a capital in it, a
 * link can lead nowhere (#1004). A sentence that starts with a number keeps its small letters, as in "5 km run".
 */
fun String.capitalizeSentences(): String {
    val result = StringBuilder(this)
    var startsSentence = true
    forEachIndexed { index, c ->
        when {
            c == '\n' -> startsSentence = true
            c.isWhitespace() -> if (index > 0 && this[index - 1] in SENTENCE_ENDS) startsSentence = true
            startsSentence && (c.isLetter() || c.isNumber()) -> {
                startsSentence = false
                if (c.isLowerCase() && !isAddressAt(index)) result[index] = c.uppercaseChar()
            }
        }
    }
    return result.toString()
}

private const val SENTENCE_ENDS = ".!?;"

/** Also the ones that aren't digits, such as ½. */
private fun Char.isNumber(): Boolean = category.code.startsWith('N')

/** Whether the word that starts at [start] is a link, an email address or a file name. */
private fun String.isAddressAt(start: Int): Boolean {
    var end = start
    while (end < length && !this[end].isWhitespace()) end++
    return ADDRESS.containsMatchIn(substring(start, end))
}

/** The "://" of a link, the @ of an email address, or a dot between a name and its ending, as in "notes.txt". Not "e.g.". */
private val ADDRESS = Regex("""://|[\p{L}\p{N}]@[\p{L}\p{N}]|[\p{L}\p{N}]\.\p{L}{2}""")
