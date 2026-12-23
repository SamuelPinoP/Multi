package com.example.multi.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The logo (#877) is five ribbon arrows woven together: one arrow, turned five times. It's kept in
 * one place, `values/logo.xml`, with the gradients of its shadow and its light in `color/`. These
 * tests keep its other homes the same as that one: the picture in color, the one in one color, the
 * app icon, DESIGN.md's Logo section and its drawing, `docs/design/logo.svg`.
 */
class LogoTest {

    private val repo: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .firstOrNull { File(it, "DESIGN.md").isFile }
        ?: error("DESIGN.md not found above ${File("").absolutePath}")

    private val res = File(repo, "app/src/main/res")

    private val values = xml(File(res, "values/logo.xml"))

    private val paths = values.all("string").associate { it.getAttribute("name") to it.textContent }

    private val colors = values.all("color").associate { it.getAttribute("name") to it.textContent }

    @Test
    fun theAppIconIsTheLogoOnItsGround_andThemedIconsGetItInOneColor() {
        val manifest = xml(File(repo, "app/src/main/AndroidManifest.xml")).all("application").single()
        assertEquals("@mipmap/ic_launcher", manifest.android("icon"))

        val icon = xml(File(res, "mipmap-anydpi/ic_launcher.xml"))
        assertEquals("@drawable/ic_launcher_background", icon.all("background").single().android("drawable"))
        assertEquals("@drawable/logo", icon.all("foreground").single().all("inset").single().android("drawable"))
        assertEquals("@drawable/ic_logo", icon.all("monochrome").single().all("inset").single().android("drawable"))

        val ground = xml(File(res, "drawable/ic_launcher_background.xml")).all("gradient").first()
        assertEquals("@color/logo_ground_from", ground.android("startColor"))
        assertEquals("@color/logo_ground_to", ground.android("endColor"))
    }

    @Test
    fun theLogoInColor_isOneArrowTurnedFiveTimes_withTheLightFromTheTopLeft() {
        for ((turn, arrow) in arrows("logo.xml")) {
            val parts = arrow.all("path")
            assertEquals(
                listOf("logo_arrow", "logo_shade", "logo_light", "logo_head_left", "logo_head_right").map { "@string/$it" },
                parts.map { it.android("pathData") },
            )
            val halves = if (leftFacesTheTopLeft(turn)) listOf(LIT, SHADED) else listOf(SHADED, LIT)
            assertEquals(
                "The shadow, the light and the two halves of the head at $turn°",
                listOf("@color/logo_shade", "@color/logo_light") + halves,
                parts.drop(1).map { it.android("fillColor") },
            )
        }
    }

    @Test
    fun oneColorRunsOverAllFiveArrows_fromTheTopLeftToTheBottomRight() {
        for ((turn, arrow) in arrows("logo.xml")) {
            val color = arrow.all("gradient").single()
            assertEquals(
                listOf("@color/logo_from", "@color/logo", "@color/logo_to"),
                listOf("startColor", "centerColor", "endColor").map { color.android(it) },
            )
            // It turns with its arrow, so where it says it starts isn't where it ends up.
            for ((end, place) in mapOf("start" to Point(22.0, 17.0), "end" to Point(78.0, 83.0))) {
                val seen = Point(color.android("${end}X").toDouble(), color.android("${end}Y").toDouble()).turned(turn)
                assertTrue("The $end at $turn° is at ${seen.x}, ${seen.y}", seen.distanceTo(place) < 0.02)
            }
        }
    }

    @Test
    fun theLogoInOneColor_isTheSameFiveArrows_withAWiderCut() {
        for (arrow in arrows("ic_logo.xml").values) {
            val path = arrow.all("path").single()
            // Android tints it, so all that counts is that nothing in it is see-through.
            assertEquals("#FFFFFFFF" to "@string/logo_arrow_one_color", path.android("fillColor") to path.android("pathData"))
        }

        // Only the two corners of the cut, where the arrow's outline starts and ends, are elsewhere.
        fun withoutTheCut(name: String) = paths.getValue(name).substringAfter("L").substringBeforeLast("L")
        assertEquals(withoutTheCut("logo_arrow"), withoutTheCut("logo_arrow_one_color"))
    }

    @Test
    fun noArrowTouchesTheNext_andInOneColorTheGapIsWider() {
        for ((name, gap) in mapOf("logo_arrow" to 0.8, "logo_arrow_one_color" to 2.2)) {
            val arrow = outline(paths.getValue(name))
            val next = arrow.map { it.turned(72) }
            val narrowest = arrow.minOf { point -> next.minOf { it.distanceTo(point) } }
            assertEquals("$name's narrowest gap", gap, narrowest, 0.05)
        }
    }

    @Test
    fun logoSvgIsTheSameDrawing_inTheSameColors() {
        val svg = xml(File(repo, "docs/design/logo.svg"))
        val names = mapOf(
            "arrow" to "logo_arrow", "under" to "logo_shade", "over" to "logo_light", "left" to "logo_head_left", "right" to "logo_head_right",
        )
        assertEquals(names.mapValues { paths.getValue(it.value) }, svg.all("path").associate { it.getAttribute("id") to it.getAttribute("d") })
        assertEquals(listOf("url(#shade)", "url(#light)"), svg.all("path").map { it.getAttribute("fill") }.filter { it.isNotEmpty() })

        val gradients = svg.all("linearGradient").associateBy { it.getAttribute("id") }
        val arrows = arrows("logo.xml")
        assertEquals(TURNS.map { "rotate($it 50 50)" }, svg.all("g").map { it.getAttribute("transform") })
        for ((group, turn) in svg.all("g").zip(TURNS)) {
            val parts = group.all("use")
            assertEquals(names.keys.map { "#$it" }, parts.map { it.getAttribute("href") })
            assertEquals("url(#color$turn)", parts.first().getAttribute("fill"))
            val halves = arrows.getValue(turn).all("path").takeLast(2).map { it.android("fillColor") }
            for ((ours, theirs) in halves.zip(parts.takeLast(2))) {
                assertSameColor("Half a head at $turn°", ours, theirs.getAttribute("fill"), theirs.getAttribute("fill-opacity"))
            }
            // The first arrow's gradient, turned back as far as the arrow is turned.
            if (turn != 0) {
                val color = gradients.getValue("color$turn")
                assertEquals("#color0" to "rotate(-$turn 50 50)", color.getAttribute("href") to color.getAttribute("gradientTransform"))
            }
        }

        val color = arrows.getValue(0).all("gradient").single()
        val threeColors = listOf("0" to "startColor", "0.5" to "centerColor", "1" to "endColor").map { (offset, name) -> offset to color.android(name) }
        assertSameGradient(color, threeColors, gradients.getValue("color0"))
        for (name in listOf("shade", "light")) {
            val ours = xml(File(res, "color/logo_$name.xml"))
            assertSameGradient(ours, ours.all("item").map { it.android("offset") to it.android("color") }, gradients.getValue(name))
        }
    }

    @Test
    fun designDocNamesTheLogosColors() {
        val rows = File(repo, "DESIGN.md").readLines().filter { it.startsWith("| `logo") }
        val named = rows.associate { row ->
            val (name, value) = Regex("`([^`]+)`").findAll(row).map { it.groupValues[1] }.take(2).toList()
            name to "#FF" + value.removePrefix("#").uppercase()
        }
        assertEquals(colors, named)
    }

    @Test
    fun theLogoIsEasyToSee_whereTheMarkShows_inBothThemes() {
        val logo = Color(colors.getValue("logo").removePrefix("#").toLong(16))
        for ((theme, page) in listOf("light" to LightMultiColors, "dark" to DarkMultiColors)) {
            for ((where, behind) in listOf("canvas" to page.canvas, "raised" to page.raised)) {
                val ratio = contrast(logo, behind)
                assertTrue("logo on $where in $theme is $ratio:1", ratio >= 3)
            }
        }
    }

    @Test
    fun theAppIconsLogoStaysInTheMiddle_whereNoIconShapeCutsIt() {
        val reach = outline(paths.getValue("logo_arrow")).maxOf { it.distanceTo(MIDDLE) }
        assertEquals("How far the logo reaches on its 100 × 100 grid", 47.0, reach, 0.1)

        // An app icon's layer is 108 dp, and no shape that a phone gives its icons cuts what is within 33 dp of its middle.
        val icon = xml(File(res, "mipmap-anydpi/ic_launcher.xml"))
        for (layer in icon.all("inset")) {
            val inset = layer.android("inset").removeSuffix("%").toDouble() / 100
            val inIcon = reach / 100 * 108 * (1 - 2 * inset)
            assertTrue("${layer.android("drawable")} reaches $inIcon dp from the middle", inIcon <= 33)
        }
    }

    private fun xml(file: File): Element = DocumentBuilderFactory.newInstance()
        .apply { isNamespaceAware = true }
        .newDocumentBuilder()
        .parse(file)
        .documentElement

    private fun Element.all(tag: String): List<Element> =
        getElementsByTagName(tag).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }

    private fun Element.android(name: String): String = getAttributeNS("http://schemas.android.com/apk/res/android", name)

    /** The five arrows of one of the app's drawings, by how far each is turned round the middle. */
    private fun arrows(drawable: String): Map<Int, Element> {
        val arrows = xml(File(res, "drawable/$drawable")).all("group")
        assertEquals(TURNS, arrows.map { it.android("rotation").toInt() })
        for (arrow in arrows) assertEquals("50" to "50", arrow.android("pivotX") to arrow.android("pivotY"))
        return TURNS.zip(arrows).toMap()
    }

    /** Whether the left half of the head of the arrow at [turn]° faces the top left, where the light comes from, more than the right half does. */
    private fun leftFacesTheTopLeft(turn: Int) = Math.toRadians(turn.toDouble()).let { cos(it) + sin(it) > 0 }

    private fun assertSameGradient(ours: Element, colors: List<Pair<String, String>>, theirs: Element) {
        val name = theirs.getAttribute("id")
        for ((android, inSvg) in mapOf("startX" to "x1", "startY" to "y1", "endX" to "x2", "endY" to "y2")) {
            assertEquals("$name's $android", ours.android(android), theirs.getAttribute(inSvg))
        }
        val stops = theirs.all("stop")
        assertEquals("$name's colors", colors.map { it.first }, stops.map { it.getAttribute("offset") })
        for ((color, stop) in colors.map { it.second }.zip(stops)) {
            assertSameColor("$name's color", color, stop.getAttribute("stop-color"), stop.getAttribute("stop-opacity"))
        }
    }

    /** Checks that [ours], #AARRGGBB or one of the logo's colors, is the color that an SVG gives in two parts. */
    private fun assertSameColor(what: String, ours: String, color: String, opacity: String) {
        val argb = colors[ours.removePrefix("@color/")] ?: ours
        assertEquals(what, "#" + argb.drop(3).lowercase(), color)
        assertEquals("$what: how much of it shows", argb.substring(1, 3).toInt(16) / 255f, opacity.ifEmpty { "1" }.toFloat(), 0.003f)
    }

    private data class Point(val x: Double, val y: Double) {

        fun distanceTo(other: Point) = hypot(x - other.x, y - other.y)

        fun turned(degrees: Int): Point {
            val angle = Math.toRadians(degrees.toDouble())
            val (dx, dy) = x - MIDDLE.x to y - MIDDLE.y
            return Point(MIDDLE.x + dx * cos(angle) - dy * sin(angle), MIDDLE.y + dx * sin(angle) + dy * cos(angle))
        }
    }

    /** Points all along [path], at most 0.25 apart. It has only the commands that the arrow is made of: M, L, Q, A and Z. */
    private fun outline(path: String): List<Point> {
        val points = mutableListOf<Point>()
        fun follow(length: Double, at: (Double) -> Point) {
            val steps = ceil(length / 0.25).toInt()
            for (step in 1..steps) points += at(step.toDouble() / steps)
        }
        for ((command, rest) in Regex("([A-Z])([^A-Z]*)").findAll(path).map { it.destructured }) {
            val numbers = rest.split(" ").filter { it.isNotEmpty() }.map { it.toDouble() }
            val to = if (command == "Z") points.first() else Point(numbers[numbers.size - 2], numbers.last())
            if (command == "M") points += to
            val from = points.last()
            when (command) {
                "L", "Z" -> follow(from.distanceTo(to)) { Point(from.x + (to.x - from.x) * it, from.y + (to.y - from.y) * it) }
                "Q" -> {
                    val bend = Point(numbers[0], numbers[1])
                    fun mix(a: Double, b: Double, c: Double, t: Double) = (1 - t) * (1 - t) * a + 2 * (1 - t) * t * b + t * t * c
                    follow(from.distanceTo(bend) + bend.distanceTo(to)) { Point(mix(from.x, bend.x, to.x, it), mix(from.y, bend.y, to.y, it)) }
                }
                "A" -> {
                    // Less than half a circle, clockwise or not. Its middle is off the straight line between its ends.
                    val radius = numbers[0]
                    val way = if (numbers[4] == 1.0) 1 else -1
                    val ends = from.distanceTo(to)
                    val away = way * sqrt(radius * radius - ends * ends / 4) / ends
                    val middle = Point((from.x + to.x) / 2 - away * (to.y - from.y), (from.y + to.y) / 2 + away * (to.x - from.x))
                    val first = atan2(from.y - middle.y, from.x - middle.x)
                    val angle = (way * (atan2(to.y - middle.y, to.x - middle.x) - first)).mod(2 * PI)
                    follow(angle * radius) { Point(middle.x + radius * cos(first + way * angle * it), middle.y + radius * sin(first + way * angle * it)) }
                }
            }
        }
        return points
    }

    private companion object {
        val TURNS = listOf(0, 72, 144, 216, 288)
        val MIDDLE = Point(50.0, 50.0)
        const val LIT = "#29FFFFFF"
        const val SHADED = "#1F0C5A53"
    }
}
