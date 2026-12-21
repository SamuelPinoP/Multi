package com.example.multi.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Multi's logo (#844, #848) is one arrow turned five times round a hub, kept in
 * one place: `values/logo.xml`. These tests keep its other homes the same as that one:
 * the theme's colors, the app icon, the top bar's picture and DESIGN.md's
 * drawing, `docs/design/logo.svg`.
 */
class LogoTest {

    private val repo: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .firstOrNull { File(it, "DESIGN.md").isFile }
        ?: error("DESIGN.md not found above ${File("").absolutePath}")

    private val res = File(repo, "app/src/main/res")

    private val values = xml(File(res, "values/logo.xml"))

    private val arrow = values.all("string").single { it.getAttribute("name") == "logo_arrow" }.textContent

    private val hub = values.all("string").single { it.getAttribute("name") == "logo_hub" }.textContent

    private fun color(name: String) = values.all("color").single { it.getAttribute("name") == name }.textContent

    @Test
    fun theLogoIsTheSameInBothThemes_andItsResourcesHaveTheThemesColors() {
        for ((theme, colors) in listOf("light" to LightMultiColors, "dark" to DarkMultiColors)) {
            assertEquals("logo in $theme", color("logo"), colors.logo.toHexString())
            assertEquals("logo_ground in $theme", color("logo_ground"), colors.logoGround.toHexString())
        }
    }

    @Test
    fun theAppIconIsTheLogo_andThemedIconsGetItsArrows() {
        val manifest = xml(File(repo, "app/src/main/AndroidManifest.xml")).all("application").single()
        assertEquals("@mipmap/ic_launcher", manifest.android("icon"))

        val icon = xml(File(res, "mipmap-anydpi/ic_launcher.xml"))
        assertEquals("@color/logo_ground", icon.all("background").single().android("drawable"))
        assertEquals("@drawable/ic_launcher_foreground", icon.all("foreground").single().android("drawable"))
        assertEquals("@drawable/ic_launcher_foreground", icon.all("monochrome").single().android("drawable"))
    }

    @Test
    fun everyDrawingOfTheLogo_isTheSameArrowTurnedFiveTimes_roundTheSameHub() {
        for (drawing in listOf("drawable/ic_logo.xml", "drawable/ic_launcher_foreground.xml")) {
            val turns = xml(File(res, drawing)).all("group").filter { it.android("pivotX").isNotEmpty() }
            assertEquals(drawing, listOf("0", "72", "144", "216", "288"), turns.map { it.android("rotation") })
            for (turn in turns) {
                assertEquals(drawing, "50" to "50", turn.android("pivotX") to turn.android("pivotY"))
                val path = turn.all("path").single()
                assertEquals(drawing, "@string/logo_arrow", path.android("pathData"))
                assertEquals(drawing, "@color/logo", path.android("fillColor"))
            }
            val paths = xml(File(res, drawing)).all("path")
            assertEquals("$drawing: five arrows and the hub", 6, paths.size)
            val middle = paths.single { it.android("pathData") == "@string/logo_hub" }
            assertEquals(drawing, "@color/logo", middle.android("fillColor"))
        }

        val (arrows, middle) = xml(File(repo, "docs/design/logo.svg")).all("path").partition { it.hasAttribute("transform") }
        assertEquals(listOf(0, 72, 144, 216, 288).map { "rotate($it 50 50)" }, arrows.map { it.getAttribute("transform") })
        for (path in arrows) assertEquals("docs/design/logo.svg", arrow, path.getAttribute("d"))
        assertEquals("docs/design/logo.svg", hub, middle.single().getAttribute("d"))
        for (path in arrows + middle) {
            assertEquals("docs/design/logo.svg", color("logo"), "#FF" + path.getAttribute("fill").removePrefix("#").uppercase())
        }
    }

    @Test
    fun theAppIconsArrowsStayInTheMiddle_whereNoIconShapeCutsThem() {
        // The arrows reach 46 from the middle of their 100 × 100 grid. An app icon's layer is
        // 108 dp, and no shape that a phone gives its icons cuts what is within 33 dp of its middle.
        val layer = xml(File(res, "drawable/ic_launcher_foreground.xml")).all("group").first()
        val scale = layer.android("scaleX").toFloat()
        assertEquals("the same scale both ways", scale, layer.android("scaleY").toFloat())
        assertEquals("the middle, across", 54f, 50 * scale + layer.android("translateX").toFloat(), 0.01f)
        assertEquals("the middle, down", 54f, 50 * scale + layer.android("translateY").toFloat(), 0.01f)
        assertTrue("the arrows reach ${46 * scale} dp from the middle", 46 * scale <= 33f)
    }

    private fun xml(file: File): Element = DocumentBuilderFactory.newInstance()
        .apply { isNamespaceAware = true }
        .newDocumentBuilder()
        .parse(file)
        .documentElement

    private fun Element.all(tag: String): List<Element> =
        getElementsByTagName(tag).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }

    private fun Element.android(name: String): String = getAttributeNS("http://schemas.android.com/apk/res/android", name)

    private fun Color.toHexString() = "#%08X".format(toArgb())
}
