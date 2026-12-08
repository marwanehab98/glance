package com.liveglance.app

import android.Manifest
import android.os.Bundle
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SportsSoccer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.core.liveupdate.SystemStatusHelper
import com.liveglance.app.engine.ai.LlmBackendPreference
import com.liveglance.app.ui.MainViewModel
import com.liveglance.app.ui.components.EdgeToEdgeBottomScrim
import com.liveglance.app.ui.components.EdgeToEdgeTopScrim
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.FloatingExpressiveNavDock
import com.liveglance.app.ui.components.GroupPosition
import com.liveglance.app.ui.components.MainTab
import com.liveglance.app.ui.screens.ActivityScreen
import com.liveglance.app.ui.screens.FinanceConfigScreen
import com.liveglance.app.ui.screens.FlashlightBrightnessModalSheet
import com.liveglance.app.ui.screens.FlightTrackerScreen
import com.liveglance.app.ui.screens.HomeScreen
import com.liveglance.app.ui.screens.LocalAiModelScreen
import com.liveglance.app.ui.screens.SettingsScreen
import com.liveglance.app.ui.screens.SportsConfigScreen
import com.liveglance.app.ui.screens.TestParserScreen
import com.liveglance.app.ui.screens.WatchedAppsScreen
import com.liveglance.app.ui.theme.LiveGlanceTheme
import com.liveglance.app.ui.theme.glancePageBackground

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        setContent {
            LiveGlanceTheme {
                LiveGlanceRoot()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveGlanceRoot(vm: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by vm.settings.collectAsStateWithLifecycle()
    val readiness by vm.readiness.collectAsStateWithLifecycle()
    val activeLogs by vm.activeLogs.collectAsStateWithLifecycle()
    val activityLogs by vm.activityLogs.collectAsStateWithLifecycle()
    val sportsTeams by vm.sportsTeams.collectAsStateWithLifecycle()
    val financeTickers by vm.financeTickers.collectAsStateWithLifecycle()
    val watchedApps by vm.watchedApps.collectAsStateWithLifecycle()
    val trackedFlights by vm.trackedFlights.collectAsStateWithLifecycle()
    val installedApps by vm.installedApps.collectAsStateWithLifecycle()
    val leagueTeams by vm.leagueTeams.collectAsStateWithLifecycle()
    val teamSearchResults by vm.teamSearchResults.collectAsStateWithLifecycle()
    val tickerResults by vm.tickerResults.collectAsStateWithLifecycle()
    val isSearching by vm.isSearching.collectAsStateWithLifecycle()
    val statusBanner by vm.statusBanner.collectAsStateWithLifecycle()
    val installedLlmModels by vm.installedLlmModels.collectAsStateWithLifecycle()
    val llmDownloadState by vm.llmDownloadState.collectAsStateWithLifecycle()
    val llmEngineStatus by vm.llmEngineStatus.collectAsStateWithLifecycle()
    val llmTestResult by vm.llmTestResult.collectAsStateWithLifecycle()
    val isTestingLlm by vm.isTestingLlm.collectAsStateWithLifecycle()
    val activeLlmModelName = remember(installedLlmModels, settings.selectedLlmModelId) {
        installedLlmModels.firstOrNull { it.id == settings.selectedLlmModelId }?.displayName
    }

    var showQuickActionsSheet by remember { mutableStateOf(false) }
    var showFlashlightSheet by remember { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { vm.refreshReadiness() }

    val modelFilePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            vm.importLlmModel(uri)
        }
    }

    // Refresh permission readiness whenever returning from Android Settings
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                vm.refreshReadiness()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            vm.clearBanner()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val isOnMainTabs = (navBackStackEntry?.destination?.route ?: "main") == "main"
    var selectedTab by rememberSaveable { mutableStateOf(MainTab.HOME) }
    val homeListState = rememberLazyListState()
    val activityListState = rememberLazyListState()
    val settingsListState = rememberLazyListState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(glancePageBackground())
    ) {
        NavHost(
            navController = navController,
            startDestination = "main",
            enterTransition = {
                slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Start, tween(280))
            },
            exitTransition = {
                slideOutOfContainer(
                    AnimatedContentTransitionScope.SlideDirection.Start,
                    tween(280),
                    targetOffset = { it / 5 }
                )
            },
            popEnterTransition = {
                slideIntoContainer(
                    AnimatedContentTransitionScope.SlideDirection.End,
                    tween(260),
                    initialOffset = { -it / 5 }
                )
            },
            popExitTransition = {
                slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.End, tween(260))
            },
            predictivePopEnterTransition = { swipeEdge ->
                scaleIn(initialScale = 0.94f, animationSpec = tween(300)) +
                    slideInHorizontally(animationSpec = tween(300)) { width ->
                        if (swipeEdge == BackEventCompat.EDGE_RIGHT) {
                            (width * 0.12f).toInt()
                        } else {
                            -(width * 0.12f).toInt()
                        }
                    }
            },
            predictivePopExitTransition = { swipeEdge ->
                slideOutHorizontally(animationSpec = tween(300)) { width ->
                    if (swipeEdge == BackEventCompat.EDGE_RIGHT) -width else width
                } + scaleOut(
                    targetScale = 0.90f,
                    transformOrigin = TransformOrigin(
                        pivotFractionX = if (swipeEdge == BackEventCompat.EDGE_RIGHT) 0.1f else 0.9f,
                        pivotFractionY = 0.5f
                    ),
                    animationSpec = tween(300)
                )
            }
        ) {
            composable("main") {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(glancePageBackground())
                ) {
                    Crossfade(
                        targetState = selectedTab,
                        animationSpec = tween(180),
                        label = "mainTabCrossfade"
                    ) { tab ->
                        when (tab) {
                            MainTab.HOME -> HomeScreen(
                                settings = settings,
                                readiness = readiness,
                                activeLogs = activeLogs,
                                sportsCount = sportsTeams.size,
                                tickerCount = financeTickers.size,
                                foodAppsCount = watchedApps.count { it.category == "FOOD" },
                                packageAppsCount = watchedApps.count { it.category == "PACKAGE" },
                                flightsCount = trackedFlights.size,
                                onHeroPillClick = {
                                    when {
                                        !readiness.postNotificationsGranted ->
                                            permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        !readiness.promotedLiveUpdatesAllowed ->
                                            SystemStatusHelper.openPromotedNotificationSettings(context)
                                        else -> selectedTab = MainTab.SETTINGS
                                    }
                                },
                                onToggleModule = { module, enabled ->
                                    if (enabled) {
                                        when (module) {
                                            FeatureModule.WEATHER, FeatureModule.AIR_QUALITY, FeatureModule.SEVERE_ALERTS ->
                                                if (!readiness.coarseLocationGranted) permLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                                            FeatureModule.UPCOMING ->
                                                if (!readiness.calendarGranted) permLauncher.launch(Manifest.permission.READ_CALENDAR)
                                            FeatureModule.CONNECTED_DEVICES ->
                                                if (!readiness.bluetoothConnectGranted) permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                                            else -> Unit
                                        }
                                    }
                                    vm.toggleModule(module, enabled)
                                },
                                onOpenModuleConfig = { module ->
                                    when (module) {
                                        FeatureModule.SPORTS -> navController.navigate("config_sports")
                                        FeatureModule.FINANCE -> navController.navigate("config_finance")
                                        FeatureModule.FOOD_ORDERS -> navController.navigate("config_apps_food")
                                        FeatureModule.PACKAGE_DELIVERY -> navController.navigate("config_apps_package")
                                        FeatureModule.TRAVEL -> navController.navigate("config_flights")
                                        FeatureModule.FLASHLIGHT -> showFlashlightSheet = true
                                        else -> selectedTab = MainTab.SETTINGS
                                    }
                                },
                                onDismissActive = vm::dismissActiveNotification,
                                listState = homeListState
                            )

                            MainTab.ACTIVITY -> ActivityScreen(
                                logs = activityLogs,
                                readiness = readiness,
                                onOpenTestParser = { navController.navigate("test_parser") },
                                onSendQuickTest = { vm.sendTestLiveUpdate("METRIC") },
                                onClearLogs = vm::clearActivityLogs,
                                listState = activityListState
                            )

                            MainTab.SETTINGS -> SettingsScreen(
                                settings = settings,
                                readiness = readiness,
                                activeLlmModelName = activeLlmModelName,
                                llmDownloadState = llmDownloadState,
                                onOpenLocalAiModel = { navController.navigate("config_local_ai") },
                                onRequestPostNotifications = { permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                onOpenPromotedSettings = { SystemStatusHelper.openPromotedNotificationSettings(context) },
                                onOpenListenerSettings = { SystemStatusHelper.openNotificationListenerSettings(context) },
                                onRequestCalendar = { permLauncher.launch(Manifest.permission.READ_CALENDAR) },
                                onRequestLocation = { permLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION) },
                                onRequestBluetooth = { permLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT) },
                                onOpenExactAlarmSettings = { SystemStatusHelper.openExactAlarmSettings(context) },
                                onToggleDismissOriginal = vm::setDismissOriginal,
                                onToggleFahrenheit = vm::setUseFahrenheit,
                                onSetAqiThreshold = vm::setAqiThreshold,
                                onSetFinanceThreshold = vm::setFinanceThreshold,
                                onSetCalendarLead = vm::setCalendarLeadMinutes,
                                onSetLocalBedtime = vm::setLocalBedtime,
                                onSetWeatherApiKey = vm::setWeatherApiKey,
                                onSetFlightApiKey = vm::setFlightApiKey,
                                onSendTest = vm::sendTestLiveUpdate,
                                onOpenTestParser = { navController.navigate("test_parser") },
                                listState = settingsListState
                            )
                        }
                    }

                    EdgeToEdgeTopScrim(
                        modifier = Modifier.align(Alignment.TopCenter)
                    )

                    EdgeToEdgeBottomScrim(
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )

                    FloatingExpressiveNavDock(
                        currentTab = selectedTab,
                        onSelectTab = { selectedTab = it },
                        onQuickActionClick = { showQuickActionsSheet = true },
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            }

            composable("config_sports") {
                SportsConfigScreen(
                    followedTeams = sportsTeams,
                    teamSearchResults = teamSearchResults,
                    leagueTeams = leagueTeams,
                    isSearching = isSearching,
                    onSearchTeams = vm::searchSportsTeams,
                    onClearSearch = vm::clearSportsSearch,
                    onAddSearchTeam = vm::addSportsTeamFromSearch,
                    onSelectLeague = vm::loadTeamsForLeague,
                    onAddTeam = vm::addSportsTeam,
                    onRemoveTeam = vm::removeSportsTeam,
                    onBack = { navController.popBackStack() }
                )
            }

            composable("config_finance") {
                FinanceConfigScreen(
                    tickers = financeTickers,
                    searchResults = tickerResults,
                    isSearching = isSearching,
                    onSearch = vm::searchTickers,
                    onClearSearch = vm::clearTickerSearch,
                    onAddTicker = vm::addTicker,
                    onRemoveTicker = vm::removeTicker,
                    onBack = { navController.popBackStack() }
                )
            }

            composable("config_apps_food") {
                WatchedAppsScreen(
                    category = "FOOD",
                    title = "Food & delivery apps",
                    installedApps = installedApps,
                    watchedApps = watchedApps,
                    activeLlmModelName = activeLlmModelName,
                    onOpenLocalAiModel = { navController.navigate("config_local_ai") },
                    dismissOriginal = settings.shouldDismissOriginal(FeatureModule.FOOD_ORDERS),
                    onToggleDismissOriginal = { vm.setDismissOriginal(FeatureModule.FOOD_ORDERS, it) },
                    onLoadInstalled = vm::loadInstalledApps,
                    onToggleApp = vm::toggleWatchedApp,
                    onBack = { navController.popBackStack() }
                )
            }

            composable("config_apps_package") {
                WatchedAppsScreen(
                    category = "PACKAGE",
                    title = "Package & courier apps",
                    installedApps = installedApps,
                    watchedApps = watchedApps,
                    activeLlmModelName = activeLlmModelName,
                    onOpenLocalAiModel = { navController.navigate("config_local_ai") },
                    dismissOriginal = settings.shouldDismissOriginal(FeatureModule.PACKAGE_DELIVERY),
                    onToggleDismissOriginal = { vm.setDismissOriginal(FeatureModule.PACKAGE_DELIVERY, it) },
                    onLoadInstalled = vm::loadInstalledApps,
                    onToggleApp = vm::toggleWatchedApp,
                    onBack = { navController.popBackStack() }
                )
            }

            composable("config_apps_airline") {
                WatchedAppsScreen(
                    category = "AIRLINE",
                    title = "Airline apps",
                    installedApps = installedApps,
                    watchedApps = watchedApps,
                    activeLlmModelName = activeLlmModelName,
                    onOpenLocalAiModel = { navController.navigate("config_local_ai") },
                    dismissOriginal = settings.shouldDismissOriginal(FeatureModule.TRAVEL),
                    onToggleDismissOriginal = { vm.setDismissOriginal(FeatureModule.TRAVEL, it) },
                    onLoadInstalled = vm::loadInstalledApps,
                    onToggleApp = vm::toggleWatchedApp,
                    onBack = { navController.popBackStack() }
                )
            }

            composable("config_flights") {
                FlightTrackerScreen(
                    flights = trackedFlights,
                    onAddFlight = vm::addManualFlight,
                    onRemoveFlight = vm::removeFlight,
                    onOpenAirlineApps = { navController.navigate("config_apps_airline") },
                    onBack = { navController.popBackStack() }
                )
            }

            composable("config_local_ai") {
                LocalAiModelScreen(
                    selectedModelId = settings.selectedLlmModelId,
                    backendPreference = LlmBackendPreference.fromKey(settings.llmBackendPreference),
                    installedModels = installedLlmModels,
                    downloadState = llmDownloadState,
                    engineStatus = llmEngineStatus,
                    onRefreshInstalled = vm::refreshLlmModels,
                    onDownloadPreset = vm::downloadLlmModel,
                    onCancelDownload = vm::cancelLlmDownload,
                    onImportLocalFile = { modelFilePicker.launch(arrayOf("*/*")) },
                    onSelectModel = vm::selectLlmModel,
                    onDeleteModel = vm::deleteLlmModel,
                    onSelectBackend = vm::setLlmBackendPreference,
                    onWarmUp = vm::warmUpLlm,
                    onUnload = vm::unloadLlm,
                    onOpenSandbox = { navController.navigate("test_parser") },
                    onBack = { navController.popBackStack() }
                )
            }

            composable("test_parser") {
                TestParserScreen(
                    activeLlmModelName = activeLlmModelName,
                    llmEngineStatus = llmEngineStatus,
                    llmTestResult = llmTestResult,
                    isTestingLlm = isTestingLlm,
                    onRunLlmTest = vm::runLlmTestClassification,
                    onOpenLocalAiModel = { navController.navigate("config_local_ai") },
                    onSendTest = vm::sendTestLiveUpdate,
                    onBack = { navController.popBackStack() }
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = if (isOnMainTabs) 90.dp else 16.dp)
        )
    }

    if (showQuickActionsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showQuickActionsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = glancePageBackground()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "Quick actions",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                ExpressiveGroupedRow(
                    position = GroupPosition.TOP,
                    title = "Refresh active modules now",
                    subtitle = "Sync Weather, Sports, Finance & Calendar immediately",
                    icon = Icons.Rounded.Refresh,
                    onClick = {
                        showQuickActionsSheet = false
                        vm.refreshAllEngines()
                    }
                )
                ExpressiveGroupedRow(
                    position = GroupPosition.MIDDLE,
                    title = "Flashlight brightness",
                    subtitle = "Fine-grained brightness slider & presets",
                    icon = Icons.Rounded.FlashlightOn,
                    onClick = {
                        showQuickActionsSheet = false
                        showFlashlightSheet = true
                    }
                )
                ExpressiveGroupedRow(
                    position = GroupPosition.MIDDLE,
                    title = "Track a flight",
                    subtitle = "Add a manual flight Live Update",
                    icon = Icons.Rounded.Flight,
                    useTertiaryBadge = true,
                    onClick = {
                        showQuickActionsSheet = false
                        navController.navigate("config_flights")
                    }
                )
                ExpressiveGroupedRow(
                    position = GroupPosition.MIDDLE,
                    title = "Add sports team or stock",
                    subtitle = "Configure #4 Sports or #5 Finance watchlists",
                    icon = Icons.Rounded.SportsSoccer,
                    onClick = {
                        showQuickActionsSheet = false
                        navController.navigate("config_sports")
                    }
                )
                ExpressiveGroupedRow(
                    position = GroupPosition.BOTTOM,
                    title = "Send test Live Update",
                    subtitle = "Verify status bar chip & lock screen card on device",
                    icon = Icons.Rounded.AutoAwesome,
                    useTertiaryBadge = true,
                    onClick = {
                        showQuickActionsSheet = false
                        vm.sendTestLiveUpdate("METRIC")
                    }
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showFlashlightSheet) {
        FlashlightBrightnessModalSheet(
            onDismiss = { showFlashlightSheet = false }
        )
    }
}
