package com.example.multi

import java.util.Locale

/**
 * A label, shaped like AI Multi's `Label` so that sync can map one to the
 * other: a [name] and a [color] from AI Multi's palette.
 *
 * A label belongs to a scope, as on AI Multi: a personal label ([projectUuid]
 * null) goes on tasks in no project, and a project's label on that project's
 * tasks. Names are unique in a scope, ignoring case.
 *
 * @property uuid the label's permanent ID, by which tasks carry it. The
 *   repository gives it when the label is created and never changes it.
 * @property color the value AI Multi stores for the label's [LabelColor], such as `#0f9488`.
 * @property projectUuid the uuid of the project whose label it is, or null for a personal label.
 */
data class Label(
    val uuid: String,
    val name: String,
    val color: String,
    val projectUuid: String? = null,
)

/**
 * AI Multi's label palette (`LABEL_COLORS` in its `src/lib/labels.ts`), which
 * projects use too: the [value] AI Multi stores, which Multi stores as well so
 * that colors match once they sync, and the color's [displayName]. How each
 * looks in light and dark is the theme's (`labelTones` in `ui/theme/Color.kt`).
 */
enum class LabelColor(val value: String, val displayName: String) {
    TEAL("#0f9488", "Teal"),
    BLUE("#2563eb", "Blue"),
    VIOLET("#7c3aed", "Violet"),
    PINK("#db2777", "Pink"),
    RED("#e11d48", "Red"),
    AMBER("#d97706", "Amber"),
    GREEN("#65a30d", "Green"),
    SLATE("#64748b", "Slate"),
    ;

    companion object {
        /** The palette color stored as [value], or null for none or a color from outside the palette. */
        fun of(value: String?): LabelColor? = entries.find { it.value.equals(value, ignoreCase = true) }

        /**
         * The color for a new label or project, as AI Multi picks it: the first
         * one not in [usedColors] yet, and once all are in use, round the
         * palette again.
         */
        fun next(usedColors: List<String?>): LabelColor {
            val used = usedColors.mapNotNull { it?.lowercase(Locale.ROOT) }.toSet()
            return entries.firstOrNull { it.value !in used } ?: entries[usedColors.size % entries.size]
        }
    }
}

/** The longest name a label can have, as on AI Multi. */
const val LABEL_NAME_MAX = 40

/** How many labels one task can carry, as on AI Multi. */
const val LABELS_PER_TASK_MAX = 20

/** How many labels one scope, the personal labels or a project's, can have, as on AI Multi. */
const val LABELS_PER_SCOPE_MAX = 100

/**
 * The [name] a label is saved with, as AI Multi cleans it: trimmed, with inner
 * spaces collapsed. Null when that's empty or longer than [LABEL_NAME_MAX].
 */
fun cleanLabelName(name: String): String? =
    name.trim().replace(WHITESPACE, " ").takeIf { it.isNotEmpty() && it.length <= LABEL_NAME_MAX }

/** What makes two names the same label, ignoring case and spaces, as on AI Multi: "Bug" and "bug " are. */
fun labelNameKey(name: String): String = name.trim().replace(WHITESPACE, " ").lowercase(Locale.US)

private val WHITESPACE = Regex("\\s+")
