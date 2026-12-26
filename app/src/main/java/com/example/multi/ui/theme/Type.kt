package com.example.multi.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.R

/*
 * Multi's type, as on AI Multi: Geist for everything, and Geist Mono for
 * numbers that line up (counts, start and reminder times, and stats).
 *
 * Both are variable fonts, one file each in res/font, with every weight drawn
 * from the weight axis. They are the Latin subsets AI Multi serves, converted
 * from WOFF2 to TTF; other scripts fall back to the phone's font. Their SIL
 * Open Font License ships in the app as assets/licenses/Geist-OFL.txt.
 */

/** The weights DESIGN.md uses: 400 for body text up to 700 for the selected tab. */
private val Weights = listOf(400, 500, 550, 600, 650, 700)

@OptIn(ExperimentalTextApi::class)
private fun variableFamily(resId: Int, vararg others: FontVariation.Setting) = FontFamily(
    Weights.map { weight ->
        Font(
            resId,
            weight = FontWeight(weight),
            variationSettings = FontVariation.Settings(FontVariation.weight(weight), *others),
        )
    },
)

val Geist = variableFamily(R.font.geist)

/**
 * Compose sets every font's weight on the same Paint, and Android skips settings
 * that the Paint has already: of Geist and Geist Mono in the same weight, the one
 * loaded right after the other stayed at 400 (#905). So their settings differ, by
 * an axis that neither has, which Android leaves out.
 */
@OptIn(ExperimentalTextApi::class)
val GeistMono = variableFamily(R.font.geist_mono, FontVariation.Setting("MONO", 1f))

/** Text sits in the middle of its line height, as in CSS, and keeps the space above and below. */
private val CenteredLines = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

private fun style(
    weight: Int,
    size: Float,
    lineHeight: Float,
    tracking: Float = 0f,
    family: FontFamily = Geist,
) = TextStyle(
    fontFamily = family,
    fontWeight = FontWeight(weight),
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = tracking.em,
    lineHeightStyle = CenteredLines,
)

/**
 * The type scale in DESIGN.md, one named style per row: `MultiTheme.typography.pageTitle`.
 * Sizes are in sp, so they grow with the phone's font size.
 */
@Immutable
data class MultiTypography(
    /** Tasks, Calendar, Notes and the other pages' titles: 28 / 34, 650. */
    val pageTitle: TextStyle = style(650, 28f, 34f, tracking = -0.02f),
    /** A note's title: 26 / 32, 650. */
    val noteTitle: TextStyle = style(650, 26f, 32f, tracking = -0.015f),
    /** A task or event in its sheet: 22 / 30, 650. */
    val itemTitle: TextStyle = style(650, 22f, 30f, tracking = -0.015f),
    /** The day at the top of Home: 20 / 26, 650. */
    val day: TextStyle = style(650, 20f, 26f, tracking = -0.015f),
    /** Card headers and event titles: 15 / 22, 600. */
    val cardTitle: TextStyle = style(600, 15f, 22f),
    /** Rows and paragraphs: 15 / 22. */
    val body: TextStyle = style(400, 15f, 22f),
    /** A task's title in a list: 15.5 / 21. */
    val rowTitle: TextStyle = style(400, 15.5f, 21f),
    /** Due dates, places, reminders and other details: 13 / 18. */
    val secondary: TextStyle = style(400, 13f, 18f),
    /** Chips and notes under a sheet: 12.5 / 17. */
    val small: TextStyle = style(400, 12.5f, 17f),
    /** Section labels such as OVERDUE and MINDSET, set in capitals: 11 / 16, 650. */
    val label: TextStyle = style(650, 11f, 16f, tracking = 0.07f),
    /** The tabs: 11 / 16, and 700 when selected. */
    val tabLabel: TextStyle = style(400, 11f, 16f),
    /** Start and reminder times and counts, in Geist Mono: 12.5 / 18, 500. */
    val numbers: TextStyle = style(500, 12.5f, 18f, family = GeistMono),
    /** Stats, in Geist Mono: 26 / 32, 600. */
    val stat: TextStyle = style(600, 26f, 32f, family = GeistMono),
)

internal val DefaultMultiTypography = MultiTypography()

val LocalMultiTypography = staticCompositionLocalOf { DefaultMultiTypography }

/**
 * Material 3's type roles, set from the named styles so that Material's own
 * components (buttons, fields, dialogs, menus) follow DESIGN.md too:
 *
 *  | Role                      | Style                                        |
 *  |---------------------------|----------------------------------------------|
 *  | display (all three)       | pageTitle, the largest style                 |
 *  | headlineLarge             | pageTitle                                    |
 *  | headlineMedium            | noteTitle                                    |
 *  | headlineSmall, titleLarge | itemTitle (dialog and app bar titles)        |
 *  | titleMedium, titleSmall   | cardTitle                                    |
 *  | labelLarge                | cardTitle (buttons, menu items and chips)    |
 *  | bodyLarge                 | body (also the text typed into fields)       |
 *  | bodyMedium                | secondary                                    |
 *  | bodySmall                 | small                                        |
 *  | labelMedium               | tabLabel                                     |
 *  | labelSmall                | label                                        |
 */
internal fun MultiTypography.toMaterialTypography() = Typography(
    displayLarge = pageTitle,
    displayMedium = pageTitle,
    displaySmall = pageTitle,
    headlineLarge = pageTitle,
    headlineMedium = noteTitle,
    headlineSmall = itemTitle,
    titleLarge = itemTitle,
    titleMedium = cardTitle,
    titleSmall = cardTitle,
    bodyLarge = body,
    bodyMedium = secondary,
    bodySmall = small,
    labelLarge = cardTitle,
    labelMedium = tabLabel,
    labelSmall = label,
)

val Typography = DefaultMultiTypography.toMaterialTypography()
