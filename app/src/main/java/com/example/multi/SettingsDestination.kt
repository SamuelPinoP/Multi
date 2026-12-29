package com.example.multi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.aibar.AiBarPlace
import com.example.multi.ui.aibar.Spark
import com.example.multi.ui.components.LinkRow
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.components.SectionHeader
import com.example.multi.ui.components.SegmentedControl
import com.example.multi.ui.components.SwitchRow
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen
import com.example.multi.ui.navigation.ScrollsToTopOnReselect
import com.example.multi.ui.navigation.ShellViewModel
import com.example.multi.ui.theme.MultiTheme

/**
 * The menu's Settings (#758): the theme, which can also follow the phone;
 * where the AI bar rests on pages, which brings a hidden bar back (#759);
 * whether the calendar shows tasks (#761); AI Multi, in a build that has its
 * address, and what is only on this phone, if anything is (#908); and which
 * version of Multi this is.
 */
@Composable
fun SettingsDestination(navigator: Navigator, shell: ShellViewModel) {
    val context = LocalContext.current
    val offersAccount = remember { ServiceLocator.provideAiMultiAccount(context) != null }
    val theme by shell.theme.collectAsStateWithLifecycle()
    val aiBar by shell.aiBar.collectAsStateWithLifecycle()
    val calendarTasks by shell.calendarTasks.collectAsStateWithLifecycle()
    val apart by shell.apart.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    ScrollsToTopOnReselect(scrollState)
    SegmentPage(title = "Settings", onBack = navigator::back) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp)),
        ) {
            SectionHeader("Appearance")
            MultiCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Theme",
                        style = MultiTheme.typography.cardTitle,
                        color = MultiTheme.colors.ink,
                    )
                    SegmentedControl(
                        options = ThemeChoice.entries,
                        selected = theme,
                        onSelect = shell::choose,
                        label = { it.label },
                    )
                }
            }
            SectionHeader("AI bar", modifier = Modifier.padding(top = 8.dp))
            MultiCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Spark(18.dp)
                        Text(
                            text = "On pages",
                            style = MultiTheme.typography.cardTitle,
                            color = MultiTheme.colors.ink,
                        )
                    }
                    SegmentedControl(
                        options = AiBarPlace.entries,
                        selected = aiBar,
                        onSelect = shell::placeAiBar,
                        label = { it.label },
                    )
                    Text(
                        text = "When it’s hidden, the + in the tabs still adds a task.",
                        style = MultiTheme.typography.secondary,
                        color = MultiTheme.colors.muted,
                    )
                }
            }
            SectionHeader("Calendar", modifier = Modifier.padding(top = 8.dp))
            MultiCard(contentPadding = PaddingValues(0.dp)) {
                SwitchRow(
                    icon = Icons.Outlined.TaskAlt,
                    title = "Show tasks on the calendar",
                    detail = "On their due day",
                    checked = calendarTasks,
                    onCheckedChange = shell::showCalendarTasks,
                )
            }
            if (offersAccount) {
                SectionHeader("AI Multi", modifier = Modifier.padding(top = 8.dp))
                MultiCard(contentPadding = PaddingValues(0.dp)) {
                    Column {
                        LinkRow(
                            icon = Icons.Outlined.Cloud,
                            title = "AI Multi",
                            detail = "Sign in, and sync with your account",
                            onClick = { navigator.open(Screen.Account) },
                        )
                        if (apart > 0) {
                            HorizontalDivider(color = MultiTheme.colors.line)
                            LinkRow(
                                icon = Icons.Outlined.Smartphone,
                                title = "Only on this phone ($apart)",
                                detail = "Not in your account. Add it or delete it",
                                onClick = { navigator.open(Screen.OnlyHere) },
                            )
                        }
                    }
                }
            }
            SectionHeader("About", modifier = Modifier.padding(top = 8.dp))
            MultiCard {
                Column {
                    Text("AI Multi", style = MultiTheme.typography.cardTitle, color = MultiTheme.colors.ink)
                    Text(
                        text = "Version ${BuildConfig.VERSION_NAME}",
                        style = MultiTheme.typography.secondary,
                        color = MultiTheme.colors.muted,
                    )
                }
            }
        }
    }
}
