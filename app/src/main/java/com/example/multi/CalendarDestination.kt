package com.example.multi

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.util.LastCalendarPreferences

/** The plain month, [CalendarView]. */
@Composable
fun CalendarDestination(navigator: Navigator) {
    val context = LocalContext.current
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        LastCalendarPreferences.setLastCalendar(context, Screen.Calendar)
    }
    SegmentPage(title = "Calendar", onBack = navigator::back) {
        CalendarView()
    }
}
