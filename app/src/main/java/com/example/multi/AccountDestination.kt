package com.example.multi

import android.content.ActivityNotFoundException
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.data.account.AccountStatus
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.account.AccountScreen
import com.example.multi.ui.account.AccountSheet
import com.example.multi.ui.account.AccountSheetActions
import com.example.multi.ui.account.AccountViewModel
import com.example.multi.ui.account.SignInActions
import com.example.multi.ui.account.SignInOffer
import com.example.multi.ui.account.SignInPage
import com.example.multi.ui.navigation.LocalPageChrome
import com.example.multi.ui.navigation.Navigator
import com.example.multi.ui.navigation.Screen

/** What syncs with AI Multi and how that is going (#741), opened from Settings and the account sheet. */
@Composable
fun AccountDestination(navigator: Navigator) {
    val viewModel = accountViewModel(checksConnection = true) ?: return
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SegmentPage(title = "AI Multi", onBack = navigator::back, isLoading = uiState.status == null) {
        AccountScreen(
            state = uiState,
            onSignIn = LocalPageChrome.current.openAccount,
            onUpload = viewModel::upload,
            onOpenOnlyHere = { navigator.open(Screen.OnlyHere) },
        )
    }
}

/**
 * The account sheet (#900), over whatever page is in front while it's [isOpen]:
 * signing in to AI Multi, which closes it, and out (#740), how sync is going,
 * and the [theme].
 *
 * @param onOpenPage opens the AI Multi page, with what is waiting and why.
 * @param onSignedIn closes it once they've signed in on it, so that they're back on the page it's over (#902).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSheetHost(
    isOpen: Boolean,
    theme: ThemeChoice,
    onTheme: (ThemeChoice) -> Unit,
    onOpenPage: () -> Unit,
    onOpenSettings: () -> Unit,
    onSignedIn: () -> Unit,
    onClose: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isStillOpen by rememberUpdatedState(isOpen)
    // Still drawn while it slides away.
    if (!isOpen && !sheetState.isVisible) return
    // Around the sheet and not in it, whose window is made again with each activity: what the sign-in page answers finds it.
    val viewModel = signInViewModel() ?: return
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // Not when the phone turns, which leaves the sheet open.
    DisposableEffect(viewModel) { onDispose { if (!isStillOpen) viewModel.closed() } }
    // Until the phone knows who is signed in, there's nothing to show.
    val status = uiState.status ?: return
    // Saved, as whether it's open is.
    var wasSignedOut by rememberSaveable { mutableStateOf(false) }
    val hasSignedIn = wasSignedOut && status is AccountStatus.Connected
    LaunchedEffect(status) {
        wasSignedOut = status !is AccountStatus.Connected
        if (hasSignedIn) onSignedIn()
    }
    // It stays as it is while it slides away: their account would show for a moment, at another height.
    val shown = remember { arrayOf(uiState) }
    if (isOpen && !hasSignedIn) shown[0] = uiState
    AccountSheet(
        state = shown[0],
        theme = theme,
        actions = AccountSheetActions(
            signIn = viewModel.signInActions(),
            onLogOut = viewModel::signOut,
            onLogOutAnyway = viewModel::signOutAnyway,
            onStayLoggedIn = viewModel::stayConnected,
            onOpenPage = onOpenPage,
            onTheme = onTheme,
            onOpenSettings = onOpenSettings,
            onClose = onClose,
        ),
        sheetState = sheetState,
    )
    // Slides in when it opens, and away when it closes, whatever closed it.
    LaunchedEffect(isOpen) { if (isOpen) sheetState.show() else sheetState.hide() }
}

/**
 * The offer to sign in to AI Multi that takes the app's place the first time it
 * opens (#850). [com.example.multi.ui.navigation.MainViewModel] closes it once
 * the phone is signed in.
 */
@Composable
fun SignInOfferDestination(onNotNow: () -> Unit) {
    val viewModel = signInViewModel() ?: return
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SignInOffer(
        state = uiState,
        actions = viewModel.signInActions(),
        onNotNow = {
            // The account sheet has the same view model, and doesn't start with what went wrong here.
            viewModel.closed()
            onNotNow()
        },
    )
}

@Composable
private fun AccountViewModel.signInActions() = remember(this) {
    SignInActions(onGoogle = ::continueWithGoogle, onEmail = { signIn() }, onNewAccount = { signIn(newAccount = true) })
}

/** The [AccountViewModel] of the page in front, or of the app outside its pages. Null in a build without AI Multi's address. */
@Composable
private fun accountViewModel(checksConnection: Boolean = false): AccountViewModel? {
    val context = LocalContext.current
    val account = ServiceLocator.provideAiMultiAccount(context) ?: return null
    val sync = ServiceLocator.provideAiMultiSync(context) ?: return null
    val files = ServiceLocator.provideAiMultiFiles(context) ?: return null
    val googleAccounts = ServiceLocator.provideGoogleAccounts(context)
    return viewModel(factory = AccountViewModel.factory(account, sync, files, googleAccounts, checksConnection))
}

/**
 * The app's [AccountViewModel], which gets what it asks for while it signs in:
 * AI Multi's sign-in page, and Google's list of the phone's accounts.
 */
@Composable
private fun signInViewModel(): AccountViewModel? {
    val viewModel = accountViewModel() ?: return null
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val googleAccounts = ServiceLocator.provideGoogleAccounts(LocalContext.current)
    val signInPage = rememberLauncherForActivityResult(SignInPage()) { viewModel.signInPageClosed(it) }

    uiState.signInRequest?.let { request ->
        LaunchedEffect(request) {
            try {
                signInPage.launch(request)
                viewModel.signInPageOpened()
            } catch (e: ActivityNotFoundException) {
                viewModel.noBrowser()
            }
        }
    }
    val activity = LocalActivity.current
    uiState.googleRequest?.let { request ->
        // Android makes the activity again when the phone turns, and the list opens again over the new one.
        if (activity != null) LaunchedEffect(request) { viewModel.googleAnswered(googleAccounts.pick(activity, request)) }
    }
    // The phone may have been offline before.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.lookForGoogle() }
    return viewModel
}
