package com.example.multi.data

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery

/**
 * The words to look for in Search (#765). An item is found when every one of
 * them is in its title or its text: in any order, whatever their case, and
 * also inside a longer word, so results show while a word is being typed.
 */
data class SearchWords(val words: List<String> = emptyList()) {

    val isEmpty: Boolean get() = words.isEmpty()

    /** The words on one line, as the person reads them. */
    override fun toString(): String = words.joinToString(" ")

    /** Whether every word is in one of [texts]: what [query] asks the database, for texts that are here already. */
    fun areIn(vararg texts: String?): Boolean =
        words.all { word -> texts.any { it != null && it.contains(word, ignoreCase = true) } }

    /** Every place in [text] where one of the words is. Those of two words can overlap. */
    fun placesIn(text: String): List<IntRange> = words.flatMap { word ->
        generateSequence(text.indexOf(word, ignoreCase = true)) { text.indexOf(word, it + word.length, ignoreCase = true) }
            .takeWhile { it >= 0 }
            .map { it until it + word.length }
    }

    /**
     * Asks for [select] of the rows of [table] in use with every word in one
     * of [columns], the first of which is the item's title. With an [order],
     * the rows with every word in their title come first, each part in it.
     *
     * An index can't find a part of a word, so every row's text is read. That
     * is quick enough with thousands of notes.
     */
    internal fun query(select: String, table: String, columns: List<String>, order: String? = null): SupportSQLiteQuery {
        require(!isEmpty) { "There is no word to look for" }
        val arguments = mutableListOf<String>()
        fun argument(pattern: String): String {
            arguments += pattern
            return "?${arguments.size}"
        }
        // For each word, what says whether it's in a column. It's an argument once, whatever the number of columns.
        val tests = words.map { word ->
            val like = argument(likePattern(word))
            val glob = globPattern(word)?.let { argument(it) }
            fun(column: String): String =
                if (glob == null) "$column LIKE $like ESCAPE '\\'" else "($column LIKE $like ESCAPE '\\' AND $column GLOB $glob)"
        }
        val found = tests.joinToString(" AND ") { isIn -> columns.joinToString(" OR ", "(", ")") { isIn(it) } }
        val inTitle = tests.joinToString(" AND ") { isIn -> isIn(columns.first()) }
        return SimpleSQLiteQuery(
            "SELECT $select FROM $table WHERE $NOT_DELETED AND $found" + if (order == null) "" else " ORDER BY $inTitle DESC, $order",
            arguments.toTypedArray(),
        )
    }

    companion object {
        private val SPACES = Regex("""[\s\p{Z}]+""")

        /** The words in what is [typed]. */
        fun of(typed: String) = SearchWords(typed.split(SPACES).filter { it.isNotEmpty() }.distinctBy { it.lowercase() })
    }
}

// SQLite's LIKE ignores the case of A to Z only. Any other letter with two cases is "_" in a LIKE pattern, which any
// character matches, and then GLOB, which is slower, looks at the letters themselves in the few rows that LIKE found.

private const val LAST_ASCII = 127

/** [word] as a LIKE pattern, anywhere in a text. Its own %, _ and \ are just characters. */
private fun likePattern(word: String): String = buildString {
    append('%')
    word.codePoints().forEach { character ->
        when {
            character > LAST_ASCII && cases(character).size > 1 -> append('_')
            character == '%'.code || character == '_'.code || character == '\\'.code -> append('\\').appendCodePoint(character)
            else -> appendCodePoint(character)
        }
    }
    append('%')
}

/** [word] as a GLOB pattern with every case of each letter, or null when LIKE is enough. Its own *, ? and [ are just characters. */
private fun globPattern(word: String): String? {
    val characters = word.codePoints().toArray()
    if (characters.none { it > LAST_ASCII && cases(it).size > 1 }) return null
    return buildString {
        append('*')
        characters.forEach { character ->
            val cases = cases(character)
            if (cases.size > 1 || character == '*'.code || character == '?'.code || character == '['.code) {
                append('[')
                cases.forEach { appendCodePoint(it) }
                append(']')
            } else {
                appendCodePoint(character)
            }
        }
        append('*')
    }
}

/** [character] in lowercase, in capitals and as a title starts with it: only itself when it has no cases. */
private fun cases(character: Int): Set<Int> =
    setOf(character, Character.toLowerCase(character), Character.toUpperCase(character), Character.toTitleCase(character))
