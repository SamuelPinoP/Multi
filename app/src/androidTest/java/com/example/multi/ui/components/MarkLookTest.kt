package com.example.multi.ui.components

import android.content.Context
import android.util.Log
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.Density
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.drawToBitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.multi.R
import com.example.multi.SegmentPage
import com.example.multi.ui.navigation.AppMenu
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.PageChrome
import com.example.multi.ui.navigation.Section
import com.example.multi.ui.theme.MultiTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.roundToInt

/** Not kept: where the logo on the screen differs from its drawing (#871). */
@RunWith(AndroidJUnit4::class)
class MarkLookTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var screen: View

    private fun show(content: @Composable () -> Unit) = composeRule.setContent {
        screen = LocalView.current
        MultiTheme(darkTheme = false) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1f), content = content)
        }
    }

    private fun hex(c: Int) = Integer.toHexString(c)

    private fun look(where: String) {
        val exact = 28 * composeRule.density.density
        val side = exact.roundToInt()
        val mark = composeRule.onNodeWithContentDescription("AI Multi").fetchSemanticsNode().boundsInRoot
        val left = mark.left.roundToInt()
        val top = (mark.top + (mark.height - side) / 2).roundToInt()
        val software = composeRule.runOnIdle { screen.drawToBitmap() }
        val real = composeRule.onNodeWithContentDescription("AI Multi").captureToImage().asAndroidBitmap()
        Log.i("LOOK", "$where: density ${composeRule.density.density}, 28 dp is $exact px, side $side, mark $mark, left $left, top $top")
                for (size in listOf(side - 1, side, side + 1)) for (dx in -1..1) for (dy in -1..1) {
            val drawing = ApplicationProvider.getApplicationContext<Context>().getDrawable(R.drawable.logo)!!.mutate().toBitmap(size, size)
            for ((name, picture, x0, y0) in listOf(
                Shot("drawToBitmap", software, left, top),
                Shot("on the screen", real, 0, top - mark.top.roundToInt()),
            )) {
                var inside = 0; var insideMost = 0; var gaps = 0; var most = 0; var over12 = 0; var over5 = 0; var count = 0; val worst = mutableListOf<Pair<Int, String>>()
                for (y in 0 until size) for (x in 0 until size) {
                    val drawn = drawing.getPixel(x, y)
                    if (x in 1 until size - 1 && y in 1 until size - 1) {
                        val near = (-1..1).flatMap { a -> (-1..1).map { b -> drawing.getPixel(x + a, y + b) ushr 24 } }
                        val sx = x0 + x + dx; val sy = y0 + y + dy
                        if (near.all { it == 0 }) gaps++
                        if (near.all { it == 255 } && sx in 0 until picture.width && sy in 0 until picture.height) {
                            val seen = picture.getPixel(sx, sy); inside++
                            insideMost = maxOf(insideMost, listOf(16, 8, 0).maxOf { abs((drawn shr it and 255) - (seen shr it and 255)) })
                        }
                    }
                    if (drawn ushr 24 != 255) continue
                    val sx = x0 + x + dx; val sy = y0 + y + dy
                    if (sx !in 0 until picture.width || sy !in 0 until picture.height) continue
                    val seen = picture.getPixel(sx, sy)
                    val d = listOf(16, 8, 0).maxOf { abs((drawn shr it and 255) - (seen shr it and 255)) }
                    count++; if (d > most) most = d; if (d > 12) over12++; if (d > 5) over5++
                    worst += d to "($x,$y) drawn ${hex(drawn)} seen ${hex(seen)}"
                }
                if (dx == 0 && dy == 0 || insideMost < 40) Log.i("LOOK", "$where, $name, size $size, moved $dx,$dy: inside $insideMost of $inside, gaps $gaps; all most $most of 255, $over12 over 12, $over5 over 5, of $count; " +
                    worst.sortedByDescending { it.first }.take(6).joinToString { "${it.first} at ${it.second}" })
            }
        }
    }

    private data class Shot(val name: String, val picture: android.graphics.Bitmap, val x: Int, val y: Int)

    @Test
    fun topBar() {
        show { CompositionLocalProvider(LocalPageChrome provides PageChrome(isTopLevel = true)) { SegmentPage(title = "Notes", onBack = {}) {} } }
        look("top bar")
    }

    @Test
    fun menu() {
        show { AppMenu(current = Section.NOTES, offersAi = true, trashCount = 0, isDark = false, onOpen = {}, onSwitchTheme = {}, onClose = {}) }
        look("menu")
    }
}
