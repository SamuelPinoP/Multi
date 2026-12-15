package com.example.multi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.ui.components.LinkRow
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.navigation.TrashCounts
import com.example.multi.ui.theme.MultiTheme
import kotlinx.coroutines.flow.StateFlow

/**
 * The menu's Trash (#758): the deleted notes and the deleted events, each
 * with how many there are, until one Trash lists them together (#764).
 */
@Composable
fun TrashDestination(navigator: Navigator, trash: StateFlow<TrashCounts>) {
    val counts by trash.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    ScrollsToTopOnReselect(scrollState)
    SegmentPage(title = "Trash", onBack = navigator::back) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp)),
        ) {
            Text(
                text = "Deleted items stay here for 30 days, then they're gone for good.",
                style = MultiTheme.typography.secondary,
                color = MultiTheme.colors.muted,
            )
            MultiCard(contentPadding = PaddingValues(0.dp)) {
                Column {
                    LinkRow(Icons.Outlined.Description, "Notes", { navigator.open(Screen.NoteTrash) }, count = counts.notes)
                    HorizontalDivider(color = MultiTheme.colors.line, modifier = Modifier.padding(start = 52.dp))
                    LinkRow(Icons.Outlined.Event, "Events", { navigator.open(Screen.EventTrash) }, count = counts.events)
                }
            }
        }
    }
}
