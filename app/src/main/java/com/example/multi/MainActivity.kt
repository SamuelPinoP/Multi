package com.example.multi

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.multi.ui.navigation.MultiApp
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.linkedScreen
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        linkedScreen(intent.data)?.let { links.trySend(it) }
    }
}
