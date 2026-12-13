package com.example.multi.ui.account

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.multi.data.account.AccountStatus
import com.example.multi.ui.components.MultiCard
import com.example.multi.ui.theme.MultiTheme

/** The AI Multi page: whether this phone is connected, and the button that changes it. */
@Composable
fun AccountScreen(
    state: AccountUiState,
    onConnect: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val status = state.status ?: return
    val colors = MultiTheme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MultiCard {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (status) {
                    is AccountStatus.Connected -> {
                        Heading(Icons.Outlined.CloudDone, colors.accent, "Connected to AI Multi", state.address)
                        Text(
                            if (status.canWrite) {
                                "Multi may see and change your work on AI Multi."
                            } else {
                                "Multi may only see your work on AI Multi. To let it make changes, sign out and connect again."
                            },
                            style = MultiTheme.typography.body,
                        )
                        OutlinedButton(
                            onClick = onSignOut,
                            enabled = !state.isBusy,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) { Text(if (state.isBusy) "Signing out…" else "Sign out") }
                    }
                    AccountStatus.Disconnected -> {
                        Heading(Icons.Outlined.CloudOff, colors.warning, "AI Multi disconnected this phone", state.address)
                        Text("Connect again to use your AI Multi account here.", style = MultiTheme.typography.body)
                        ConnectButton(state.isBusy, onConnect)
                    }
                    AccountStatus.SignedOut -> {
                        Heading(Icons.Outlined.Cloud, colors.accent, "Use your AI Multi account", state.address)
                        Text(
                            "You sign in on AI Multi's own page, in your browser, so Multi never sees your password.",
                            style = MultiTheme.typography.body,
                        )
                        ConnectButton(state.isBusy, onConnect)
                    }
                }
                state.notice?.let { notice ->
                    Text(
                        text = notice.text(state.address),
                        style = MultiTheme.typography.secondary,
                        color = if (notice == AccountNotice.Cancelled) colors.muted else colors.danger,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
        Text(
            text = "Your notes, tasks, events and goals still stay on this phone. Syncing them comes later.",
            style = MultiTheme.typography.secondary,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun Heading(icon: ImageVector, tint: Color, title: String, address: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Column {
            Text(title, style = MultiTheme.typography.cardTitle, modifier = Modifier.semantics { heading() })
            Text(address, style = MultiTheme.typography.secondary, color = MultiTheme.colors.muted)
        }
    }
}

@Composable
private fun ConnectButton(isBusy: Boolean, onConnect: () -> Unit) {
    Button(
        onClick = onConnect,
        enabled = !isBusy,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) { Text(if (isBusy) "Connecting…" else "Connect to AI Multi") }
}

private fun AccountNotice.text(address: String) = when (this) {
    AccountNotice.Unreachable -> "Couldn't reach $address. Check your connection and try again."
    AccountNotice.Off -> "This AI Multi doesn't let the app sign in yet."
    AccountNotice.Busy -> "Too many tries. Wait a few minutes, then try again."
    AccountNotice.Expired -> "That sign-in ran out of time. Try again."
    AccountNotice.Failed -> "Something went wrong while signing in. Try again."
    AccountNotice.NoBrowser -> "Signing in needs a browser, such as Chrome, and this phone doesn't have one turned on."
    AccountNotice.Cancelled -> "Not connected: you closed AI Multi's page or tapped Cancel."
    AccountNotice.StillListed ->
        "Signed out here, but AI Multi couldn't be told. Also disconnect Multi on AI Multi, in Integrations › Connected apps."
}

@Preview(name = "Light", showBackground = true, backgroundColor = 0xFFF6F8F7)
@Preview(name = "Dark", showBackground = true, backgroundColor = 0xFF0A0F0E, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AccountScreenPreview() {
    MultiTheme {
        AccountScreen(AccountUiState("ai-multi.example", AccountStatus.SignedOut, notice = AccountNotice.Cancelled), {}, {})
    }
}
