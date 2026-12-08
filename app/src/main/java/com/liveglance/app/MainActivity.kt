package com.liveglance.app

import android.Manifest
import android.os.Bundle
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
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
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.liveglance.app.core.data.FeatureModule
import com.liveglance.app.ui.WatchedAppsViewModel
import com.liveglance.app.ui.TestUpdateStyle
import com.liveglance.app.ui.SportsConfigViewModel
import com.liveglance.app.ui.LearnedRulesViewModel
import com.liveglance.app.ui.LocalAiViewModel
import com.liveglance.app.ui.FlightTrackerViewModel
import com.liveglance.app.ui.FinanceConfigViewModel
import com.liveglance.app.ui.AppViewModelFactory
import com.liveglance.app.core.di.AppContainer
import androidx.compose.ui.res.stringResource
import com.liveglance.app.core.data.WatchedAppCategory
import com.liveglance.app.core.liveupdate.SystemStatusHelper
import com.liveglance.app.ui.GlanceRoute
import com.liveglance.app.ui.MainViewModel
import com.liveglance.app.ui.components.EdgeToEdgeBottomScrim
import com.liveglance.app.ui.components.EdgeToEdgeTopScrim
import com.liveglance.app.ui.components.ExpressiveGroupedRow
import com.liveglance.app.ui.components.FloatingExpressiveNavDock
import com.liveglance.app.ui.components.GlanceIcons
import com.liveglance.app.ui.components.GroupPosition
import com.liveglance.app.ui.components.MainTab
import com.liveglance.app.ui.screens.ActivityScreen
import com.liveglance.app.ui.screens.FinanceConfigScreen
import com.liveglance.app.ui.screens.FlashlightBrightnessModalSheet
import com.liveglance.app.ui.screens.FlightTrackerScreen
import com.liveglance.app.ui.screens.HomeScreen
import com.liveglance.app.ui.screens.LearnedRulesScreen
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
fun LiveGlanceRoot(container: AppContainer = LiveGlanceApp.container(LocalContext.current)) {
    val context = LocalContext.current
    val vmFactory = remember(container) { AppViewModelFactory(container) }
    val vm: MainViewModel = viewModel(factory = vmFactory)
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    var showQuickActionsSheet by rememberSaveable { mutableStateOf(false) }
    var showFlashlightSheet by rememberSaveable { mutableStateOf(false) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { vm.refreshReadiness() }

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

    LaunchedEffect(vm, lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            vm.bannerEvents.collect { msg ->
                snackbarHostState.showSnackbar(msg)
            }
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val isOnMainTabs = navBackStackEntry?.destination?.hasRoute<GlanceRoute.Main>() ?: true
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
            startDestination = GlanceRoute.Main,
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
            composable<GlanceRoute.Main> {
                BackHandler(enabled = selectedTab != MainTab.HOME) {
                    selectedTab = MainTab.HOME
                }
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
                            MainTab.HOME -> {
                                val settings by vm.settings.collectAsStateWithLifecycle()
                                val readiness by vm.readiness.collectAsStateWithLifecycle()
                                val activeLogs by vm.activeLogs.collectAsStateWithLifecycle()
                                val moduleCounts by vm.moduleCounts.collectAsStateWithLifecycle()
                                HomeScreen(
                                    settings = settings,
                                    readiness = readiness,
                                    activeLogs = activeLogs,
                                    counts = moduleCounts,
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
                                            FeatureModule.SPORTS -> navController.navigate(GlanceRoute.SportsConfig)
                                            FeatureModule.FINANCE -> navController.navigate(GlanceRoute.FinanceConfig)
                                            FeatureModule.FOOD_ORDERS -> navController.navigate(GlanceRoute.WatchedApps(WatchedAppCategory.FOOD))
                                            FeatureModule.PACKAGE_DELIVERY -> navController.navigate(GlanceRoute.WatchedApps(WatchedAppCategory.PACKAGE))
                                            FeatureModule.TRAVEL -> navController.navigate(GlanceRoute.FlightTracker)
                                            FeatureModule.FLASHLIGHT -> showFlashlightSheet = true
                                            else -> selectedTab = MainTab.SETTINGS
                                        }
                                    },
                                    onDismissActive = vm::dismissActiveNotification,
                                    listState = homeListState
                                )
                            }

                            MainTab.ACTIVITY -> {
                                val activityLogs by vm.activityLogs.collectAsStateWithLifecycle()
                                val readiness by vm.readiness.collectAsStateWithLifecycle()
                                ActivityScreen(
                                    logs = activityLogs,
                                    readiness = readiness,
                                    onOpenTestParser = { navController.navigate(GlanceRoute.TestParser) },
                                    onSendQuickTest = { vm.sendTestLiveUpdate(TestUpdateStyle.METRIC) },
                                    onClearLogs = vm::clearActivityLogs,
                                    listState = activityListState
                                )
                            }

                            MainTab.SETTINGS -> {
                                val settings by vm.settings.collectAsStateWithLifecycle()
                                val readiness by vm.readiness.collectAsStateWithLifecycle()
                                val activeLlmModelName by vm.activeLlmModelName.collectAsStateWithLifecycle()
                                val llmDownloadState by vm.llmDownloadState.collectAsStateWithLifecycle()
                                SettingsScreen(
                                    settings = settings,
                                    readiness = readiness,
                                    activeLlmModelName = activeLlmModelName,
                                    llmDownloadState = llmDownloadState,
                                    onOpenLocalAiModel = { navController.navigate(GlanceRoute.LocalAiModel) },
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
                                    onSendTest = vm::sendTestLiveUpdate,
                                    onOpenTestParser = { navController.navigate(GlanceRoute.TestParser) },
                                    listState = settingsListState
                                )
                            }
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

            composable<GlanceRoute.SportsConfig> {
                val sportsVm: SportsConfigViewModel = viewModel(factory = vmFactory)
                val followedTeams by sportsVm.followedTeams.collectAsStateWithLifecycle()
                val teamSearchResults by sportsVm.teamSearchResults.collectAsStateWithLifecycle()
                val leagueTeams by sportsVm.leagueTeams.collectAsStateWithLifecycle()
                val isSearching by sportsVm.isSearching.collectAsStateWithLifecycle()
                val isLoadingLeague by sportsVm.isLoadingLeague.collectAsStateWithLifecycle()
                val searchError by sportsVm.searchError.collectAsStateWithLifecycle()
                val leagueError by sportsVm.leagueError.collectAsStateWithLifecycle()
                SportsConfigScreen(
                    followedTeams = followedTeams,
                    teamSearchResults = teamSearchResults,
                    leagueTeams = leagueTeams,
                    isSearching = isSearching,
                    isLoadingLeague = isLoadingLeague,
                    searchError = searchError,
                    leagueError = leagueError,
                    onSearchTeams = sportsVm::searchTeams,
                    onClearSearch = sportsVm::clearSearch,
                    onAddSearchTeam = sportsVm::addTeamFromSearch,
                    onSelectLeague = sportsVm::loadTeamsForLeague,
                    onAddTeam = sportsVm::addTeam,
                    onRemoveTeam = sportsVm::removeTeam,
                    onBack = { navController.safePopBackStack() }
                )
            }

            composable<GlanceRoute.FinanceConfig> {
                val financeVm: FinanceConfigViewModel = viewModel(factory = vmFactory)
                val tickers by financeVm.tickers.collectAsStateWithLifecycle()
                val searchResults by financeVm.searchResults.collectAsStateWithLifecycle()
                val isSearching by financeVm.isSearching.collectAsStateWithLifecycle()
                val searchError by financeVm.searchError.collectAsStateWithLifecycle()
                FinanceConfigScreen(
                    tickers = tickers,
                    searchResults = searchResults,
                    isSearching = isSearching,
                    searchError = searchError,
                    onSearch = financeVm::searchTickers,
                    onClearSearch = financeVm::clearSearch,
                    onAddTicker = financeVm::addTicker,
                    onRemoveTicker = financeVm::removeTicker,
                    onBack = { navController.safePopBackStack() }
                )
            }

            composable<GlanceRoute.WatchedApps> { backStackEntry ->
                val category = remember(backStackEntry) { backStackEntry.toRoute<GlanceRoute.WatchedApps>().category }
                val watchedVm: WatchedAppsViewModel = viewModel(
                    factory = remember(container, category) { AppViewModelFactory(container, category) }
                )
                val installedApps by watchedVm.installedApps.collectAsStateWithLifecycle()
                val watchedApps by watchedVm.watchedApps.collectAsStateWithLifecycle()
                val dismissOriginal by watchedVm.dismissOriginal.collectAsStateWithLifecycle()
                val activeLlmModelName by watchedVm.activeLlmModelName.collectAsStateWithLifecycle()
                WatchedAppsScreen(
                    category = category,
                    installedApps = installedApps,
                    watchedApps = watchedApps,
                    activeLlmModelName = activeLlmModelName,
                    onOpenLocalAiModel = { navController.navigate(GlanceRoute.LocalAiModel) },
                    dismissOriginal = dismissOriginal,
                    onToggleDismissOriginal = watchedVm::setDismissOriginal,
                    onLoadInstalled = watchedVm::loadInstalledApps,
                    onToggleApp = watchedVm::toggleWatchedApp,
                    onBack = { navController.safePopBackStack() }
                )
            }

            composable<GlanceRoute.FlightTracker> {
                val flightVm: FlightTrackerViewModel = viewModel(factory = vmFactory)
                val flights by flightVm.flights.collectAsStateWithLifecycle()
                FlightTrackerScreen(
                    flights = flights,
                    onAddFlight = flightVm::addManualFlight,
                    onRemoveFlight = flightVm::removeFlight,
                    onOpenAirlineApps = { navController.navigate(GlanceRoute.WatchedApps(WatchedAppCategory.AIRLINE)) },
                    onBack = { navController.safePopBackStack() }
                )
            }

            composable<GlanceRoute.LocalAiModel> {
                val aiVm: LocalAiViewModel = viewModel(factory = vmFactory)
                val selectedModelId by aiVm.selectedModelId.collectAsStateWithLifecycle()
                val backendPreference by aiVm.backendPreference.collectAsStateWithLifecycle()
                val installedModels by aiVm.installedModels.collectAsStateWithLifecycle()
                val downloadState by aiVm.downloadState.collectAsStateWithLifecycle()
                val engineStatus by aiVm.engineStatus.collectAsStateWithLifecycle()
                val ruleCacheEnabled by aiVm.ruleCacheEnabled.collectAsStateWithLifecycle()
                val learnedRulesSummary by aiVm.learnedRulesSummary.collectAsStateWithLifecycle()
                val rulesVm: LearnedRulesViewModel = viewModel(factory = vmFactory)
                val modelFilePicker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri -> uri?.let(aiVm::importModel) }
                LocalAiModelScreen(
                    selectedModelId = selectedModelId,
                    backendPreference = backendPreference,
                    installedModels = installedModels,
                    downloadState = downloadState,
                    engineStatus = engineStatus,
                    onRefreshInstalled = aiVm::refreshInstalled,
                    onDownloadPreset = aiVm::download,
                    onCancelDownload = aiVm::cancelDownload,
                    onDismissDownloadError = aiVm::dismissDownloadError,
                    onImportLocalFile = { modelFilePicker.launch(arrayOf("*/*")) },
                    onSelectModel = aiVm::selectModel,
                    onDeleteModel = aiVm::deleteModel,
                    onSelectBackend = aiVm::selectBackend,
                    onWarmUp = aiVm::warmUp,
                    onUnload = aiVm::unload,
                    onOpenSandbox = { navController.navigate(GlanceRoute.TestParser) },
                    onBack = { navController.safePopBackStack() },
                    ruleCacheEnabled = ruleCacheEnabled,
                    ruleCacheSummary = learnedRulesSummary,
                    onToggleRuleCache = rulesVm::setRuleCacheEnabled,
                    onOpenLearnedRules = { navController.navigate(GlanceRoute.LearnedRules) }
                )
            }

            composable<GlanceRoute.TestParser> {
                val aiVm: LocalAiViewModel = viewModel(factory = vmFactory)
                val activeModelName by aiVm.activeModelName.collectAsStateWithLifecycle()
                val engineStatus by aiVm.engineStatus.collectAsStateWithLifecycle()
                val testResult by aiVm.testResult.collectAsStateWithLifecycle()
                val isTesting by aiVm.isTesting.collectAsStateWithLifecycle()
                val ruleCacheEnabled by aiVm.ruleCacheEnabled.collectAsStateWithLifecycle()
                TestParserScreen(
                    activeLlmModelName = activeModelName,
                    llmEngineStatus = engineStatus,
                    llmTestResult = testResult,
                    isTestingLlm = isTesting,
                    onRunLlmTest = aiVm::runTestClassification,
                    onOpenLocalAiModel = { navController.navigate(GlanceRoute.LocalAiModel) },
                    onSendTest = vm::sendTestLiveUpdate,
                    onBack = { navController.safePopBackStack() },
                    ruleCacheEnabled = ruleCacheEnabled
                )
            }

            composable<GlanceRoute.LearnedRules> {
                val rulesVm: LearnedRulesViewModel = viewModel(factory = vmFactory)
                val rules by rulesVm.rules.collectAsStateWithLifecycle()
                val ruleCacheEnabled by rulesVm.ruleCacheEnabled.collectAsStateWithLifecycle()
                LearnedRulesScreen(
                    rules = rules,
                    ruleCacheEnabled = ruleCacheEnabled,
                    onToggleRuleCache = rulesVm::setRuleCacheEnabled,
                    onToggleRule = rulesVm::setRuleEnabled,
                    onDeleteRule = rulesVm::deleteRule,
                    onClearAll = rulesVm::clearAllRules,
                    onBack = { navController.safePopBackStack() }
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
            sheetState = rememberBottomSheetState(
                SheetValue.Hidden,
                setOf(SheetValue.Hidden, SheetValue.Expanded)
            ),
            containerColor = glancePageBackground()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = stringResource(R.string.quick_actions_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                ExpressiveGroupedRow(
                    position = GroupPosition.TOP,
                    title = stringResource(R.string.qa_refresh_title),
                    subtitle = stringResource(R.string.qa_refresh_subtitle),
                    icon = Icons.Rounded.Refresh,
                    onClick = {
                        showQuickActionsSheet = false
                        vm.refreshAllEngines()
                    }
                )
                ExpressiveGroupedRow(
                    position = GroupPosition.MIDDLE,
                    title = stringResource(R.string.qa_flashlight_title),
                    subtitle = stringResource(R.string.qa_flashlight_subtitle),
                    icon = GlanceIcons.FlashlightOn,
                    onClick = {
                        showQuickActionsSheet = false
                        showFlashlightSheet = true
                    }
                )
                ExpressiveGroupedRow(
                    position = GroupPosition.MIDDLE,
                    title = stringResource(R.string.qa_flight_title),
                    subtitle = stringResource(R.string.qa_flight_subtitle),
                    icon = GlanceIcons.Flight,
                    useTertiaryBadge = true,
                    onClick = {
                        showQuickActionsSheet = false
                        navController.navigate(GlanceRoute.FlightTracker)
                    }
                )
                ExpressiveGroupedRow(
                    position = GroupPosition.MIDDLE,
                    title = stringResource(R.string.qa_sports_title),
                    subtitle = stringResource(R.string.qa_sports_subtitle),
                    icon = GlanceIcons.SportsSoccer,
                    onClick = {
                        showQuickActionsSheet = false
                        navController.navigate(GlanceRoute.SportsConfig)
                    }
                )
                ExpressiveGroupedRow(
                    position = GroupPosition.MIDDLE,
                    title = stringResource(R.string.qa_finance_title),
                    subtitle = stringResource(R.string.qa_finance_subtitle),
                    icon = GlanceIcons.TrendingUp,
                    useTertiaryBadge = true,
                    onClick = {
                        showQuickActionsSheet = false
                        navController.navigate(GlanceRoute.FinanceConfig)
                    }
                )
                ExpressiveGroupedRow(
                    position = GroupPosition.BOTTOM,
                    title = stringResource(R.string.qa_test_title),
                    subtitle = stringResource(R.string.qa_test_subtitle),
                    icon = GlanceIcons.AutoAwesome,
                    useTertiaryBadge = true,
                    onClick = {
                        showQuickActionsSheet = false
                        vm.sendTestLiveUpdate(TestUpdateStyle.METRIC)
                    }
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showFlashlightSheet) {
        FlashlightBrightnessModalSheet(
            onDismiss = { showFlashlightSheet = false },
            vm = viewModel(factory = vmFactory)
        )
    }
}

private fun NavHostController.safePopBackStack() {
    if (currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED) {
        popBackStack()
    }
}
