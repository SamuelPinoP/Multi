package com.example.multi.ui.navigation

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.get
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull

/** How long the page before stays at most. A page that takes longer shows what it has, such as that it's loading. */
private const val LONGEST_WAIT_MS = 1_000L

/**
 * Which page is on the screen while the app goes from one to another (#959).
 *
 * Between sections, as from tab to tab, the page before stays until the new one has all that it shows, and then makes
 * way for it from one frame to the next. The navigation library takes the page before away as soon as the new one is
 * there, so what stays is a picture of it. Inside a section, the pages slide over each other as they come ([slides]).
 *
 * @param graphics keeps the picture.
 */
internal class PageSwitch(private val controller: NavController, private val graphics: GraphicsContext) {

    /** The page on the screen, also when only its picture is left, or null before the app's first one. */
    var shown: NavBackStackEntry? by mutableStateOf(null)
        private set

    /** The page in front that doesn't have all that it shows yet, or null. */
    var awaited: NavBackStackEntry? by mutableStateOf(null)
        private set

    /** The pages that may be drawn: the one on the screen, and the one that it slides over or away from. */
    private var drawn by mutableStateOf(emptySet<String>())

    /** The pages that are there, which are two for a moment, and which of them have all that they show. */
    private val here = mutableSetOf<String>()
    private val whole = mutableSetOf<String>()

    /** The page on the screen and the ones below it, as they were when it came. */
    private var stack = emptySet<String>()

    private var picture: GraphicsLayer? = null

    init {
        controller.addOnDestinationChangedListener { _, _, _ ->
            // A page that's still there doesn't come again: Home, when Back follows right after a tap on a tab.
            controller.currentBackStackEntry?.takeIf { it.id in here }?.let { front ->
                if (front.id in whole) show(front) else awaited = front
            }
        }
    }

    /**
     * Whether [to] slides over [from], or [from] slides away from it, as pages do inside a section. The first page of
     * a section slides over nothing, nor does one that takes another one's place.
     */
    fun slides(from: NavBackStackEntry, to: NavBackStackEntry): Boolean {
        if (from.id !in here || from.id !in drawn) return false
        val isOpenedOverIt = controller.previousBackStackEntry?.id == from.id && !isTopLevel(to, controller)
        val isBelowIt = to.id in stack && (!isHome(to) || opensOverHome(from))
        return isOpenedOverIt || isBelowIt
    }

    /** [page] is there now, drawn or not. */
    fun comes(page: NavBackStackEntry) {
        here += page.id
        val before = shown
        when {
            before == null || (before.id !in here && picture == null) -> show(page)
            slides(from = before, to = page) -> {
                drawn += page.id
                show(page)
            }
            else -> awaited = page
        }
    }

    /** [page] has all that it shows: its list, or that there's nothing in it. */
    fun isWhole(page: NavBackStackEntry) {
        whole += page.id
        if (page.id == awaited?.id && page.id == controller.currentBackStackEntry?.id) show(page)
    }

    /** [page] isn't there any more. Without a picture of it, the new one shows as it is. */
    fun goes(page: NavBackStackEntry) {
        here -= page.id
        whole -= page.id
        if (page.id == shown?.id && picture == null) awaited?.let(::show)
    }

    /** Puts [page] on the screen, whole or not. */
    fun show(page: NavBackStackEntry) {
        if (page.id !in drawn) drawn = setOf(page.id)
        shown = page
        awaited = null
        stack = controller.navigatorProvider[ComposeNavigator::class].backStack.value.mapTo(mutableSetOf()) { it.id }
        dropPicture()
    }

    fun dropPicture() {
        picture?.let(graphics::releaseGraphicsLayer)
        picture = null
    }

    /** Whether [page] may be drawn now. */
    fun draws(page: NavBackStackEntry): Boolean = page.id in drawn

    /** For what holds the pages: draws them, or the picture of the one before for as long as the new one is [awaited]. */
    val holdsPages: Modifier = Modifier.drawWithContent {
        val before = if (awaited == null || !canTakePictures()) null else pictureOfPages()
        if (before == null) drawContent() else drawLayer(before)
    }

    /** The page before as it's drawn, or as it last was when it's gone. */
    private fun ContentDrawScope.pictureOfPages(): GraphicsLayer? {
        if (shown?.id in here) {
            val layer = picture ?: graphics.createGraphicsLayer().also { picture = it }
            layer.record { this@pictureOfPages.drawContent() }
        }
        return picture
    }

    /** Compose can't draw a layer without the graphics chip, and on Android 9 a page's own layers are emptied as it goes. */
    private fun ContentDrawScope.canTakePictures(): Boolean =
        drawContext.canvas.nativeCanvas.isHardwareAccelerated && Build.VERSION.SDK_INT != Build.VERSION_CODES.P
}

/** The [PageSwitch] of [controller]'s pages. */
@Composable
internal fun rememberPageSwitch(controller: NavController): PageSwitch {
    val graphics = LocalGraphicsContext.current
    val pages = remember(controller, graphics) { PageSwitch(controller, graphics) }
    DisposableEffect(pages) { onDispose { pages.dropPicture() } }
    LaunchedEffect(pages) {
        snapshotFlow { pages.awaited }.filterNotNull().collectLatest { page ->
            delay(LONGEST_WAIT_MS)
            if (pages.awaited == page) pages.show(page)
        }
    }
    return pages
}
