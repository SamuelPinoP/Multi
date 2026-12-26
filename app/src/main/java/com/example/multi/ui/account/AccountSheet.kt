package com.example.multi.ui.account

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.example.multi.R
import com.example.multi.ThemeChoice
import com.example.multi.data.account.AccountStatus
import com.example.multi.data.sync.SyncStatus
import com.example.multi.ui.components.AccountPicture
import com.example.multi.ui.components.MultiSheet
import com.example.multi.ui.components.NobodysPicture
import com.example.multi.ui.components.PicturePlace
import com.example.multi.ui.theme.MultiTheme

/** What the account sheet does ([AccountSheet]). */
class AccountSheetActions(
    val signIn: SignInActions,
    val onLogOut: () -> Unit,
    /** After the question about files that only this phone has: yes, and no. */
    val onLogOutAnyway: () -> Unit,
    val onStayLoggedIn: () -> Unit,
    /** Opens the AI Multi page, with what is waiting and why. */
    val onOpenPage: () -> Unit,
    val onTheme: (ThemeChoice) -> Unit,
    val onClose: () -> Unit,
)

/**
 * Who is signed in, how sync is going and how the app looks (#900), as AI
 * Multi's account-sheet.tsx has them in a phone's browser, at the same sizes.
 * For someone who isn't signed in, the same sheet says what signing in gives,
 * and has the three ways to do it. The name stays in place while the rest
 * scrolls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheet(state: AccountUiState, theme: ThemeChoice, actions: AccountSheetActions, sheetState: SheetState) {
    MultiSheet(onDismissRequest = actions.onClose, sheetState = sheetState) {
        AccountSheetContent(state, theme, actions)
    }
    if (state.onlyHere.isNotEmpty()) LogOutDialog(state.onlyHere, onConfirm = actions.onLogOutAnyway, onDismiss = actions.onStayLoggedIn)
}

@Composable
internal fun AccountSheetContent(state: AccountUiState, theme: ThemeChoice, actions: AccountSheetActions) {
    val status = state.status ?: return
    Column(Modifier.heightIn(max = LocalConfiguration.current.screenHeightDp.dp * MOST_OF_THE_SCREEN)) {
        Header(state, status, actions.onClose)
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 21.dp),
        ) {
            if (status is AccountStatus.Connected) {
                SyncRow(state, status, actions.onOpenPage)
            } else {
                HowToSignIn(state, status, actions.signIn)
            }
            Separator()
            ChoiceRow(R.drawable.ic_sun_moon, "Theme") {
                Choices(ThemeChoice.entries, selected = theme, onSelect = actions.onTheme, label = { it.label })
            }
            if (status is AccountStatus.Connected) {
                Separator()
                ActionRow(
                    icon = R.drawable.ic_log_out,
                    text = if (state.busyWith == AccountWork.SigningOut) "Logging out…" else "Log out",
                    enabled = !state.isBusy,
                    onClick = actions.onLogOut,
                )
            }
            LegalLinks(state.origin)
        }
    }
}

/** How much of the screen the sheet takes at most, before it scrolls. */
private const val MOST_OF_THE_SCREEN = 0.85f

/** Whose account it is, or that there's none, and ×. */
@Composable
private fun Header(state: AccountUiState, status: AccountStatus, onClose: () -> Unit) {
    val colors = MultiTheme.colors
    val person = (status as? AccountStatus.Connected)?.let { it.name ?: it.email }
    val (title, detail) = when (status) {
        is AccountStatus.Connected -> (person ?: "Signed in to AI Multi") to status.email.takeIf { it != person }
        AccountStatus.SignedOut -> "You're not signed in" to "Your work is only on this phone"
        AccountStatus.Disconnected -> "AI Multi signed this phone out" to "Your work is still on this phone"
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.padding(start = 20.dp, top = 8.dp, end = 8.dp, bottom = 14.dp),
    ) {
        if (status is AccountStatus.Connected) {
            AccountPicture(person, state.accountId, place = PicturePlace.ACCOUNT_SHEET)
        } else {
            NobodysPicture(PicturePlace.ACCOUNT_SHEET)
        }
        // A name has no limit: past half the screen it scrolls by itself, so the rows below stay in reach.
        Column(
            Modifier
                .weight(1f)
                .heightIn(max = LocalConfiguration.current.screenHeightDp.dp / 2)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = title,
                style = MultiTheme.typography.cardTitle.copy(
                    fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight(650), letterSpacing = (-0.01).em,
                ),
                color = colors.ink,
                modifier = Modifier.semantics {
                    heading()
                    if (person != null) contentDescription = "Account: $person"
                },
            )
            if (detail != null) {
                Text(detail, style = MultiTheme.typography.secondary.copy(fontSize = 13.5.sp, lineHeight = 19.sp), color = colors.muted)
            }
        }
        IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_x), contentDescription = "Close", tint = colors.muted, modifier = Modifier.size(20.dp))
        }
    }
}

/** How sync is going. TalkBack says it when it changes. */
@Composable
private fun SyncRow(state: AccountUiState, status: AccountStatus.Connected, onOpenPage: () -> Unit) {
    val colors = MultiTheme.colors
    val lastSynced = state.sync.syncedAt?.let { syncedText(LocalContext.current, it) }
    val line = syncLine(state.sync, status.canWrite, state.isPhoneFull, lastSynced)
    val (icon, tint) = when (line.look) {
        SyncLine.Look.DONE -> R.drawable.ic_circle_check to colors.success
        SyncLine.Look.RUNNING -> R.drawable.ic_refresh_cw to colors.muted
        SyncLine.Look.OFFLINE -> R.drawable.ic_cloud_off to colors.muted
        SyncLine.Look.PROBLEM -> R.drawable.ic_circle_alert to colors.danger
    }
    SheetRow(
        icon = icon,
        tint = tint,
        opens = line.opensPage,
        modifier = Modifier
            .then(if (line.opensPage) Modifier.clickable(role = Role.Button, onClick = onOpenPage) else Modifier)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
    ) {
        Column(Modifier.weight(1f)) {
            Text(line.title, style = rowText(), color = colors.ink)
            if (line.detail != null) Text(line.detail, style = MultiTheme.typography.secondary, color = colors.muted)
        }
    }
}

/** What signing in gives, and the three ways to do it. */
@Composable
private fun HowToSignIn(state: AccountUiState, status: AccountStatus, actions: SignInActions) {
    Text(
        text = if (status == AccountStatus.Disconnected) {
            "$WHY_SIGN_IN_ENDED Sign in again to see the same tasks, notes, projects and events here and on the web."
        } else {
            "Sign in to see the same tasks, notes, projects and events here and on the web."
        },
        style = MultiTheme.typography.body,
        color = MultiTheme.colors.ink,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
    )
    // Over the buttons, which then stay where they are.
    SignInNews(state, Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp))
    SheetSignInButtons(state, actions, Modifier.padding(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 10.dp))
}

@Composable
private fun rowText(): TextStyle = MultiTheme.typography.body.copy(lineHeight = 21.sp)

/** The sheet's rows: an icon, what they say, and an arrow when they open something. */
@Composable
private fun SheetRow(
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    tint: Color = MultiTheme.colors.muted,
    opens: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = 20.dp, vertical = 6.dp),
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        content()
        if (opens) {
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MultiTheme.colors.muted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun ActionRow(@DrawableRes icon: Int, text: String, enabled: Boolean, onClick: () -> Unit) {
    SheetRow(icon, Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)) {
        Text(text, style = rowText(), color = MultiTheme.colors.ink, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Separator() = Spacer(
    Modifier
        .padding(horizontal = 20.dp, vertical = 6.dp)
        .fillMaxWidth()
        .height(1.dp)
        .background(MultiTheme.colors.line),
)

/** One setting and its [choices], which go under its name where large text leaves a narrow phone no room beside it. */
@Composable
private fun ChoiceRow(@DrawableRes icon: Int, name: String, choices: @Composable () -> Unit) {
    val colors = MultiTheme.colors
    Layout(
        content = {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(icon), contentDescription = null, tint = colors.muted, modifier = Modifier.size(20.dp))
                Text(name, style = rowText(), color = colors.ink)
            }
            choices()
        },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .padding(horizontal = 20.dp, vertical = 6.dp),
    ) { (name, choices), constraints ->
        val label = name.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val control = choices.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val isBeside = label.width + 14.dp.roundToPx() + control.width <= constraints.maxWidth
        val inside = if (isBeside) maxOf(label.height, control.height) else label.height + 8.dp.roundToPx() + control.height
        val height = maxOf(inside, constraints.minHeight)
        val top = (height - inside) / 2
        layout(constraints.maxWidth, height) {
            label.placeRelative(0, if (isBeside) (height - label.height) / 2 else top)
            control.placeRelative(
                x = constraints.maxWidth - control.width,
                y = if (isBeside) (height - control.height) / 2 else top + inside - control.height,
            )
        }
    }
}

/**
 * Choices side by side, the picked one raised. Each is drawn 32 dp tall, or
 * more with large text, and takes taps 48 dp tall. TalkBack reads them as radio
 * buttons.
 */
@Composable
private fun <T> Choices(options: List<T>, selected: T, onSelect: (T) -> Unit, label: (T) -> String) {
    val colors = MultiTheme.colors
    Row(
        Modifier
            .background(colors.sunken, RoundedCornerShape(10.dp))
            .padding(3.dp)
            .selectableGroup(),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .then(if (isSelected) Modifier.raised(colors.surface, colors.line) else Modifier)
                    .clip(RoundedCornerShape(8.dp))
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(option) })
                    .heightIn(min = 32.dp)
                    .padding(horizontal = 11.dp),
            ) {
                Text(
                    text = label(option),
                    style = MultiTheme.typography.secondary.copy(fontWeight = FontWeight(if (isSelected) 600 else 500)),
                    color = if (isSelected) colors.ink else colors.muted,
                    maxLines = 1,
                )
            }
        }
    }
}

/** The picked choice's ground, with a hairline around it: outside of it, as a shadow is on the web. */
private fun Modifier.raised(ground: Color, line: Color) = drawBehind {
    val edge = 1.dp.toPx()
    drawRoundRect(line, Offset(-edge, -edge), Size(size.width + 2 * edge, size.height + 2 * edge), CornerRadius(8.dp.toPx() + edge))
    drawRoundRect(ground, cornerRadius = CornerRadius(8.dp.toPx()))
}

/** AI Multi's legal documents, small and last, like the links at the foot of a page. */
@Composable
private fun LegalLinks(origin: String) {
    val browser = LocalUriHandler.current
    Row(
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            // 5 dp into the row over it, as the web's negative margin does.
            .layout { links, constraints ->
                val placed = links.measure(constraints)
                val up = 5.dp.roundToPx()
                layout(placed.width, placed.height - up) { placed.placeRelative(0, -up) }
            },
    ) {
        listOf(Triple("Privacy", "Privacy Policy", "/privacy"), Triple("Terms", "Terms of Service", "/terms")).forEach { (text, name, path) ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    // Nothing happens on a phone without a browser.
                    .clickable(role = Role.Button) { runCatching { browser.openUri(origin + path) } }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 9.dp),
            ) {
                Text(
                    text = text,
                    style = MultiTheme.typography.secondary,
                    color = MultiTheme.colors.muted,
                    modifier = Modifier.semantics { contentDescription = name },
                )
            }
        }
    }
}

/** Asks before the phone logs out with the files [onlyHere] that no other device has (#864). The sheet stays under it. */
@Composable
private fun LogOutDialog(onlyHere: List<String>, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MultiTheme.colors.raised,
        title = { Text("Log out of AI Multi?") },
        text = {
            Text(
                "No other device has ${listed(onlyHere)} yet. ${if (onlyHere.size == 1) "It stays" else "They stay"} on this phone, and " +
                    "other devices can only get ${if (onlyHere.size == 1) "it" else "them"} once you sign in here again."
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Log out") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** The first of the [names], as in "“a.jpg”, “b.pdf”, “c.zip” and 2 more". */
private fun listed(names: List<String>): String {
    val shown = names.take(NAMES_SHOWN).mapTo(mutableListOf()) { "“$it”" }
    if (names.size > NAMES_SHOWN) shown += "${names.size - NAMES_SHOWN} more"
    return if (shown.size == 1) shown.single() else shown.dropLast(1).joinToString() + " and " + shown.last()
}

private const val NAMES_SHOWN = 3

/** What can end the sign-in on AI Multi, which doesn't say which one it was. */
internal const val WHY_SIGN_IN_ENDED = "It was disconnected there, your password changed, or you were away for a long time."

@Preview(name = "Light", showBackground = true)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF202B2A, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Narrow, with large text", showBackground = true, widthDp = 320, fontScale = 2f)
@Composable
private fun AccountSheetPreview() {
    val nothing = AccountSheetActions(SignInActions({}, {}, {}), {}, {}, {}, {}, {}, {})
    MultiTheme {
        Column {
            listOf(AccountStatus.Connected(canWrite = true, name = "Ana Ruiz", email = "ana@example.com"), AccountStatus.SignedOut).forEach {
                val state = AccountUiState("ai-multi.example", it, offersGoogle = true, sync = SyncStatus(syncedAt = 0L), accountId = "ana")
                AccountSheetContent(state, ThemeChoice.SYSTEM, nothing)
            }
        }
    }
}
