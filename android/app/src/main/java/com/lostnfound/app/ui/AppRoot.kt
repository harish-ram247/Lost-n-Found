package com.lostnfound.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.lostnfound.app.data.AuthState
import com.lostnfound.app.ui.admin.AdminScreen
import com.lostnfound.app.ui.auth.AuthViewModel
import com.lostnfound.app.ui.auth.SignInScreen
import com.lostnfound.app.ui.auth.VerifyEmailScreen
import com.lostnfound.app.ui.claims.MyClaimsScreen
import com.lostnfound.app.ui.detail.DetailScreen
import com.lostnfound.app.ui.detail.DetailViewModel
import com.lostnfound.app.ui.feed.FeedScreen
import com.lostnfound.app.ui.mine.MyItemsScreen
import com.lostnfound.app.ui.notifications.NotificationsScreen
import com.lostnfound.app.ui.notifications.UnreadViewModel
import com.lostnfound.app.ui.report.ReportScreen
import kotlinx.serialization.Serializable

// Screens the signed-in user can visit. Navigation 3 keeps a plain list of these (the back
// stack); the last one is on screen. @Serializable lets the list survive process death.
@Serializable data object FeedKey : NavKey
@Serializable data object ReportKey : NavKey
@Serializable data object MyItemsKey : NavKey
@Serializable data object MyClaimsKey : NavKey
@Serializable data object NotificationsKey : NavKey
@Serializable data object AdminKey : NavKey
@Serializable data class DetailKey(val itemId: String) : NavKey

/** Picks the top-level screen from the sign-in state. */
@Composable
fun AppRoot(authVm: AuthViewModel = hiltViewModel(), unreadVm: UnreadViewModel = hiltViewModel()) {
    val auth by authVm.authState.collectAsStateWithLifecycle()
    when (val state = auth) {
        AuthState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        AuthState.SignedOut -> {
            // The next person on this phone mustn't see the previous account's badge
            LaunchedEffect(Unit) { unreadVm.clear() }
            SignInScreen(authVm)
        }
        is AuthState.NeedsVerification -> VerifyEmailScreen(state.email, authVm)
        is AuthState.SignedIn -> {
            // Once per sign-in or app start: register for notifications, and ask permission on Android 13+
            LaunchedEffect(state.email) { authVm.registerDevice() }
            AskNotificationPermission()
            // Each time the app comes to the front (including when it opens), fetch the unread count,
            // so notifications whose push never arrived are still noticed (decision 0020).
            LifecycleResumeEffect(state.email) {
                unreadVm.refresh()
                onPauseOrDispose { }
            }
            val unread by unreadVm.unread.collectAsStateWithLifecycle()
            SignedInApp(unread = unread, onSignOut = authVm::signOut)
        }
    }
}

@Composable
private fun SignedInApp(unread: Int, onSignOut: () -> Unit) {
    val backStack = rememberNavBackStack(FeedKey)
    fun back() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    NavDisplay(
        backStack = backStack,
        onBack = { back() },
        // Per-screen saved UI state, and a ViewModel per screen that is cleared when the screen is popped.
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<FeedKey> {
                FeedScreen(
                    vm = hiltViewModel(),
                    onOpenItem = { id -> backStack.add(DetailKey(id)) },
                    onReport = { backStack.add(ReportKey) },
                    onMyItems = { backStack.add(MyItemsKey) },
                    onMyClaims = { backStack.add(MyClaimsKey) },
                    unread = unread,
                    onNotifications = { backStack.add(NotificationsKey) },
                    onStaff = { backStack.add(AdminKey) },
                    onSignOut = onSignOut,
                )
            }
            entry<ReportKey> {
                ReportScreen(
                    vm = hiltViewModel(),
                    onBack = ::back,
                    // Replace the form with the new item's page, so Back goes to the feed.
                    onCreated = { id ->
                        back()
                        backStack.add(DetailKey(id))
                    },
                )
            }
            entry<MyItemsKey> {
                MyItemsScreen(
                    vm = hiltViewModel(),
                    onBack = ::back,
                    onOpenItem = { id -> backStack.add(DetailKey(id)) },
                )
            }
            entry<NotificationsKey> {
                NotificationsScreen(
                    vm = hiltViewModel(),
                    onBack = ::back,
                    onOpenItem = { id -> backStack.add(DetailKey(id)) },
                )
            }
            entry<AdminKey> {
                AdminScreen(
                    vm = hiltViewModel(),
                    onBack = ::back,
                    onOpenItem = { id -> backStack.add(DetailKey(id)) },
                )
            }
            entry<MyClaimsKey> {
                MyClaimsScreen(
                    vm = hiltViewModel(),
                    onBack = ::back,
                    onOpenItem = { id -> backStack.add(DetailKey(id)) },
                )
            }
            entry<DetailKey> { key ->
                DetailScreen(
                    vm = hiltViewModel<DetailViewModel, DetailViewModel.Factory>(
                        creationCallback = { factory -> factory.create(key.itemId) },
                    ),
                    onBack = ::back,
                    onOpenItem = { id -> backStack.add(DetailKey(id)) },
                )
            }
        },
    )
}

/**
 * Android 13+ shows no notifications until the user allows them. Asked after sign-in, when the
 * app is clearly useful, not on first launch. If they refuse twice, Android stops asking;
 * they can still turn notifications on in the phone's settings.
 */
@Composable
private fun AskNotificationPermission() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
