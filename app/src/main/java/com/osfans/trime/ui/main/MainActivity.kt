/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ui.main

import android.content.Intent
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.os.BundleCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigationevent.NavigationEvent
import com.hjq.permissions.XXPermissions
import com.hjq.permissions.permission.PermissionLists
import com.osfans.trime.BuildConfig
import com.osfans.trime.R
import com.osfans.trime.core.data.UserDataManager
import com.osfans.trime.crashreport.CrashReport
import com.osfans.trime.daemon.launchOnReady
import com.osfans.trime.data.soundeffect.SoundEffectManager
import com.osfans.trime.ui.screens.AboutScreen
import com.osfans.trime.ui.screens.DeveloperScreen
import com.osfans.trime.ui.screens.LicenseScreen
import com.osfans.trime.ui.screens.SchemaListScreen
import com.osfans.trime.ui.screens.ThemeDiagnosticsScreen
import com.osfans.trime.ui.screens.UserDictionaryScreen
import com.osfans.trime.ui.settings.AdvancedSettingsScreen
import com.osfans.trime.ui.settings.CandidatesSettingsScreen
import com.osfans.trime.ui.settings.ClipboardSettingsScreen
import com.osfans.trime.ui.settings.GeneralSettingsScreen
import com.osfans.trime.ui.settings.KeyboardSettingsScreen
import com.osfans.trime.ui.settings.ProfileSettingsScreen
import com.osfans.trime.ui.settings.ThemeSettingsScreen
import com.osfans.trime.ui.setup.SetupActivity
import com.osfans.trime.ui.theme.TrimeTheme
import com.osfans.trime.ui.theme.applyPlatformTheme
import com.osfans.trime.util.parcelable
import com.osfans.trime.util.startActivity
import com.osfans.trime.worker.BackgroundSyncWork
import io.github.whiredplanck.storageaccess.StorageAccess
import timber.log.Timber

class MainActivity : AppCompatActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val storageAccess = StorageAccess(this)

    private var navController: NavController? = null
    private var pendingRoute: NavigationRoute? = null

    private val showNotificationPermissionDialog = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Night mode is applied centrally in TrimeApplication so all entry points agree.
        applyPlatformTheme()
        super.onCreate(savedInstanceState)
        pendingRoute = savedInstanceState?.let { BundleCompat.getParcelable(it, EXTRA_PENDING_ROUTE, NavigationRoute::class.java) }
        CrashReport.loadPending(this)?.let { pending ->
            try {
                startActivity(CrashReport.createIntent(this, pending.stackTrace, pending.pid))
                finish()
                return
            } catch (e: Exception) {
                Timber.w(e, "Failed to restore pending crash report")
            }
        }
        if (SetupActivity.shouldShowUp()) {
            startActivity<SetupActivity>()
            finish()
            return
        }
        enableEdgeToEdge()
        setContent {
            TrimeTheme {
                MainAppContent(
                    viewModel = viewModel,
                    storageAccess = storageAccess,
                    onNavControllerReady = { controller ->
                        navController = controller
                        pendingRoute?.let { route ->
                            pendingRoute = null
                            navigateToRoute(controller, route)
                        }
                    },
                    onMinimize = remember { { moveTaskToBack(false) } },
                )
                if (showNotificationPermissionDialog.value) {
                    NotificationPermissionDialog(
                        onDismiss = { showNotificationPermissionDialog.value = false },
                        onConfirm = {
                            showNotificationPermissionDialog.value = false
                            XXPermissions
                                .with(this)
                                .permission(PermissionLists.getPostNotificationsPermission())
                                .request(null)
                        },
                    )
                }
            }
        }
        processIntent(intent)
        checkNotificationPermission()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        processIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingRoute?.let { outState.putParcelable(EXTRA_PENDING_ROUTE, it) }
    }

    private fun processIntent(intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            Intent.ACTION_MAIN -> if (SetupActivity.shouldShowUp()) {
                startActivity<SetupActivity>()
            }

            Intent.ACTION_RUN -> {
                val route = intent.parcelable<NavigationRoute>(EXTRA_SETTINGS_ROUTE) ?: return
                val controller = navController
                if (controller == null) {
                    pendingRoute = route
                } else {
                    navigateToRoute(controller, route)
                }
            }
        }
    }

    private fun navigateToRoute(
        controller: NavController,
        route: NavigationRoute,
    ) {
        controller.popBackStack(NavigationRoute.Main, false)
        if (route != NavigationRoute.Main) {
            controller.navigate(route)
        }
    }

    override fun onPause() {
        super.onPause()
        if (viewModel.restartBackgroundSyncWork.value == true) {
            viewModel.restartBackgroundSyncWork.value = false
            BackgroundSyncWork.forceStart(this)
        }
    }

    override fun onResume() {
        super.onResume()
        if (UserDataManager.isStorageAvailable()) {
            SoundEffectManager.init()
        }
    }

    private fun checkNotificationPermission() {
        val permission = PermissionLists.getPostNotificationsPermission()
        if (!XXPermissions.isGrantedPermission(this, permission)) {
            showNotificationPermissionDialog.value = true
        }
    }

    companion object {
        const val EXTRA_SETTINGS_ROUTE = "${BuildConfig.APPLICATION_ID}.EXTRA_SETTINGS_ROUTE"
        private const val EXTRA_PENDING_ROUTE = "${BuildConfig.APPLICATION_ID}.EXTRA_PENDING_ROUTE"
    }
}

private fun <T> m3Spring() = spring<T>(dampingRatio = 1f, stiffness = 1600f)

private val popEnter: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> EnterTransition =
    { swipeEdge ->
        val direction = if (swipeEdge == NavigationEvent.EDGE_RIGHT) 1 else -1
        slideInHorizontally(animationSpec = m3Spring()) { direction * it / 4 } +
            fadeIn(animationSpec = m3Spring())
    }

private val popExit: AnimatedContentTransitionScope<NavBackStackEntry>.(Int) -> ExitTransition =
    { swipeEdge ->
        val direction = if (swipeEdge == NavigationEvent.EDGE_RIGHT) -1 else 1
        slideOutHorizontally(animationSpec = m3Spring()) { direction * it / 4 } +
            fadeOut(animationSpec = m3Spring())
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainAppContent(
    viewModel: MainViewModel,
    storageAccess: StorageAccess,
    onNavControllerReady: (NavController) -> Unit,
    onMinimize: () -> Unit,
) {
    val navController = rememberNavController()
    SideEffect(navController) {
        navController.enableOnBackPressed(true)
        onNavControllerReady(navController)
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val isRoot = destination?.hasRoute<NavigationRoute.Main>() == true
    val titleRes = navigationTitleRes(destination)
    val title = if (titleRes != null) stringResource(titleRes) else ""
    val subtitle = if (isRoot) stringResource(R.string.trime_app_slogan) else ""

    val editButtonVisible by viewModel.toolbarEditButtonVisible.collectAsStateWithLifecycle()
    val editButtonListener by viewModel.toolbarEditButtonOnClickListener.collectAsStateWithLifecycle()
    val deleteButtonListener by viewModel.toolbarDeleteButtonOnClickListener.collectAsStateWithLifecycle()
    val backPressedDispatcher =
        LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    val currentOnMinimize by rememberUpdatedState(onMinimize)

    // NavHost's back callback is disabled at the root destination, so enabling
    // this callback only at the root minimizes the task instead of finishing it.
    if (backPressedDispatcher != null) {
        DisposableEffect(backPressedDispatcher, isRoot) {
            val callback = object : OnBackPressedCallback(isRoot) {
                override fun handleOnBackPressed() = currentOnMinimize()
            }
            backPressedDispatcher.addCallback(callback)
            onDispose { callback.remove() }
        }
    }

    var testInputOpen by rememberSaveable { mutableStateOf(false) }
    var testInputOption by rememberSaveable { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        testInputOpen = false
    }

    Box(
        modifier = Modifier.fillMaxSize(),
    ) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.ime),
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (subtitle.isNotBlank()) {
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        // On the main settings (root) page there is no back arrow;
                        // elsewhere it pops the back stack (or delegates to nested back handlers).
                        if (!isRoot) {
                            IconButton(onClick = { backPressedDispatcher?.onBackPressed() }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_sym_arrow_back_24),
                                    contentDescription = stringResource(R.string.back),
                                )
                            }
                        }
                    },
                    actions = {
                        if (isRoot) {
                            IconButton(
                                onClick = {
                                    viewModel.rime.launchOnReady { it.deploy() }
                                },
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_sym_refresh_24),
                                    contentDescription = stringResource(R.string.deploy),
                                )
                            }
                        } else {
                            if (editButtonVisible) {
                                IconButton(
                                    onClick = { editButtonListener?.invoke() },
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_sym_edit_24),
                                        contentDescription = stringResource(R.string.edit),
                                    )
                                }
                            }
                            if (deleteButtonListener != null) {
                                IconButton(
                                    onClick = { deleteButtonListener?.invoke() },
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_sym_delete_24),
                                        contentDescription = stringResource(R.string.delete),
                                    )
                                }
                            }
                        }
                    },
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                NavHost(
                    navController = navController,
                    startDestination = NavigationRoute.Main,
                    modifier = Modifier.fillMaxSize(),
                    enterTransition = {
                        slideInHorizontally(animationSpec = m3Spring()) { it / 4 } +
                            fadeIn(animationSpec = m3Spring())
                    },
                    exitTransition = {
                        slideOutHorizontally(animationSpec = m3Spring()) { -it / 8 } +
                            fadeOut(animationSpec = m3Spring())
                    },
                    popEnterTransition = { popEnter(NavigationEvent.EDGE_NONE) },
                    popExitTransition = { popExit(NavigationEvent.EDGE_NONE) },
                    predictivePopEnterTransition = { swipeEdge -> popEnter(swipeEdge) },
                    predictivePopExitTransition = { swipeEdge -> popExit(swipeEdge) },
                ) {
                    composable<NavigationRoute.Main> {
                        MainScreen(
                            onNavigate = { navController.navigate(it) },
                        )
                    }
                    composable<NavigationRoute.SchemaList> {
                        SchemaListScreen(viewModel = viewModel)
                    }
                    composable<NavigationRoute.UserDict> {
                        UserDictionaryScreen(
                            storageAccess = storageAccess,
                        )
                    }
                    composable<NavigationRoute.Profile> {
                        ProfileSettingsScreen(
                            viewModel = viewModel,
                            storageAccess = storageAccess,
                        )
                    }
                    composable<NavigationRoute.General> {
                        GeneralSettingsScreen()
                    }
                    composable<NavigationRoute.VirtualKeyboard> {
                        KeyboardSettingsScreen()
                    }
                    composable<NavigationRoute.CandidatesWindow> {
                        CandidatesSettingsScreen()
                    }
                    composable<NavigationRoute.Theme> {
                        ThemeSettingsScreen(
                            onOpenDiagnostics = {
                                navController.navigate(NavigationRoute.ThemeDiagnostics)
                            },
                        )
                    }
                    composable<NavigationRoute.ThemeDiagnostics> {
                        ThemeDiagnosticsScreen()
                    }
                    composable<NavigationRoute.Clipboard> {
                        ClipboardSettingsScreen()
                    }
                    composable<NavigationRoute.Advanced> {
                        AdvancedSettingsScreen()
                    }
                    composable<NavigationRoute.Developer> {
                        DeveloperScreen(onOpenTestInput = { testInputOpen = true })
                    }
                    composable<NavigationRoute.About> {
                        AboutScreen(
                            onOpenLicense = {
                                navController.navigate(NavigationRoute.License)
                            },
                        )
                    }
                    composable<NavigationRoute.License> {
                        LicenseScreen()
                    }
                }
            }
        }
        if (testInputOpen) {
            TestInputSheet(
                selectedOption = testInputOption,
                onSelectOption = { testInputOption = it },
                onDismiss = { testInputOpen = false },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TestInputSheet(
    selectedOption: Int,
    onSelectOption: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState =
        rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
    val sheetSettled by remember(sheetState) {
        derivedStateOf {
            sheetState.currentValue == SheetValue.Expanded && !sheetState.isAnimationRunning
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        TestInputPanel(
            selectedOption = selectedOption,
            onSelectOption = onSelectOption,
            onDismiss = onDismiss,
            sheetSettled = sheetSettled,
        )
    }
}

@Composable
private fun NotificationPermissionDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.notification_permission_title)) },
        text = { Text(stringResource(R.string.notification_permission_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.grant_permission))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@StringRes
private fun navigationTitleRes(destination: NavDestination?): Int? = when {
    destination?.hasRoute<NavigationRoute.Main>() == true ->
        R.string.trime_app_name

    destination?.hasRoute<NavigationRoute.SchemaList>() == true ->
        R.string.schemata

    destination?.hasRoute<NavigationRoute.UserDict>() == true ->
        R.string.user_dictionary

    destination?.hasRoute<NavigationRoute.Profile>() == true ->
        R.string.profile

    destination?.hasRoute<NavigationRoute.General>() == true ->
        R.string.general

    destination?.hasRoute<NavigationRoute.VirtualKeyboard>() == true ->
        R.string.virtual_keyboard

    destination?.hasRoute<NavigationRoute.CandidatesWindow>() == true ->
        R.string.candidates_window

    destination?.hasRoute<NavigationRoute.Theme>() == true ->
        R.string.theme

    destination?.hasRoute<NavigationRoute.ThemeDiagnostics>() == true ->
        R.string.theme_diagnostics

    destination?.hasRoute<NavigationRoute.Clipboard>() == true ->
        R.string.clipboard

    destination?.hasRoute<NavigationRoute.Advanced>() == true ->
        R.string.advanced

    destination?.hasRoute<NavigationRoute.Developer>() == true ->
        R.string.developer

    destination?.hasRoute<NavigationRoute.About>() == true ->
        R.string.about

    destination?.hasRoute<NavigationRoute.License>() == true ->
        R.string.license

    else -> null
}
