package com.example.multi

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.multi.di.ServiceLocator
import com.example.multi.ui.account.AccountScreen
import com.example.multi.ui.account.AccountViewModel
import com.example.multi.ui.account.SignInPage
import com.example.multi.ui.navigation.Navigator

/**
 * Signing in to AI Multi and out (#740), and how sync is going (#741), opened
 * from the home screen until the menu's Settings (#758) has it. It only
 * renders, and opens AI Multi's sign-in page when [AccountViewModel] asks for
 * it.
 */
@Composable
fun AccountDestination(navigator: Navigator) {
    val context = LocalContext.current
    // Nothing opens this screen in a build without AI Multi's address.
    val account = ServiceLocator.provideAiMultiAccount(context) ?: return
    val sync = ServiceLocator.provideAiMultiSync(context) ?: return
    val files = ServiceLocator.provideAiMultiFiles(context) ?: return
    val viewModel: AccountViewModel = viewModel(factory = AccountViewModel.factory(account, sync, files))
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

    SegmentPage(title = "AI Multi", onBack = navigator::back) {
        AccountScreen(
            state = uiState,
            onConnect = viewModel::connect,
            onSignOut = viewModel::signOut,
            onUpload = viewModel::upload,
            onSignOutAnyway = viewModel::signOutAnyway,
            onStayConnected = viewModel::stayConnected,
        )
    }
}
