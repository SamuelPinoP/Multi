package com.example.multi.ui.assistant

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle

/**
 * A paragraph or a list item of an answer.
 *
 * @property marker "•" or a number such as "2.", in front of a list's item. Null for a paragraph.
 */
internal data class AnswerBlock(val text: AnnotatedString, val marker: String? = null)

/**
 * An answer's text as paragraphs, bullets and numbered items, with what is
 * between ** in bold, as AI Multi shows it on the web. Anything else is text.
 */
internal fun answerBlocks(answer: String): List<AnswerBlock> {
    val blocks = mutableListOf<AnswerBlock>()
    val paragraph = mutableListOf<String>()
    fun endParagraph() {
        if (paragraph.isNotEmpty()) blocks += AnswerBlock(withBold(paragraph.joinToString("\n")))
        paragraph.clear()
    }
    answer.lines().forEach { line ->
        val text = line.trim()
        val bullet = BULLET.matchEntire(text)
        val number = NUMBER.matchEntire(text)
        val heading = HEADING.matchEntire(text)
        when {
            text.isEmpty() -> endParagraph()
            bullet != null -> {
                endParagraph()
                blocks += AnswerBlock(withBold(bullet.groupValues[1]), marker = "•")
            }
            number != null -> {
                endParagraph()
                blocks += AnswerBlock(withBold(number.groupValues[2]), marker = number.groupValues[1] + ".")
            }
            heading != null -> {
                endParagraph()
                blocks += AnswerBlock(withBold("**" + heading.groupValues[1].replace("**", "") + "**"))
            }
            else -> paragraph += text
        }
    }
    endParagraph()
    return blocks
}

private val BULLET = Regex("""[-*•]\s+(.+)""")
private val NUMBER = Regex("""(\d{1,3})[.)]\s+(.+)""")
private val HEADING = Regex("""#{1,6}\s+(.+)""")
private val BOLD = Regex("""\*\*(.+?)\*\*""")

private fun withBold(text: String): AnnotatedString = buildAnnotatedString {
    var end = 0
    BOLD.findAll(text).forEach { bold ->
        append(text.substring(end, bold.range.first))
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(bold.groupValues[1]) }
        end = bold.range.last + 1
    }
    append(text.substring(end))
}
