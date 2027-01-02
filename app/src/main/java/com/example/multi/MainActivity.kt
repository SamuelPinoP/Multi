package com.example.multi

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.view.isEmpty
import androidx.core.view.isNotEmpty
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.MainViewModel
import com.example.multi.ui.navigation.MultiApp
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkedScreen
import com.example.multi.util.LastVisitedPreferences
import com.example.multi.util.SignInOfferPreferences
import com.example.multi.util.forgetUse
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * The app's only activity. It hosts [MultiApp], the tabs, the menu and the
 * navigation graph with every screen, and hands it the screen to open on,
 * which [MainViewModel] chooses, and the ones that the widget and the
 * notifications ask for while the app is open
 * ([com.example.multi.ui.navigation.linkIntent]).
 */
class MainActivity : ComponentActivity() {

    /** Screens asked for while the app is open. */
    private val links = Channel<Screen>(Channel.UNLIMITED)

    private val viewModel: MainViewModel by viewModels {
        viewModelFactory {
            initializer {
                val context = applicationContext
                // From Recents, Android opens the app with its last link again, which may be an old reminder's.
                val isFromRecents = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
                MainViewModel(
                    link = if (isFromRecents) null else linkedScreen(intent.data),
                    lastRoute = LastVisitedPreferences.getLastRoute(context),
                    lastSection = LastVisitedPreferences.getLastSection(context),
                    notesRepository = ServiceLocator.provideNotesRepository(context),
                    eventsRepository = ServiceLocator.provideEventsRepository(context),
                    tasksRepository = ServiceLocator.provideTasksRepository(context),
                    isMakingAudioNote = { ServiceLocator.provideAudioNoteRecorder(context).isMakingNote },
                    account = ServiceLocator.provideAiMultiAccount(context),
                    isOfferAnswered = SignInOfferPreferences.isAnswered(context),
                    answerOffer = { SignInOfferPreferences.setAnswered(context) },
                    logOut = ServiceLocator.provideLogOut(context),
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // What was on the screens of whoever logged out doesn't come back (#909), also when Android had saved it before they did.
        super.onCreate(if (intent.getBooleanExtra(STARTS_OVER, false)) null else savedInstanceState)
        LastVisitedPreferences.forgetOnCrash(this)
        // The recordings that the last run of the app left unfinished can go to the other devices once this has finished them (#907).
        ServiceLocator.provideAudioNoteRecorder(this)
        scheduleDailyActivityReminder(this)
        enableEdgeToEdge()
        keepReachingUnderTheBars()
        // The navigation library opens any screen, with any arguments, that the activity's intent
        // names, and other apps can send this activity an intent: it only sees the app's own links.
        intent = Intent(intent).replaceExtras(null as Bundle?).apply { if (linkedScreen(data) == null) data = null }
        lifecycleScope.launch {
            viewModel.firstScreen.filterNotNull().first()
            val links = links.receiveAsFlow()
            setContent {
                val first by viewModel.firstScreen.collectAsStateWithLifecycle()
                MultiApp(first = checkNotNull(first), links = links, onNotNow = viewModel::declineOffer)
            }
        }
        drawOnceThereIsAScreen()
        lifecycleScope.launch { viewModel.loggedOut.collect { startOver() } }
        // Each time the app opens, and with each Try again, for the reminders that a restart of the phone left unset (#1018).
        val reminders = ServiceLocator.provideDueReminders(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { ServiceLocator.reading.tries.collect { reminders.setAgain() } }
        }
    }

    /**
     * Android 15 keeps the window of an activity that is made again while the person looks at it, as after logging out
     * (#909). It then makes room for its bars and the keyboard itself, and the screens, which do that too, hear of neither.
     */
    private fun keepReachingUnderTheBars() {
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val whatMakesRoom = findViewById<View>(android.R.id.content).parent as View
        whatMakesRoom.setOnApplyWindowInsetsListener { _, insets -> insets }
    }

    /** The person logged out, so the app opens as a new one does (#909), with nothing of theirs in its screens. */
    private fun startOver() {
        // The screens go first, with their view models still there. One may have closed with the work it was about, and
        // kept where the person was then.
        findViewById<ViewGroup>(android.R.id.content).removeAllViews()
        viewModelStore.clear()
        forgetUse(this, ServiceLocator.provideDraftStore(this))
        // As from its icon, not with the link that the app may have been opened with.
        intent = Intent.makeMainActivity(componentName).putExtra(STARTS_OVER, true)
        recreate()
    }

    /**
     * Holds the first frame until the first screen is there, so Android's start
     * screen stays instead of an empty page. Only a note takes a moment, while
     * the phone looks whether it still has it, and the first start, while it
     * looks whether it's signed in to AI Multi.
     */
    private fun drawOnceThereIsAScreen() {
        val content = findViewById<ViewGroup>(android.R.id.content)
        if (content.isNotEmpty()) return
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (content.isEmpty()) return false
                content.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
    }

    // With AI Multi, the app only talks when it is opened, a few seconds after something changes in it, when it is left with
    // something to send, when a push message says that something changed there (PushMessageService), and when there's a
    // connection again for what couldn't go or the app has ended before it sent something (SyncSendService), never on a timer.

    override fun onStart() {
        super.onStart()
        // Nothing goes out for this one while the last token still works (#740).
        val account = ServiceLocator.provideAiMultiAccount(this) ?: return
        lifecycleScope.launch { account.refresh() }
        ServiceLocator.provideAiMultiSync(this)?.onOpen()
    }

    override fun onStop() {
        super.onStop()
        // Turning the phone makes the activity again, and the person is still here.
        if (!isChangingConfigurations) ServiceLocator.provideAiMultiSync(this)?.onLeave()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        linkedScreen(intent.data)?.let {
            viewModel.hideOffer()
            links.trySend(it)
        }
    }

    private companion object {
        /** That the activity is made again with nothing of the one before. */
        const val STARTS_OVER = "startsOver"
    }
}
