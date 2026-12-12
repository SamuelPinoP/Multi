package com.example.multi

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.components.GradientDangerButton
import com.example.multi.ui.components.PrettyConfirmDialog
import com.example.multi.ui.events.EventTrashMessage
import com.example.multi.ui.events.EventTrashViewModel
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.theme.MultiTheme
import com.example.multi.util.openAddressInMaps
import kotlinx.coroutines.launch

/** The deleted events. */
@Composable
fun EventTrashDestination(navigator: Navigator) {
    val context = LocalContext.current
    val viewModel: EventTrashViewModel = viewModel(
        factory = EventTrashViewModel.factory(
            ServiceLocator.provideEventsRepository(context),
            ServiceLocator.provideEventReminders(context),
        ),
    )
    SegmentPage(title = "Trash", onBack = navigator::back) {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        val events = uiState.events
        val scope = rememberCoroutineScope()
        val snackbarHostState = remember { SnackbarHostState() }
        var showConfirm by remember { mutableStateOf(false) }

        uiState.message?.let { message ->
            LaunchedEffect(message) {
                viewModel.consumeMessage()
                // The screen's scope, not this effect's, so a newer message queues behind this one.
                scope.launch { snackbarHostState.showSnackbar(message.text()) }
            }
        }

        val primaryTint = MaterialTheme.colorScheme.primary
        val brandGradient = remember(primaryTint) {
            Brush.horizontalGradient(
                listOf(
                    lerp(primaryTint, Color.White, 0.12f),
                    lerp(primaryTint, Color.Black, 0.18f)
                )
            )
        }
        val brandBorder = Brush.horizontalGradient(
            listOf(Color.White.copy(alpha = 0.35f), Color.White.copy(alpha = 0.18f))
        )

        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                GradientDangerButton(
                    text = "Clear trash",
                    enabled = events.isNotEmpty(),
                    gradient = brandGradient,
                    borderBrush = brandBorder,
                    onClick = { showConfirm = true },
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(12.dp))

                TrashList(
                    items = events,
                    deletedTime = { it.deleted },
                    cardModifier = { Modifier.fillMaxWidth() },
                    onRestore = viewModel::restore,
                    onDelete = viewModel::deleteForever,
                ) { event ->
                    Text(event.title, style = MaterialTheme.typography.titleMedium)
                    if (event.description.isNotBlank()) {
                        Text(event.description)
                    }
                    event.date?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall)
                    }
                    event.address?.takeIf { it.isNotBlank() }?.let { addr ->
                        Text(
                            addr,
                            color = MultiTheme.colors.accent,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .padding(top = 4.dp)
                                .clickable { openAddressInMaps(context, addr) }
                        )
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 64.dp)
            )

            PrettyConfirmDialog(
                visible = showConfirm,
                title = "Clear event trash?",
                itemName = "event",
                count = events.size,
                onCancel = { showConfirm = false },
                onConfirm = {
                    showConfirm = false
                    viewModel.emptyTrash()
                }
            )
        }
    }
}

private fun EventTrashMessage.text(): String = when (this) {
    EventTrashMessage.Restored -> "Event restored."
    EventTrashMessage.DeletedForever -> "Deleted forever."
    EventTrashMessage.Emptied -> "Trash cleared."
    is EventTrashMessage.Error -> text
}

