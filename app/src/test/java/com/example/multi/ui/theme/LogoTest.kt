package com.example.multi.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The logo (#871) is one ribbon woven into five loops, kept in one place: `values/logo.xml`,
 * with its gradients in `color/`. These tests keep its other homes the same as that one: the
 * picture in color, the one in one color, the app icon, DESIGN.md's Logo section and its
 * drawing, `docs/design/logo.svg`.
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
    fun theLogoInColor_isTheRibbon_withAShadowAndALightAtEachOfItsFiveCrossings() {
        val logo = xml(File(res, "drawable/logo.xml"))
        val ribbon = "@color/logo_ribbon" to "@string/logo_ribbon"
        val crossing = listOf("@color/logo_shade" to "@string/logo_shade", "@color/logo_light" to "@string/logo_light")

        // The whole ribbon first: a shadow drawn before a loop would end up under it.
        assertEquals(listOf(ribbon) + List(5) { crossing }.flatten(), logo.all("path").map { it.drawn() })
        val turns = logo.all("group")
        assertEquals(TURNS, turns.map { it.android("rotation").toInt() })
        for (turn in turns) {
            assertEquals("50" to "50", turn.android("pivotX") to turn.android("pivotY"))
            assertEquals(crossing, turn.all("path").map { it.drawn() })
        }
    }

    @Test
    fun theLogoInOneColor_isTheRibbonWithWiderCuts() {
        val path = xml(File(res, "drawable/ic_logo.xml")).all("path").single()

        // Android tints it, so all that counts is that nothing in it is see-through.
        assertEquals("#FFFFFFFF" to "@string/logo_ribbon_one_color", path.drawn())
    }

    @Test
    fun theFiveLoopsAreRound_andAllTheSame() {
        for (name in listOf("logo_ribbon", "logo_ribbon_one_color")) {
            // The outside and the inside of each loop, from the top one on, clockwise.
            val circles = circles(paths.getValue(name)).filter { it.isMostOfACircle }.groupBy { it.radius }
            assertEquals(name, mapOf(19.0 to 5, 8.0 to 5), circles.mapValues { it.value.size })

            for ((radius, five) in circles) {
                for ((circle, turn) in five.zip(TURNS)) {
                    val angle = Math.toRadians(turn - 90.0)
                    val off = hypot(circle.x - (50 + 28 * cos(angle)), circle.y - (50 + 28 * sin(angle)))
                    // Numbers rounded too far move it: a loop is almost half a circle, so its middle hangs on the arc's ends.
                    assertTrue("$name: the loop at $turn°, radius $radius, is $off from its place", off < 0.05)
                }
            }
        }
    }

    @Test
    fun logoSvgIsTheSameDrawing_inTheSameColors() {
        val svg = xml(File(repo, "docs/design/logo.svg"))
        assertEquals(
            listOf("shade", "light", "ribbon").map { "url(#$it)" to paths.getValue("logo_$it") },
            svg.all("path").map { it.getAttribute("fill") to it.getAttribute("d") },
        )
        assertEquals(TURNS.map { "rotate($it 50 50)" }, svg.all("use").map { it.getAttribute("transform") })

        val gradients = svg.all("linearGradient").associateBy { it.getAttribute("id") }
        for (name in listOf("ribbon", "shade", "light")) {
            val ours = xml(File(res, "color/logo_$name.xml"))
            val theirs = gradients.getValue(name)
            for ((android, inSvg) in mapOf("startX" to "x1", "startY" to "y1", "endX" to "x2", "endY" to "y2")) {
                assertEquals("$name's $android", ours.android(android), theirs.getAttribute(inSvg))
            }
            val stops = theirs.all("stop")
            val items = ours.all("item")
            assertEquals("$name's colors", items.map { it.android("offset") }, stops.map { it.getAttribute("offset") })
            for ((item, stop) in items.zip(stops)) {
                val color = item.android("color").let { colors[it.removePrefix("@color/")] ?: it }
                val opacity = stop.getAttribute("stop-opacity").ifEmpty { "1" }.toFloat()
                assertEquals("$name's color", color.drop(3), stop.getAttribute("stop-color").removePrefix("#").uppercase())
                assertEquals("$name's opacity", color.substring(1, 3).toInt(16) / 255f, opacity, 0.003f)
            }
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
    fun theRibbonIsEasyToSee_whereTheMarkShows_inBothThemes() {
        val ribbon = color("logo")
        for ((theme, page) in listOf("light" to LightMultiColors, "dark" to DarkMultiColors)) {
            for ((where, behind) in listOf("canvas" to page.canvas, "raised" to page.raised)) {
                val ratio = contrast(ribbon, behind)
                assertTrue("logo on $where in $theme is $ratio:1", ratio >= 3)
            }
        }
    }

    @Test
    fun theAppIconsRibbonStaysInTheMiddle_whereNoIconShapeCutsIt() {
        // The ribbon reaches 47 from the middle of its 100 × 100 grid. An app icon's layer is
        // 108 dp, and no shape that a phone gives its icons cuts what is within 33 dp of its middle.
        val icon = xml(File(res, "mipmap-anydpi/ic_launcher.xml"))
        for (layer in icon.all("inset")) {
            val inset = layer.android("inset").removeSuffix("%").toFloat() / 100
            val reach = 47f / 100 * 108 * (1 - 2 * inset)
            assertTrue("${layer.android("drawable")} reaches $reach dp from the middle", reach <= 33f)
        }
    }

    private fun color(name: String) = Color(colors.getValue(name).removePrefix("#").toLong(16))

    private fun xml(file: File): Element = DocumentBuilderFactory.newInstance()
        .apply { isNamespaceAware = true }
        .newDocumentBuilder()
        .parse(file)
        .documentElement

    private fun Element.all(tag: String): List<Element> =
        getElementsByTagName(tag).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }

    private fun Element.android(name: String): String = getAttributeNS("http://schemas.android.com/apk/res/android", name)

    private class Circle(val radius: Double, val x: Double, val y: Double, val isMostOfACircle: Boolean)

    /** The circles that the arcs of [path] are parts of. It has only the commands that the ribbon is made of: M, L, A and Z. */
    private fun circles(path: String): List<Circle> {
        val circles = mutableListOf<Circle>()
        var x = 0.0
        var y = 0.0
        for ((command, rest) in Regex("([MLAZ])([^MLAZ]*)", RegexOption.IGNORE_CASE).findAll(path).map { it.destructured }) {
            // A path starts afresh, with an M, after each Z.
            if (command == "Z") continue
            val numbers = Regex("-?(\\d+\\.\\d+|\\.\\d+|\\d+)").findAll(rest).map { it.value.toDouble() }.toList()
            val isRelative = command[0].isLowerCase()
            val dx = numbers[numbers.size - 2] - if (isRelative) 0.0 else x
            val dy = numbers.last() - if (isRelative) 0.0 else y
            if (command.uppercase() == "A") {
                val radius = numbers[0]
                val isLarge = numbers[3] == 1.0
                val ends = hypot(dx, dy)
                // How far the circle's middle is from the straight line between the arc's ends, and on which side.
                val away = sqrt(maxOf(0.0, radius * radius - ends * ends / 4)) * if (isLarge == (numbers[4] == 1.0)) -1 else 1
                circles += Circle(radius, x + dx / 2 - away * dy / ends, y + dy / 2 + away * dx / ends, isLarge)
            }
            x += dx
            y += dy
        }
        return circles
    }

    /** The color and the shape of a path in an Android drawing. */
    private fun Element.drawn() = android("fillColor") to android("pathData")

    private companion object {
        val TURNS = listOf(0, 72, 144, 216, 288)
    }
}
