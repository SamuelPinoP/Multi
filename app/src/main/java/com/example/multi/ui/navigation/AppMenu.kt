package com.example.multi.ui.navigation

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.example.multi.LabelColor
import com.example.multi.R
import com.example.multi.ui.aibar.Spark
import com.example.multi.ui.components.AccountPicture
import com.example.multi.ui.components.MarkPlace
import com.example.multi.ui.components.MultiMark
import com.example.multi.ui.components.NobodysPicture
import com.example.multi.ui.components.PicturePlace
import com.example.multi.ui.components.UnreadBadge
import com.example.multi.ui.components.menuShadow
import com.example.multi.ui.components.projectColor
import com.example.multi.ui.components.raised
import com.example.multi.ui.theme.MultiTheme

/** What the menu does ([AppMenu]). It closes with each of them but [onShowPages]. */
class AppMenuActions(
    /** Opens one of the pages that the menu lists. */
    val onOpen: (Section) -> Unit,
    val onNewTask: () -> Unit,
    val onNewProject: () -> Unit,
    /** Opens the project with this ID. */
    val onOpenProject: (String) -> Unit,
    /** Opens the chat of the project with this ID. */
    val onOpenChat: (String) -> Unit,
    /** Shows the pages of the project with this ID under it, or hides them. */
    val onShowPages: (String, Boolean) -> Unit,
    val onOpenAccount: () -> Unit,
    val onClose: () -> Unit,
)

/** One of the menu's pages, under the name and the icon that it has on the web. */
private enum class MenuPage(val section: Section, @DrawableRes val icon: Int) {
    HOME(Section.HOME, R.drawable.ic_house),
    CHATS(Section.CHATS, R.drawable.ic_messages_square),
    TASKS(Section.TASKS, R.drawable.ic_square_check_big),
    CALENDAR(Section.CALENDAR, R.drawable.ic_calendar_days),
    NOTES(Section.NOTES, R.drawable.ic_notebook_pen),
    GOALS(Section.WEEKLY_GOALS, R.drawable.ic_target),
}

/** Between one row and the next, as on the web. */
private val RowGap = 2.dp

private val RowShape = RoundedCornerShape(8.dp)

/** As wide as the web's menu, which leaves some of the page to see on a narrow phone too. */
@Composable
internal fun menuWidth(): Dp = min(288.dp, LocalConfiguration.current.screenWidthDp.dp * 0.85f)

/** The web's border at the menu's right, which is a part of its width. */
private val MenuLine = 1.dp

/** Where the menu ends, as tall as the screen: its line, and its shadow on the page. */
@Composable
internal fun Modifier.menuEdge(): Modifier {
    val line = MultiTheme.colors.line
    return menuShadow().drawWithContent {
        drawContent()
        val width = MenuLine.toPx()
        drawRect(line, topLeft = Offset(size.width - width, 0f), size = Size(width, size.height))
    }
}

/**
 * The menu that ☰ slides in: AI Multi's app-shell.tsx in a phone's browser, at
 * the same sizes (#901). From the top: the mark and ×, New task and the AI's ✦,
 * which stay in place; the pages, with how many tasks are open and how many
 * chats have news, and the person's projects, which scroll; and at the bottom,
 * in place again, who is signed in and Trash, while it holds something.
 *
 * It lists the pages that the app has. The web's others come with their pages.
 *
 * @param current the section in front, which is the selected one.
 * @param openProjects the projects whose pages show under them.
 * @param offersAi whether this build has the AI page.
 * @param signedIn whom the last row shows, or null in a build without AI Multi's address, which has no accounts and has
 *   Settings there.
 */
@Composable
fun AppMenu(
    state: MenuState,
    current: Section,
    openProjects: Set<String>,
    offersAi: Boolean,
    signedIn: WhoIsSignedIn?,
    actions: AppMenuActions,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(end = MenuLine),
    ) {
        Top(isAiSelected = (current == Section.AI).takeIf { offersAi }, actions)
        Column(
            verticalArrangement = Arrangement.spacedBy(RowGap),
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 10.dp, end = 10.dp, bottom = 12.dp),
        ) {
            PageRow(MenuPage.HOME, current, actions)
            if (state.unreadChats != null) {
                PageRow(MenuPage.CHATS, current, actions, spokenCount = "${state.unreadChats} with new messages".takeIf { state.unreadChats > 0 }) {
                    UnreadBadge(state.unreadChats, isInMenu = true)
                }
            }
            PageRow(MenuPage.TASKS, current, actions, spokenCount = "${state.openTasks} open".takeIf { state.openTasks > 0 }) {
                Count(state.openTasks)
            }

            GroupLabel("Work")
            PageRow(MenuPage.CALENDAR, current, actions)
            PageRow(MenuPage.NOTES, current, actions)

            ProjectsLabel(actions)
            Projects(state, openProjects, actions)

            GroupLabel("Tools")
            PageRow(MenuPage.GOALS, current, actions)
        }
        HorizontalDivider(color = MultiTheme.colors.line)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            when (signedIn) {
                null -> SettingsButton(isSelected = current == Section.SETTINGS, onClick = { actions.onOpen(Section.SETTINGS) })
                // As tall as what comes in its place a moment later.
                WhoIsSignedIn.Unknown -> Spacer(Modifier.weight(1f).height(48.dp))
                else -> AccountButton(signedIn, actions.onOpenAccount)
            }
            if (state.trash > 0) TrashButton(state.trash, isSelected = current == Section.TRASH, onClick = { actions.onOpen(Section.TRASH) })
        }
    }
}

/**
 * The mark and ×, then New task and the AI's ✦.
 *
 * @param isAiSelected whether the AI page is in front, or null in a build without it.
 */
@Composable
private fun Top(isAiSelected: Boolean?, actions: AppMenuActions) {
    val colors = MultiTheme.colors
    Column(Modifier.padding(start = 10.dp, top = 12.dp, end = 10.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 6.dp, end = 2.dp)) {
            MultiMark(Modifier.weight(1f), MarkPlace.MENU)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(32.dp)
                    .clip(RowShape)
                    .clickable(role = Role.Button, onClick = actions.onClose),
            ) {
                Icon(painterResource(R.drawable.ic_x), contentDescription = "Close the menu", tint = colors.muted, modifier = Modifier.size(16.dp))
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .padding(top = 14.dp)
                .height(IntrinsicSize.Min),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .clip(RowShape)
                    .background(colors.accent)
                    .clickable(role = Role.Button, onClick = actions.onNewTask)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Icon(painterResource(R.drawable.ic_plus), contentDescription = null, tint = colors.accentInk, modifier = Modifier.size(16.dp))
                Text(
                    text = "New task",
                    style = rowText(isSelected = true),
                    color = colors.accentInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isAiSelected != null) AiTile(isAiSelected, onClick = { actions.onOpen(Section.AI) })
        }
    }
}

/** The way to the AI page: its ✦ on a tile, as on the web. */
@Composable
private fun AiTile(isSelected: Boolean, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .width(50.dp)
            .fillMaxHeight()
            .clip(RowShape)
            .background(if (isSelected) colors.accent.copy(alpha = 0.1f).compositeOver(colors.accentSoft) else colors.accentSoft)
            .border(if (isSelected) 2.dp else 1.dp, if (isSelected) colors.accent else colors.accent.copy(alpha = 0.2f), RowShape)
            .selectable(selected = isSelected, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "AI" },
    ) {
        Spark(18.dp)
    }
}

@Composable
private fun rowText(isSelected: Boolean = false): TextStyle =
    MultiTheme.typography.body.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight(if (isSelected) 600 else 400))

/** One of the menu's pages. TalkBack reads its [count] as [spokenCount]: "Tasks, 16 open". */
@Composable
private fun PageRow(
    page: MenuPage,
    current: Section,
    actions: AppMenuActions,
    spokenCount: String? = null,
    count: @Composable () -> Unit = {},
) {
    val colors = MultiTheme.colors
    val isSelected = page.section == current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isSelected) Modifier.raised(colors.surface, colors.line) else Modifier)
            .clip(RowShape)
            .selectable(selected = isSelected, onClick = { actions.onOpen(page.section) })
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Icon(
            painterResource(page.icon),
            contentDescription = null,
            tint = if (isSelected) colors.accent else colors.muted,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = page.section.label,
            style = rowText(isSelected),
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { if (spokenCount != null) contentDescription = "${page.section.label}, $spokenCount" },
        )
        count()
    }
}

/** How many tasks are open, or nothing for none. TalkBack hears it in the row's name. */
@Composable
private fun Count(count: Int) {
    if (count == 0) return
    Text(
        text = count.toString(),
        style = MultiTheme.typography.numbers.copy(fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight(400)),
        color = MultiTheme.colors.muted,
        modifier = Modifier.clearAndSetSemantics {},
    )
}

/** The name of a group of rows, such as WORK, in capitals. It's a heading, unless the button that it's in is. */
@Composable
private fun GroupLabel(text: String, isHeading: Boolean = true) {
    Text(
        text = text.uppercase(),
        style = MultiTheme.typography.label.copy(fontWeight = FontWeight(600), letterSpacing = 0.08.em),
        color = MultiTheme.colors.muted,
        modifier = Modifier
            .then(if (isHeading) Modifier.semantics(mergeDescendants = true) { heading() } else Modifier)
            .padding(start = 10.dp, top = 16.dp, end = 10.dp, bottom = 4.dp)
            .semantics { contentDescription = text },
    )
}

/** PROJECTS, which opens the page with all of them, and the + that starts a new one. */
@Composable
private fun ProjectsLabel(actions: AppMenuActions) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            contentAlignment = Alignment.CenterStart,
            modifier = Modifier
                .weight(1f)
                .clip(RowShape)
                .clickable(role = Role.Button, onClick = { actions.onOpen(Section.PROJECTS) })
                .semantics { heading() }
                .heightIn(min = 38.dp),
        ) {
            GroupLabel(Section.PROJECTS.label, isHeading = false)
        }
        // Drawn as on the web, and as tall as the row to tap.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(38.dp)
                .clip(RowShape)
                .clickable(role = Role.Button, onClick = actions.onNewProject)
                .padding(top = 12.dp),
        ) {
            Icon(
                painterResource(R.drawable.ic_plus),
                contentDescription = "Create a project",
                tint = MultiTheme.colors.muted,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/** The active projects, and the way to the others when there are more than fit. */
@Composable
private fun Projects(state: MenuState, openProjects: Set<String>, actions: AppMenuActions) {
    val projects = state.projects ?: return
    if (projects.isEmpty()) {
        QuietRow("No projects yet. Create one", weight = 400, onClick = actions.onNewProject)
        return
    }
    val somePages = projects.any { it.unreadChat != null }
    projects.forEach { project ->
        ProjectRow(project, isOpen = project.uuid in openProjects, hasRoomForArrow = somePages, actions)
    }
    if (state.activeProjects > projects.size) {
        QuietRow("All ${state.activeProjects} projects", weight = 500, onClick = { actions.onOpen(Section.PROJECTS) })
    }
}

/** A smaller row in `muted`, at the end of the projects. */
@Composable
private fun QuietRow(text: String, weight: Int, onClick: () -> Unit) {
    Text(
        text = text,
        // The web's text-xs, whose lines are a third taller than its letters.
        style = MultiTheme.typography.small.copy(fontWeight = FontWeight(weight), lineHeight = (12.5f * 4 / 3).sp),
        color = MultiTheme.colors.muted,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RowShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

/**
 * A project: its color, its name, a dot when its chat has news, and how many of
 * its tasks are open. TalkBack reads "Website relaunch, 7 open tasks, 1 unread
 * chat message". The arrow shows its pages under it: its chat, for now.
 *
 * @param hasRoomForArrow whether any of the projects has the arrow, so that their numbers stay in line.
 */
@Composable
private fun ProjectRow(project: MenuProject, isOpen: Boolean, hasRoomForArrow: Boolean, actions: AppMenuActions) {
    val colors = MultiTheme.colors
    val unread = project.unreadChat ?: 0
    val name = listOfNotNull(
        project.name,
        "${project.openTasks} open ${if (project.openTasks == 1) "task" else "tasks"}".takeIf { project.openTasks > 0 },
        "$unread unread chat ${if (unread == 1) "message" else "messages"}".takeIf { unread > 0 && !isOpen },
    ).joinToString(", ")
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .clip(RowShape)
                    .clickable(role = Role.Button, onClick = { actions.onOpenProject(project.uuid) })
                    .padding(start = 10.dp, top = 6.dp, end = if (hasRoomForArrow) 0.dp else 10.dp, bottom = 6.dp),
            ) {
                Spacer(
                    Modifier
                        .padding(horizontal = 4.dp)
                        .size(8.dp)
                        .background(projectColor(project.uuid, project.color), RoundedCornerShape(3.dp)),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = project.name,
                        style = rowText(),
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .semantics { contentDescription = name },
                    )
                    if (unread > 0 && !isOpen) Spacer(Modifier.size(6.dp).background(colors.accent, CircleShape))
                }
                Count(project.openTasks)
            }
            when {
                project.unreadChat != null -> Arrow(project, isOpen, onClick = { actions.onShowPages(project.uuid, !isOpen) })
                hasRoomForArrow -> Spacer(Modifier.width(32.dp))
            }
        }
        if (project.unreadChat != null) {
            AnimatedVisibility(
                visible = isOpen,
                enter = expandVertically(tween(OPEN_MS, easing = EaseOut)) + fadeIn(tween(OPEN_MS, easing = EaseOut)),
                exit = shrinkVertically(tween(OPEN_MS, easing = EaseOut)) + fadeOut(tween(OPEN_MS, easing = EaseOut)),
            ) {
                ProjectPages(unread, onOpenChat = { actions.onOpenChat(project.uuid) })
            }
        }
    }
}

/** How long a project's pages take to open or close, as on the web. */
private const val OPEN_MS = 200

@Composable
private fun Arrow(project: MenuProject, isOpen: Boolean, onClick: () -> Unit) {
    val turn by animateFloatAsState(if (isOpen) 90f else 0f, tween(OPEN_MS), label = "arrow")
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(32.dp)
            .clip(RowShape)
            .clickable(role = Role.Button, onClickLabel = if (isOpen) "Hide pages" else "Show pages", onClick = onClick)
            .semantics {
                contentDescription = "${project.name} pages"
                stateDescription = if (isOpen) "Shown" else "Hidden"
            },
    ) {
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MultiTheme.colors.muted.copy(alpha = 0.7f),
            modifier = Modifier
                .size(14.dp)
                .rotate(turn),
        )
    }
}

/** A project's pages, along a line under its color. */
@Composable
private fun ProjectPages(unreadChat: Int, onOpenChat: () -> Unit) {
    val colors = MultiTheme.colors
    Column(
        Modifier
            .padding(start = 18.dp)
            .drawWithContent {
                drawContent()
                drawRect(colors.line, size = Size(1.dp.toPx(), size.height))
            }
            .padding(start = 9.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClick = onOpenChat)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Icon(painterResource(R.drawable.ic_messages_square), contentDescription = null, tint = colors.muted, modifier = Modifier.size(14.dp))
            Text(
                text = "Chat",
                style = MultiTheme.typography.secondary.copy(lineHeight = 19.5.sp),
                color = colors.muted,
                modifier = Modifier
                    .weight(1f)
                    .semantics { if (unreadChat > 0) contentDescription = "Chat, $unreadChat unread" },
            )
            UnreadBadge(unreadChat, isInMenu = true)
        }
    }
}

/**
 * Who is signed in, or that nobody is: AI Multi's account-button.tsx, at its
 * sizes. The words are the button's name. With big text on a narrow phone, Sign
 * in goes under them.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RowScope.AccountButton(who: WhoIsSignedIn, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    val person = who as? WhoIsSignedIn.Person
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .weight(1f)
            .clip(RowShape)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(4.dp),
    ) {
        if (person != null) {
            AccountPicture(person.name, person.accountId, place = PicturePlace.MENU)
        } else {
            NobodysPicture(PicturePlace.MENU)
        }
        FlowRow(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.weight(1f),
        ) {
            Column(Modifier.padding(end = 8.dp).align(Alignment.CenterVertically)) {
                Text(
                    text = if (person != null) person.name ?: "Your account" else "Not signed in",
                    style = rowText(isSelected = true),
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
}

/** In a build without accounts, whose account sheet would open Settings. */
@Composable
private fun RowScope.SettingsButton(isSelected: Boolean, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .weight(1f)
            .clip(RowShape)
            .selectable(selected = isSelected, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp),
    ) {
        Icon(
            painterResource(R.drawable.ic_settings),
            contentDescription = null,
            tint = if (isSelected) colors.accent else colors.muted,
            modifier = Modifier.size(16.dp),
        )
        Text(Section.SETTINGS.label, style = rowText(isSelected), color = colors.ink)
    }
}

/** Trash, while it holds something. The ⋯ of Notes opens it either way. */
@Composable
private fun TrashButton(count: Int, isSelected: Boolean, onClick: () -> Unit) {
    val colors = MultiTheme.colors
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(32.dp)
            .then(if (isSelected) Modifier.raised(colors.surface, colors.line) else Modifier)
            .clip(RowShape)
            .selectable(selected = isSelected, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (count == 1) "Trash, 1 item" else "Trash, $count items" },
    ) {
        Icon(
            painterResource(R.drawable.ic_trash_2),
            contentDescription = null,
            tint = if (isSelected) colors.accent else colors.muted,
            modifier = Modifier.size(16.dp),
        )
    }
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFEDF1F0, widthDp = 288, heightDp = 640)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF111918, widthDp = 288, heightDp = 640, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AppMenuPreview() {
    MultiTheme {
        AppMenu(
            state = MenuState(
                openTasks = 16,
                unreadChats = 1,
                trash = 3,
                projects = listOf(
                    MenuProject("site", "Website relaunch", LabelColor.TEAL.value, openTasks = 7, unreadChat = 2),
                    MenuProject("trip", "Trip to Lisbon", LabelColor.AMBER.value, openTasks = 4, unreadChat = 0),
                ),
                activeProjects = 2,
            ),
            current = Section.HOME,
            openProjects = setOf("site"),
            offersAi = true,
            signedIn = WhoIsSignedIn.Person("Maya Chen", "maya"),
            actions = AppMenuActions({}, {}, {}, {}, {}, { _, _ -> }, {}, {}),
        )
    }
}
