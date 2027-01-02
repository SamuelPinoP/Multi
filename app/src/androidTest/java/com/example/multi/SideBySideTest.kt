package com.example.multi

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.arch.core.executor.ArchTaskExecutor
import androidx.arch.core.executor.DefaultTaskExecutor
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.core.graphics.Insets
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.screenAt
import com.example.multi.ui.navigation.section
import com.example.multi.util.LastVisitedPreferences
import com.example.multi.util.SignInOfferPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.openid.appauth.AuthorizationResponse
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.DayOfWeek
import java.util.concurrent.atomic.AtomicInteger

/**
 * Takes the pictures of the app's pages for the side-by-side check (#896), which compares them with AI Multi's web
 * app. It checks nothing itself, and skips itself unless that check starts it: `node scripts/side-by-side/run.mjs`
 * (CONTRIBUTING.md says how) gives it the file with the pages to open, who signs in, and the date and time.
 */
@RunWith(AndroidJUnit4::class)
class SideBySideTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test
    fun takesThePicturesOfTheApp() {
        val planFile = InstrumentationRegistry.getArguments().getString("sideBySide")
        assumeTrue("Only the side-by-side check (#896) runs this", planFile != null)
        val plan = JSONObject(shell("cat $planFile"))
        val folder = File(context.getExternalFilesDir(null), "side-by-side").apply {
            deleteRecursively()
            mkdirs()
        }
        ArchTaskExecutor.getInstance().setDelegate(Database)
        setClock(plan)
        fitTheScreen(plan.getInt("width"), plan.getInt("height"), plan.getInt("dpi"))
        plan.optString("session").takeIf { it.isNotEmpty() }?.let { signIn(plan, it) }
        addGoals(plan.getJSONArray("goals"))
        addSounds(plan.getJSONArray("sounds"))

        val problems = JSONObject()
        plan.getJSONArray("pictures").objects().forEach { page ->
            val name = page.getString("name")
            try {
                setClock(plan)
                val picture = picture(page, plan.getInt("width"), plan.getInt("height"))
                File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } catch (e: Throwable) { // A test's own failure is an Error. The other pages still get their picture.
                problems.put(name, (e.message ?: e.toString()).lineSequence().first())
            }
        }
        File(folder, "problems.json").writeText(problems.toString())
    }

    /** Opens [page] in an app that starts anew, and takes its picture, without the bars that Android draws around it. */
    private fun picture(page: JSONObject, width: Int, height: Int): Bitmap {
        forgetWhereThePersonWas()
        val route = page.getString("screen")
        SignInOfferPreferences.setAnswered(context, route != OFFER)
        SignInOfferPreferences.setCardPutAway(context, false) // SignInOfferAnswered did.
        if (route != OFFER) {
            val screen = checkNotNull(screenAt(route)) { "The app has no screen \"$route\"" }
            LastVisitedPreferences.setLastVisited(context, screen, screen.section())
        }
        return inTheApp { activity ->
            page.getJSONArray("steps").objects().forEach(::take)
            waitUntilNothingIsOverTheApp()
            val screen = stillPicture()
            val top = activity.androidsBars().top
            check(screen.width == width && screen.height >= top + height) { "The screen is ${screen.width} by ${screen.height} pixels" }
            Bitmap.createBitmap(screen, 0, top, width, height)
        }
    }

    /**
     * Opens the app, does [block] in it, and closes it for good. ActivityScenario would do that too, but with an
     * activity of its own in between, which takes longer than the app and now and then never comes.
     */
    private fun <T> inTheApp(block: (Activity) -> T): T {
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        composeRule.waitUntil("the app is open", TIMEOUT_MS) { activityIfInFront() != null }
        val activity = checkNotNull(activityIfInFront())
        composeRule.waitForIdle()
        try {
            return block(activity)
        } finally {
            instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
            composeRule.waitUntil("the app is closed", TIMEOUT_MS) { activity.isDestroyed }
        }
    }

    private fun activityIfInFront(): Activity? {
        var inFront: Activity? = null
        instrumentation.runOnMainSync {
            inFront = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()
        }
        return inFront
    }

    /** Makes the screen as large as the page that is compared, [width] by [height] pixels, plus the bars that Android draws around it. */
    private fun fitTheScreen(width: Int, height: Int, dpi: Int) {
        shell("wm density $dpi")
        var tries = 0
        while (true) {
            val (size, bars) = inTheApp { activity -> screen().let { it.width to it.height } to activity.androidsBars() }
            val wanted = width to height + bars.top + bars.bottom
            if (size == wanted) return
            check(tries++ < SIZE_TRIES) { "The screen stays $size pixels, not $wanted" }
            shell("wm size ${wanted.first}x${wanted.second}")
            SystemClock.sleep(500)
        }
    }

    /** How much of the screen the status bar and the bar for gestures take. */
    private fun Activity.androidsBars(): Insets =
        checkNotNull(ViewCompat.getRootWindowInsets(window.decorView)).getInsets(WindowInsetsCompat.Type.systemBars())

    /** Does one step on the page, such as {"tap": "New task"}. The web's side knows the same ones (web.mjs). */
    private fun take(step: JSONObject) {
        val what = step.keys().next()
        val words = step.getString(what)
        when (what) {
            "tap" -> tap(words)
            "type" -> composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextInput(words)
            "wait" -> find(words, hasText(words, substring = true) or hasContentDescription(words, substring = true))
            "scroll" -> {
                // What comes after that would make the page longer.
                stillPicture()
                scroll(step.getInt(what))
            }
            "message" -> {
                val message = hasText(words)
                composeRule.waitUntil("the page says \"$words\"", TIMEOUT_MS) { composeRule.onAllNodes(message).fetchSemanticsNodes().isNotEmpty() }
                // Its time stands still while a finger is on it.
                composeRule.onNode(message).performTouchInput { down(center) }
            }
            else -> error("There's no step \"$what\"")
        }
        composeRule.waitForIdle()
    }

    /** Presses what is called [name] exactly or, when nothing is, what has it in its name. */
    private fun tap(name: String) {
        fun called(inPart: Boolean) = hasClickAction() and (hasText(name, substring = inPart) or hasContentDescription(name, substring = inPart))
        find(name, called(inPart = true))
        val exact = composeRule.onAllNodes(called(inPart = false))
        val target = if (exact.fetchSemanticsNodes().isNotEmpty()) exact else composeRule.onAllNodes(called(inPart = true))
        // Not a touch, which would leave its ripple in the picture.
        target.onFirst().performSemanticsAction(SemanticsActions.OnClick)
    }

    /**
     * Waits for the [node] with these [words], and looks for it further down when the page has more than fits. Only
     * once the page is there, and bit by bit: the calendar gets more days at its end, so `performScrollToNode()` would
     * go on for ever after an event that came late.
     */
    private fun find(words: String, node: SemanticsMatcher) {
        fun isThere() = composeRule.onAllNodes(node).fetchSemanticsNodes().isNotEmpty()
        val end = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (!isThere()) {
            check(SystemClock.uptimeMillis() < end) { "The page has no \"$words\"" }
            stillPicture()
            if (!isThere()) runCatching { scroll(FURTHER_DP) }
        }
    }

    /** Scrolls what can scroll the furthest by so many dp. */
    private fun scroll(distance: Int) {
        val room = { node: SemanticsNode -> node.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.maxValue?.invoke() ?: 0f }
        val parts = composeRule.onAllNodes(hasScrollAction())
        val longest = parts.fetchSemanticsNodes().map(room).withIndex().maxByOrNull { it.value }
        checkNotNull(longest) { "Nothing on the page scrolls" }
        val pixels = distance * context.resources.displayMetrics.density
        parts[longest.index].performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, pixels) }
    }

    /** Without this, a message of Android's own, such as that another app isn't responding, would count as the app's. */
    private fun waitUntilNothingIsOverTheApp() {
        val end = SystemClock.uptimeMillis() + COVERED_MS
        while (true) {
            val inFront = instrumentation.uiAutomation.rootInActiveWindow?.packageName
            if (inFront == context.packageName) return
            check(SystemClock.uptimeMillis() < end) { "Over the app there's a window of $inFront" }
            SystemClock.sleep(100)
        }
    }

    /** The screen once nothing on it has changed for a moment: what comes from the database or from AI Multi is there. */
    private fun stillPicture(): Bitmap {
        composeRule.waitForIdle()
        var picture = screen()
        val end = SystemClock.uptimeMillis() + TIMEOUT_MS
        var since = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() - since < STILL_MS) {
            check(SystemClock.uptimeMillis() < end) { "The page still loads or changes after ${TIMEOUT_MS / 1000} seconds" }
            SystemClock.sleep(100)
            composeRule.waitForIdle()
            val next = screen()
            if (isLoading() || !next.sameAs(picture)) {
                picture = next
                since = SystemClock.uptimeMillis()
            }
        }
        return picture
    }

    /**
     * Whether the page was still getting something since the last look: from the database, or from AI Multi, as a chat
     * does. A circle turns until that's there, but pictures don't show it: without animations it stands still.
     */
    private fun isLoading(): Boolean =
        Database.wasBusy() or composeRule.onAllNodes(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)).fetchSemanticsNodes().isNotEmpty()

    /** Follows what the app reads and writes in its database. */
    private object Database : DefaultTaskExecutor() {
        private val underway = AtomicInteger()
        private val done = AtomicInteger()

        /** Whether it does anything, or has done since this was last asked. */
        fun wasBusy(): Boolean = (done.getAndSet(0) > 0) or (underway.get() > 0)

        override fun executeOnDiskIO(runnable: Runnable) {
            underway.incrementAndGet()
            super.executeOnDiskIO {
                try {
                    runnable.run()
                } finally {
                    done.incrementAndGet()
                    underway.decrementAndGet()
                }
            }
        }
    }

    private fun screen(): Bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot()).copy(Bitmap.Config.ARGB_8888, false)

    /** The app would open what was open when it last closed, such as the task sheet, with what was typed in it. */
    private fun forgetWhereThePersonWas() {
        listOf("drafts", "last_calendar_activity").forEach { context.getSharedPreferences(it, 0).edit().clear().commit() }
    }

    /** Signs in as the person whose [session] a browser has, as they do on AI Multi's page, and brings what's theirs. */
    private fun signIn(plan: JSONObject, session: String) = runBlocking {
        val account = checkNotNull(ServiceLocator.provideAiMultiAccount(context))
        val request = account.startSignIn()
        account.finishSignIn(AuthorizationResponse.Builder(request).fromUri(allow(request.toUri(), account.origin, "${plan.getString("cookie")}=$session")).build())
        val sync = checkNotNull(ServiceLocator.provideAiMultiSync(context))
        sync.sync()
        ServiceLocator.provideProjectChats(context)?.refreshChats()
        val tasks = ServiceLocator.provideTasksRepository(context).observeTasks().first()
        check(tasks.isNotEmpty() == plan.getBoolean("hasData")) { "After signing in there are ${tasks.size} tasks: ${sync.status.first()}" }
    }

    /** Says yes to the app's [question] on AI Multi's page. Gives back where that sends the browser: to the app, with a code. */
    private fun allow(question: Uri, address: String, cookie: String): Uri {
        val answer = Uri.Builder().apply {
            question.queryParameterNames.forEach { appendQueryParameter(it, question.getQueryParameter(it)) }
            appendQueryParameter("decision", "allow")
            appendQueryParameter("write", "on")
        }.build().encodedQuery.orEmpty()
        val connection = URL("$address/api/oauth/authorize").openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        connection.setRequestProperty("Cookie", cookie)
        connection.setRequestProperty("Origin", address)
        connection.outputStream.use { it.write(answer.toByteArray()) }
        val to = connection.getHeaderField("Location")
        check(to != null) { "AI Multi didn't let the app in: ${connection.responseCode}" }
        return to.toUri()
    }

    /** The goals are only on the phone, so they don't come from AI Multi: these are the web's made-up ones. */
    private fun addGoals(goals: JSONArray) = runBlocking {
        val repository = ServiceLocator.provideWeeklyGoalsRepository(context)
        goals.objects().forEach { goal ->
            val done = goal.getJSONArray("done").let { days -> List(days.length()) { DayOfWeek.valueOf(days.getString(it)).value % 7 } }
            val days = String(CharArray(7) { if (it in done) 'C' else '-' })
            repository.insert(WeeklyGoal(header = goal.getString("title"), frequency = goal.getInt("timesAWeek"), dayStates = days).withRemainingFromDays())
        }
    }

    /** The sounds of the recordings in a voice note, as if they had come from another device: AI Multi keeps none itself. */
    private fun addSounds(sounds: JSONArray) {
        val files = ServiceLocator.provideAttachedFiles(context)
        sounds.objects().forEach { sound ->
            val uuid = sound.getString("id")
            files.start(uuid).writeBytes(read("cat ${sound.getString("file")}"))
            files.finish(uuid)
        }
    }

    /** Sets the phone to the date and time that the web's pages show. It goes on from there. */
    private fun setClock(plan: JSONObject) {
        shell("cmd alarm set-time ${plan.getLong("now")}")
    }

    private fun shell(command: String): String = read(command).decodeToString()

    private fun read(command: String): ByteArray =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

    private companion object {
        /** Not a screen of the app's own, but what a new phone shows before them. */
        const val OFFER = "sign-in-offer"

        /** How often to ask for the right size. Not for how long: on a busy PC the app alone can take half a minute to open. */
        const val SIZE_TRIES = 10

        /** How far to scroll at once to look for something: less than a screen, so nothing is left out. */
        const val FURTHER_DP = 400

        /** Longer than any animation, and than the app needs to read its database. */
        const val STILL_MS = 600L

        /** Long enough for a window that comes and goes. One that stays spoils every page, so it's not longer. */
        const val COVERED_MS = 5_000L
    }
}
