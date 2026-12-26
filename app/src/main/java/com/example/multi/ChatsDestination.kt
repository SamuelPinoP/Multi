package com.example.multi

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.data.chats.ChatAvailability
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.chats.ChatsScreen
import com.example.multi.ui.chats.ChatsViewModel
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.navigation.Section
import com.example.multi.util.findActivity

/** The Chats page (#858), in the menu: the chats of the person's projects on AI Multi, which it asks for each time it opens. */
@Composable
fun ChatsDestination(navigator: Navigator) {
    val context = LocalContext.current
    val viewModel: ChatsViewModel = viewModel(factory = ChatsViewModel.factory(ServiceLocator.provideProjectChats(context)))
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    ScrollsToTopOnReselect(listState)
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.refresh() }
    if (uiState.availability == ChatAvailability.ON) AskForNotifications()
    SegmentPage(title = "Chats", onBack = navigator::back, isLoading = !uiState.isWhole) {
        ChatsScreen(
            state = uiState,
            onOpen = { navigator.open(Screen.Chat(it.projectId)) },
            onRetry = viewModel::refresh,
            onSignIn = LocalPageChrome.current.openAccount,
            onOpenProjects = { navigator.open(Section.PROJECTS) },
            listState = listState,
        )
    }
}

/**
 * Asks for the notifications of new messages when a page of chats opens. From
 * Android 13 on, they wait for the person's OK. Someone who has said no isn't
 * asked again here.
 */
@Composable
internal fun AskForNotifications() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        val name = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(context, name) == PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
        // Android says so after the first no. After the second one, it doesn't show its question any more.
        val saidNo = context.findActivity()?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, name) } ?: true
        if (!saidNo) permission.launch(name)
    }
}
