package com.example.multi

import android.content.ActivityNotFoundException
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.account.AccountScreen
import com.example.multi.ui.account.AccountViewModel
import com.example.multi.ui.account.SignInActions
import com.example.multi.ui.account.SignInOffer
import com.example.multi.ui.account.SignInPage
import com.example.multi.ui.navigation.Navigator

/**
 * Signing in to AI Multi and out (#740), and how sync is going (#741), opened
 * from Settings. It only renders, and opens what signing in needs
 * ([signInViewModel]).
 */
@Composable
fun AccountDestination(navigator: Navigator) {
    val viewModel = signInViewModel() ?: return
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    SegmentPage(title = "AI Multi", onBack = navigator::back, isLoading = uiState.status == null) {
        AccountScreen(
            state = uiState,
            signIn = viewModel.signInActions(),
            onSignOut = viewModel::signOut,
            onUpload = viewModel::upload,
            onSignOutAnyway = viewModel::signOutAnyway,
            onStayConnected = viewModel::stayConnected,
        )
    }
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
    SignInOffer(state = uiState, actions = viewModel.signInActions(), onNotNow = onNotNow)
}

@Composable
private fun AccountViewModel.signInActions() = remember(this) {
    SignInActions(onGoogle = ::continueWithGoogle, onEmail = { signIn() }, onNewAccount = { signIn(newAccount = true) })
}

/**
 * The [AccountViewModel] of the screen in front, which gets what it asks for
 * while it signs in: AI Multi's sign-in page, and Google's list of the phone's
 * accounts. Null in a build without AI Multi's address, where nothing opens
 * those screens.
 */
@Composable
private fun signInViewModel(): AccountViewModel? {
    val context = LocalContext.current
    val account = ServiceLocator.provideAiMultiAccount(context) ?: return null
    val sync = ServiceLocator.provideAiMultiSync(context) ?: return null
    val files = ServiceLocator.provideAiMultiFiles(context) ?: return null
    val googleAccounts = ServiceLocator.provideGoogleAccounts(context)
    val viewModel: AccountViewModel = viewModel(factory = AccountViewModel.factory(account, sync, files, googleAccounts))
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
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
