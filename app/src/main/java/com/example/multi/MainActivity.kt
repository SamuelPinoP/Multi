package com.example.multi

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.navigation.MultiApp
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkedScreen
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/**
 * The app's only activity. It hosts [MultiApp], whose navigation graph has
 * every screen, and hands it the screens that the widget and the notifications
 * ask for ([com.example.multi.ui.navigation.linkIntent]).
 */
class MainActivity : ComponentActivity() {

    /** Screens asked for while the app is open. */
    private val links = Channel<Screen>(Channel.UNLIMITED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scheduleDailyActivityReminder(this)
        enableEdgeToEdge()
        val link = linkedScreen(intent.data)
        // The navigation library opens any screen, with any arguments, that the activity's intent
        // names, and other apps can send this activity an intent: it only sees the links above.
        intent = Intent(intent).replaceExtras(null as Bundle?).apply { if (link == null) data = null }
        // Once: an activity that Android brings back has its screens saved.
        val start = if (savedInstanceState == null) link else null
        setContent { MultiApp(start = start, links = links.receiveAsFlow()) }
    }

    // With AI Multi, the app only talks when it is opened, when it is left with something to send, and when a push message
    // says that something changed there (PushMessageService), never on a timer.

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
        linkedScreen(intent.data)?.let { links.trySend(it) }
    }
}
