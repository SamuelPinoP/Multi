package com.example.multi

import android.Manifest
import android.os.Build
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.view.inspector.WindowInspector
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.descendants
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.multi.data.SharedDraftStore
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.aibar.AiBarPlace
import com.example.multi.ui.aibar.AiBarPreferences
import com.example.multi.ui.aibar.AiBarViewModel
import com.example.multi.ui.home.QUICK_ADD_BOX
import com.example.multi.util.LastVisitedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Typing faster than the app draws loses no letter (#766). Compose's test rule
 * has the app draw each letter before the next one comes, which hides this, so
 * these tests do without it.
 */
@RunWith(AndroidJUnit4::class)
class TypingFastTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val drafts = SharedDraftStore(context, DRAFTS_FILE)
    private lateinit var app: ActivityScenario<MainActivity>

    /** Where the phone has the bar, which the test puts back. */
    private val placeBefore = AiBarPreferences.place(context)

    @Before
    fun setUp() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        LastVisitedPreferences.forget(context)
        AiBarPreferences.setPlace(context, AiBarPlace.BAR)
        context.getSharedPreferences(DRAFTS_FILE, 0).edit().clear().commit()
        ServiceLocator.setDraftStore(drafts)
    }

    @After
    fun tearDown() {
        app.close()
        ServiceLocator.setDraftStore(null)
        AiBarPreferences.setPlace(context, placeBefore)
    }

    /** Opens the app, and waits until a box is ready to type in: the one called [name], or the one that has the focus anyway. */
    private fun openOn(name: String? = null) {
        app = ActivityScenario.launch(MainActivity::class.java)
        if (name != null) waitFor("\"$name\" isn't on the screen") { tap(name) }
        val keyboard = context.getSystemService(InputMethodManager::class.java)
        waitFor("No box is ready to type in") { keyboard.isAcceptingText }
    }

    /** Taps the box called [name], and says whether it was there. */
    private fun tap(name: String): Boolean {
        var isThere = false
        app.onActivity { activity ->
            val box = (activity.window.decorView as ViewGroup).descendants
                .filterIsInstance<ViewRootForTest>()
                .flatMap { it.semanticsOwner.getAllSemanticsNodes(mergingEnabled = true) }
                .firstOrNull { name in it.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } }
            isThere = box?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true
        }
        return isThere
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (!condition()) {
            if (SystemClock.uptimeMillis() > end) throw AssertionError(what)
            SystemClock.sleep(200)
        }
    }

    /**
     * Types [SENTENCE] without waiting for the app to show any of it, and returns what [box] has of it in the end.
     *
     * The keys go straight to the app's window. Through Android, they would go to the keyboard first, which is late on
     * a phone that has just started, and would leave the phone out of touch mode for the tests after this one.
     */
    private fun typeInto(box: String): String? {
        val keys = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(SENTENCE.toCharArray())
        instrumentation.runOnMainSync {
            val window = WindowInspector.getGlobalWindowViews().first { it.hasWindowFocus() }
            // A letter is two of them, its key going down and up, so some letters come before the one before them shows.
            keys.forEachIndexed { index, key -> window.postDelayed({ window.dispatchKeyEvent(key) }, index * KEY_MS) }
        }
        fun typed() = drafts.draft(box)?.get("text")
        val end = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (typed() != SENTENCE && SystemClock.uptimeMillis() < end) SystemClock.sleep(200)
        return typed()
    }

    @Test
    fun theAiBar_keepsEachLetter() {
        drafts.keep(AiBarViewModel.BOX, mapOf("open" to "true")) // The person left it open.
        openOn()

        assertEquals(SENTENCE, typeInto(AiBarViewModel.BOX))
    }

    @Test
    fun theQuickAddLine_keepsEachLetter() {
        openOn("Quick add a task")

        assertEquals(SENTENCE, typeInto(QUICK_ADD_BOX))
    }

    private companion object {
        const val DRAFTS_FILE = "typing-fast-test"
        const val KEY_MS = 5L
        const val SENTENCE = "The quick brown fox jumps over the lazy dog and then asks what else is due today"
    }
}
