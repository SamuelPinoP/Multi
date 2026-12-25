package com.example.multi.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.multi.ui.components.AccountPicture
import com.example.multi.ui.components.MultiMark
import com.example.multi.ui.components.NobodysPicture
import com.example.multi.ui.components.PicturePlace
import com.example.multi.ui.components.UnreadBadge
import com.example.multi.ui.theme.MultiTheme

/** The menu's items, in groups. Notes, which has no tab, comes after Calendar, as in AI Multi's menu (#897). */
private val MenuGroups = listOf(
    listOf(Section.HOME, Section.TASKS, Section.CALENDAR, Section.NOTES),
    listOf(Section.AI),
    listOf(Section.PROJECTS, Section.CHATS, Section.WEEKLY_GOALS, Section.TRASH),
    listOf(Section.SETTINGS),
)

private fun Section.menuIcon(): ImageVector = when (this) {
    Section.HOME -> Icons.Outlined.Home
    Section.TASKS -> Icons.Outlined.CheckBox
    Section.CALENDAR -> Icons.Outlined.CalendarMonth
    Section.NOTES -> Icons.Outlined.Description
    Section.AI -> Icons.Outlined.AutoAwesome
    Section.PROJECTS -> Icons.Outlined.Folder
    Section.CHATS -> Icons.Outlined.Forum
    Section.WEEKLY_GOALS -> Icons.Outlined.Flag
    Section.TRASH -> Icons.Outlined.Delete
    Section.SETTINGS -> Icons.Outlined.Settings
}

/**
 * The menu that ☰ slides in (#758): Multi's mark, the light and dark switch
 * and × in its header, then every section, with the [current] one selected,
 * the number of items in the trash, and the number of chats with news. Who is
 * signed in stays at the bottom while the sections scroll (#900).
 *
 * @param isDark whether the app shows its dark theme, so the switch offers the other one.
 * @param offersAi whether this build has the AI page.
 * @param unreadChats how many project chats have messages that the person hasn't seen, or null without Chats.
 * @param signedIn whom the last row shows, or null in a build without AI Multi's address, which has no accounts.
 * @param onOpenAccount opens the account sheet.
 */
@Composable
fun AppMenu(
    current: Section,
    offersAi: Boolean,
    trashCount: Int,
    unreadChats: Int?,
    isDark: Boolean,
    signedIn: WhoIsSignedIn?,
    onOpen: (Section) -> Unit,
    onOpenAccount: () -> Unit,
    onSwitchTheme: () -> Unit,
    onClose: () -> Unit,
) {
    val colors = MultiTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(start = 16.dp, end = 4.dp),
        ) {
            MultiMark(Modifier.weight(1f))
            IconButton(onClick = onSwitchTheme) {
                Icon(
                    imageVector = if (isDark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                    contentDescription = if (isDark) "Light theme" else "Dark theme",
                    tint = colors.ink,
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close the menu", tint = colors.ink)
            }
        }
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            MenuGroups.filter { offersAi || Section.AI !in it }.forEachIndexed { index, group ->
                if (index > 0) HorizontalDivider(color = colors.line, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                group.filter { it != Section.CHATS || unreadChats != null }.forEach { section ->
                    MenuItem(
                        icon = section.menuIcon(),
                        label = section.label,
                        selected = section == current,
                        spokenCount = when (section) {
                            Section.TRASH -> itemsText(trashCount)
                            Section.CHATS -> chatsText(unreadChats ?: 0)
                            else -> null
                        },
                        onClick = { onOpen(section) },
                    ) {
                        when (section) {
                            Section.TRASH -> TrashCount(trashCount)
                            Section.CHATS -> UnreadBadge(unreadChats ?: 0)
                            else -> Unit
                        }
                    }
                }
            }
        }
        if (signedIn != null && signedIn != WhoIsSignedIn.Unknown) AccountRow(signedIn, onOpenAccount)
    }
}

/**
 * Who is signed in, under a hairline at the bottom of the menu: AI Multi's
 * account-button.tsx, at its sizes. The words are the button's name.
 */
@Composable
private fun AccountRow(who: WhoIsSignedIn, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    val person = who as? WhoIsSignedIn.Person
    HorizontalDivider(color = colors.line)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(4.dp),
    ) {
        if (person != null) {
            AccountPicture(person.name, person.accountId, place = PicturePlace.MENU)
        } else {
            NobodysPicture(PicturePlace.MENU)
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = if (person != null) person.name ?: "Your account" else "Not signed in",
                style = MultiTheme.typography.cardTitle.copy(fontSize = 14.sp, lineHeight = 20.sp),
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (person != null) "Settings and theme" else "Only on this phone",
                style = MultiTheme.typography.tabLabel,
                color = colors.muted,
            )
        }
        if (person == null) {
            Surface(shape = CircleShape, color = colors.accentSoft, contentColor = colors.accent, modifier = Modifier.heightIn(min = 36.dp)) {
                SignInWords()
            }
        }
    }
}

/** "no items", "1 item" or "3 items", as TalkBack reads a count. */
private fun itemsText(count: Int): String = when (count) {
    0 -> "no items"
    1 -> "1 item"
    else -> "$count items"
}

/** "nothing new", "1 with new messages" or "3 with new messages", as TalkBack reads the number at Chats. */
private fun chatsText(unread: Int): String = if (unread == 0) "nothing new" else "$unread with new messages"

@Composable
private fun TrashCount(count: Int) {
    if (count == 0) return
    Text(
        text = count.toString(),
        style = MultiTheme.typography.numbers,
        color = MultiTheme.colors.muted,
        modifier = Modifier.clearAndSetSemantics {},
    )
}

/**
 * One of the menu's sections: at least 48 dp, `accent` on `accent-soft` while
 * it's in front. TalkBack reads a [count] as [spokenCount]: "Trash, 3 items".
 */
@Composable
private fun MenuItem(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    spokenCount: String?,
    onClick: () -> Unit,
    count: @Composable () -> Unit,
) {
    val colors = MultiTheme.colors
    val tint = if (selected) colors.accent else colors.muted
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.accentSoft else Color.Transparent)
            .selectable(selected = selected, onClick = onClick)
            .padding(horizontal = 12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(
            text = label,
            style = MultiTheme.typography.rowTitle,
            fontWeight = if (selected) FontWeight.SemiBold else null,
            color = if (selected) colors.accent else colors.ink,
            modifier = Modifier
                .weight(1f)
                // Here and not on the number, which an empty trash doesn't show.
                .semantics { if (spokenCount != null) contentDescription = "$label, $spokenCount" },
        )
        count()
    }
}
