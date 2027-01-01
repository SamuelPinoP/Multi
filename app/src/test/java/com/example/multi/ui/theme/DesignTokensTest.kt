package com.example.multi.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.multi.LabelColor
import com.example.multi.dayChipColors
import com.example.multi.ui.components.optionColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * DESIGN.md is the spec for Multi's colors. These tests read its tables, so
 * the colors live in one place: they check that MultiTheme uses DESIGN.md's
 * colors and maps Material 3's roles as it says, and that every pair in its
 * contrast table passes WCAG AA in both themes, as AI Multi's
 * design-tokens.test.ts does for its own tokens.
 */
class DesignTokensTest {

    private val repo: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .firstOrNull { File(it, "DESIGN.md").isFile }
        ?: error("DESIGN.md not found above ${File("").absolutePath}")

    private val design: List<String> = File(repo, "DESIGN.md").readLines()

    private val themes = mapOf(
        "light" to (LightMultiColors to LightMultiColors.toColorScheme(dark = false)),
        "dark" to (DarkMultiColors to DarkMultiColors.toColorScheme(dark = true)),
    )

    @Test
    fun namedColorsAreDesignDocColors() {
        val rows = table("| Token | Light | Dark |")
        assertTrue("DESIGN.md's Color table has no rows", rows.size >= 18)
        val checked = mutableSetOf<String>()
        for (row in rows) {
            // "`ai-from` → `ai-to`" lists two tokens and their values in the same
            // order; the scrim's row has no token name and gives its opacity.
            val names = codeSpans(row[0]).ifEmpty { listOf(row[0].lowercase()) }
            for ((theme, column) in listOf("light" to 1, "dark" to 2)) {
                val hexes = codeSpans(row[column])
                assertEquals("values for ${row[0]} in $theme", names.size, hexes.size)
                val opacity = Regex("""at (\d+)%""").find(row[column])?.groupValues?.get(1)?.toFloat()
                names.zip(hexes).forEach { (name, hex) ->
                    var expected = parseHex(hex)
                    if (opacity != null) expected = expected.copy(alpha = opacity / 100f)
                    assertEquals(
                        "$name in $theme",
                        expected.toHexString(),
                        themes.getValue(theme).first.token(name).toHexString(),
                    )
                    checked += name
                }
            }
        }
        // Every named color in MultiColors appears in DESIGN.md's table.
        assertEquals(TOKENS.toSet(), checked)
    }

    @Test
    fun everyContrastPairMeetsItsMinimumInBothThemes() {
        val rows = table("| Pair | Used for | Light | Dark | Needs |")
        assertTrue("DESIGN.md's contrast table has no rows", rows.size >= 20)
        val failures = rows.flatMap { row ->
            val (fg, bg) = codeSpans(row[0]).also { assertEquals(row[0], 2, it.size) }
            val needs = ratio(row[4])
            listOf("light" to row[2], "dark" to row[3]).mapNotNull { (theme, documented) ->
                val colors = themes.getValue(theme).first
                val actual = contrast(colors.token(fg), colors.token(bg))
                when {
                    actual < needs -> "$fg on $bg, $theme: %.2f:1, needs $needs:1".format(actual)
                    // The table states the ratios to two decimals; keep them true.
                    abs(actual - ratio(documented)) > 0.0051 ->
                        "$fg on $bg, $theme: %.2f:1, DESIGN.md says $documented".format(actual)
                    else -> null
                }
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun labelColorsAreDesignDocColors_andStandOutOnSurfaceAndRaised() {
        val rows = table("| Color | Stored as | Light | Dark | Light ratio | Dark ratio |")
        assertEquals(LabelColor.entries.map { it.displayName }, rows.map { it[0] })
        val failures = rows.flatMap { row ->
            val color = LabelColor.entries.single { it.displayName == row[0] }
            val stored = codeSpans(row[1]).single()
            val wrongValue = "${row[0]}: stored as ${color.value}, DESIGN.md says $stored".takeIf { color.value != stored }
            listOfNotNull(wrongValue) + listOf("light" to 2, "dark" to 3).mapNotNull { (theme, column) ->
                val colors = themes.getValue(theme).first
                val tone = colors.labelTones.getValue(color)
                val documented = parseHex(codeSpans(row[column]).single())
                // Labels show on cards and rows (surface) and in sheets and pickers (raised).
                val actual = minOf(contrast(tone, colors.surface), contrast(tone, colors.raised))
                val documentedRatio = row[column + 2]
                when {
                    tone != documented -> "${row[0]}, $theme: ${tone.toHexString()}, DESIGN.md says ${documented.toHexString()}"
                    actual < 3.0 -> "${row[0]}, $theme: %.2f:1, needs 3:1".format(actual)
                    abs(actual - ratio(documentedRatio)) > 0.0051 ->
                        "${row[0]}, $theme: %.2f:1, DESIGN.md says $documentedRatio".format(actual)
                    else -> null
                }
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun pictureColorsAreDesignDocColors_inOrder_andWhiteStandsOutOnThem() {
        val rows = table("| Picture color | White on it |")
        assertEquals(PictureColors, rows.map { parseHex(codeSpans(it[0]).single()) })
        val failures = rows.mapNotNull { (color, documented) ->
            val actual = contrast(Color.White, parseHex(codeSpans(color).single()))
            when {
                actual < 4.5 -> "$color: %.2f:1, needs 4.5:1".format(actual)
                abs(actual - ratio(documented)) > 0.0051 -> "$color: %.2f:1, DESIGN.md says $documented".format(actual)
                else -> null
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun materialRolesAreMappedAsDesignDocSays() {
        val start = design.indexOfFirst { it.startsWith("Material 3 components take their roles") }
        assertTrue("DESIGN.md's role list not found", start >= 0)
        val bullets = design.drop(start + 1).dropWhile { it.isBlank() }.takeWhile { it.startsWith("- ") }
        val mapped = mutableSetOf<String>()
        for (clause in bullets.flatMap { it.split(", and ") }) {
            // "`surface` and `surfaceContainer` are `surface`": roles first, then the token.
            val spans = codeSpans(clause)
            val token = spans.last()
            for (role in spans.dropLast(1)) {
                themes.forEach { (theme, pair) ->
                    val (colors, scheme) = pair
                    assertEquals("$role in $theme", colors.token(token).toHexString(), scheme.role(role).toHexString())
                }
                mapped += role
            }
        }
        assertTrue("only found $mapped", mapped.size >= 14)
    }

    @Test
    fun textOnEveryMaterialContainerPassesAA() {
        val failures = themes.flatMap { (theme, pair) ->
            val s = pair.second
            val surfaces = listOf(
                s.background, s.surface, s.surfaceDim, s.surfaceBright, s.surfaceContainerLowest,
                s.surfaceContainerLow, s.surfaceContainer, s.surfaceContainerHigh, s.surfaceContainerHighest,
            )
            val pairs = listOf(
                Triple("onPrimary", s.onPrimary, s.primary),
                Triple("onPrimaryContainer", s.onPrimaryContainer, s.primaryContainer),
                Triple("onSecondary", s.onSecondary, s.secondary),
                Triple("onSecondaryContainer", s.onSecondaryContainer, s.secondaryContainer),
                Triple("onTertiary", s.onTertiary, s.tertiary),
                Triple("onTertiaryContainer", s.onTertiaryContainer, s.tertiaryContainer),
                Triple("onError", s.onError, s.error),
                Triple("onErrorContainer", s.onErrorContainer, s.errorContainer),
                Triple("onSurfaceVariant on surfaceVariant", s.onSurfaceVariant, s.surfaceVariant),
                Triple("inverseOnSurface", s.inverseOnSurface, s.inverseSurface),
                Triple("inversePrimary on inverseSurface", s.inversePrimary, s.inverseSurface),
            ) + surfaces.flatMap { bg ->
                listOf(
                    Triple("onSurface on ${bg.toHexString()}", s.onSurface, bg),
                    Triple("onSurfaceVariant on ${bg.toHexString()}", s.onSurfaceVariant, bg),
                    Triple("primary on ${bg.toHexString()}", s.primary, bg),
                    Triple("error on ${bg.toHexString()}", s.error, bg),
                )
            }
            pairs.mapNotNull { (name, fg, bg) ->
                val ratio = contrast(fg, bg)
                if (ratio < 4.5) "$name, $theme: %.2f:1".format(ratio) else null
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun dayChipsAreDesignDocPairsAndPassAA() = assertPairs(
        // DESIGN.md's day chip: `success` when done, `danger-soft` when missed, `sunken` for days
        // to come and `surface` for today until it's marked, each letter in its contrast row's color.
        mapOf(
            "done" to ("success-ink" to "success"),
            "missed" to ("danger" to "danger-soft"),
            "to come" to ("muted" to "sunken"),
            "today" to ("accent" to "surface"),
            "today, done" to ("success-ink" to "success"),
        ),
    ) { case, colors ->
        val state = if (case.endsWith("done")) 'C' else if (case == "missed") 'M' else '-'
        dayChipColors(state, colors, isToday = case.startsWith("today"))
    }

    @Test
    fun optionButtonsAreDesignDocPairsAndPassAA() = assertPairs(
        // A selected option is a primary button; the others are unselected segments.
        mapOf("selected" to ("accent-ink" to "accent"), "unselected" to ("muted" to "sunken")),
    ) { case, colors -> optionColors(case == "selected", colors) }

    @Test
    fun darkSurfacesStepUpFromThePageToRaisedPanels() {
        // In dark, where shadows hardly show, each surface is lighter than the one below it.
        val steps = with(DarkMultiColors) { listOf(canvas, sunken, surface, raised) }.map(::luminance)
        steps.zipWithNext().forEachIndexed { i, (below, above) ->
            assertTrue("step ${i + 1} is too close to the one below it", above > below * 1.2)
        }
    }

    @Test
    fun coldStartWindowBackgroundIsTheCanvas() {
        val xml = File(repo, "app/src/main/res/values/colors.xml").readText()
        fun color(name: String) = Regex("""<color name="$name">#([0-9A-Fa-f]{8})</color>""")
            .find(xml)?.groupValues?.get(1)?.let { Color(it.toLong(16)) }
            ?: error("$name not found in colors.xml")
        assertEquals(LightMultiColors.canvas.toHexString(), color("brand_background_light").toHexString())
        assertEquals(DarkMultiColors.canvas.toHexString(), color("brand_background_dark").toHexString())
    }

    /**
     * Checks that [colorsFor] gives each case DESIGN.md's text-on-background
     * pair, as (background, text), and that it passes AA in both themes.
     */
    private fun assertPairs(cases: Map<String, Pair<String, String>>, colorsFor: (String, MultiColors) -> Pair<Color, Color>) {
        val failures = themes.flatMap { (theme, pair) ->
            val colors = pair.first
            cases.flatMap { (case, tokens) ->
                val (container, content) = colorsFor(case, colors)
                val (fg, bg) = tokens
                val ratio = contrast(content, container)
                listOfNotNull(
                    "$case, $theme: %.2f:1".format(ratio).takeIf { ratio < 4.5 },
                    "$case, $theme: not $fg on $bg".takeIf { content != colors.token(fg) || container != colors.token(bg) },
                )
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    /** The rows of the Markdown table under [header], as trimmed cells. */
    private fun table(header: String): List<List<String>> {
        val start = design.indexOfFirst { it.startsWith(header) }
        assertTrue("table \"$header\" not found in DESIGN.md", start >= 0)
        return design.drop(start + 2)
            .takeWhile { it.startsWith("|") }
            .map { line -> line.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() } }
    }

    private fun codeSpans(text: String) = Regex("`([^`]+)`").findAll(text).map { it.groupValues[1] }.toList()

    private fun ratio(text: String) = text.substringBefore(":1").trim().toDouble()

    private fun parseHex(hex: String) = Color(("FF" + hex.removePrefix("#")).toLong(16))

    private fun Color.toHexString() = "#%08X".format(toArgb())

    private companion object {
        /** Every token DESIGN.md names, as it spells them. */
        val TOKENS = listOf(
            "canvas", "surface", "raised", "sunken", "hover", "ink", "muted", "line", "accent", "accent-ink",
            "accent-soft", "ai-from", "ai-to", "ai-spark", "danger", "danger-soft", "danger-ink", "alert", "alert-soft",
            "alert-line", "warning", "warning-soft", "success", "success-soft", "success-ink", "switch-off",
            "scrim",
        )

        fun MultiColors.token(name: String): Color = when (name) {
            "canvas" -> canvas
            "surface" -> surface
            "raised" -> raised
            "sunken" -> sunken
            "hover" -> hover
            "ink" -> ink
            "muted" -> muted
            "line" -> line
            "accent" -> accent
            "accent-ink" -> accentInk
            "accent-soft" -> accentSoft
            "ai-from" -> aiFrom
            "ai-to" -> aiTo
            "ai-spark" -> aiSpark
            "danger" -> danger
            "danger-soft" -> dangerSoft
            "danger-ink" -> dangerInk
            "alert" -> alert
            "alert-soft" -> alertSoft
            "alert-line" -> alertLine
            "warning" -> warning
            "warning-soft" -> warningSoft
            "success" -> success
            "success-soft" -> successSoft
            "success-ink" -> successInk
            "switch-off" -> switchOff
            "scrim" -> scrim
            else -> throw AssertionError("DESIGN.md names a color MultiColors doesn't have: $name")
        }

        fun ColorScheme.role(name: String): Color = when (name) {
            "primary" -> primary
            "onPrimary" -> onPrimary
            "primaryContainer" -> primaryContainer
            "onPrimaryContainer" -> onPrimaryContainer
            "background" -> background
            "surface" -> surface
            "surfaceContainer" -> surfaceContainer
            "surfaceContainerHigh" -> surfaceContainerHigh
            "onSurface" -> onSurface
            "onSurfaceVariant" -> onSurfaceVariant
            "outline" -> outline
            "outlineVariant" -> outlineVariant
            "error" -> error
            "errorContainer" -> errorContainer
            else -> throw AssertionError("DESIGN.md maps a role this test doesn't know: $name")
        }
    }
}
