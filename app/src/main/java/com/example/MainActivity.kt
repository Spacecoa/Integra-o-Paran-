package com.example

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.room.Room
import com.example.data.local.LogisticsDatabase
import com.example.data.location.LiveLocationTracker
import com.example.data.offline.OfflineMapTileEngine
import com.example.data.preferences.AppPreferences
import com.example.data.remote.CloudFleetRepository
import com.example.data.repository.LogisticsRepository
import com.example.ui.LogisticsViewModel
import com.example.ui.screens.*
import com.example.ui.theme.RotaGridTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

private enum class AppDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    MAP("map", "Mapa", Icons.Filled.Map, Icons.Outlined.Map, "nav_map"),
    DISPATCH("dispatch", "Pedidos", Icons.Filled.Hub, Icons.Outlined.Hub, "nav_dispatch"),
    OPTIMIZER("optimizer", "Rotas", Icons.AutoMirrored.Filled.AltRoute, Icons.AutoMirrored.Filled.AltRoute, "nav_optimizer"),
    HISTORY("history", "Histórico", Icons.Filled.History, Icons.Outlined.History, "nav_history"),
    OFFLINE("offline", "Offline", Icons.Filled.OfflinePin, Icons.Outlined.OfflinePin, "nav_offline")
}

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RotaGridAppRoot()
        }
    }
}

@Composable
private fun RotaGridAppRoot(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser
    var showOptionalAuthScreen by remember { mutableStateOf(false) }

    LaunchedEffect(user?.uid) {
        if (user != null) {
            showOptionalAuthScreen = false
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        key(user?.uid ?: "local_test_session") {
            MainAuthenticatedContent(
                currentUserId = user?.uid,
                userEmail = user?.email,
                onRequestSignIn = { showOptionalAuthScreen = true }
            )
        }

        if (showOptionalAuthScreen) {
            BackHandler { showOptionalAuthScreen = false }
            RotaGridTheme(darkTheme = false) {
                AuthScreen(
                    onAuthSuccess = { showOptionalAuthScreen = false },
                    onContinueWithoutLogin = { showOptionalAuthScreen = false }
                )
            }
        }
    }
}

@Composable
private fun MainAuthenticatedContent(
    currentUserId: String?,
    userEmail: String?,
    onRequestSignIn: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: LogisticsViewModel = viewModel(
        key = currentUserId ?: "local_test_session",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                val db = Room.databaseBuilder(
                    app,
                    LogisticsDatabase::class.java,
                    "rotagrid_logistics.db"
                ).fallbackToDestructiveMigration(true).build()
                val tileEngine = OfflineMapTileEngine(app)
                val preferences = AppPreferences(app)
                val repository = LogisticsRepository(db.logisticsDao(), tileEngine)
                val locationTracker = LiveLocationTracker(app)
                val cloudRepository = CloudFleetRepository(app)
                LogisticsViewModel(
                    tileEngine = tileEngine,
                    preferences = preferences,
                    repository = repository,
                    locationTracker = locationTracker,
                    cloudRepository = cloudRepository,
                    currentUserId = currentUserId
                )
            }
        }
    )

    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    RotaGridTheme(darkTheme = state.darkThemeEnabled) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route ?: AppDestination.MAP.route

        fun navigateTo(route: String) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        val handleSignOut: () -> Unit = {
            viewModel.stopTracking()
            performGoogleSignOut(
                credentialManager = credentialManager,
                scope = scope
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (!useRail) {
                        Column {
                            HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                            NavigationBar(
                                windowInsets = WindowInsets.navigationBars,
                                tonalElevation = 0.dp,
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                AppDestination.entries.forEach { dest ->
                                    val selected = currentRoute == dest.route
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateTo(dest.route) },
                                        modifier = Modifier.testTag(dest.testTag),
                                        icon = {
                                            BadgedBox(
                                                badge = {
                                                    if (dest == AppDestination.DISPATCH && state.pendingOrders.isNotEmpty()) {
                                                        Badge { Text("${state.pendingOrders.size}") }
                                                    }
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                    contentDescription = dest.label
                                                )
                                            }
                                        },
                                        label = {
                                            Text(
                                                text = dest.label,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            Spacer(modifier = Modifier.statusBarsPadding())
                            AppDestination.entries.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.route) },
                                    modifier = Modifier.testTag(dest.testTag),
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (dest == AppDestination.DISPATCH && state.pendingOrders.isNotEmpty()) {
                                                    Badge { Text("${state.pendingOrders.size}") }
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = dest.label
                                            )
                                        }
                                    },
                                    label = { Text(dest.label) }
                                )
                            }
                        }
                        VerticalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                    }

                    NavHost(
                        navController = navController,
                        startDestination = AppDestination.MAP.route,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(AppDestination.MAP.route) {
                            MapTrackingScreen(
                                state = state,
                                tileEngine = viewModel.tileEngine,
                                userEmail = userEmail,
                                isGoogleSignedIn = currentUserId != null,
                                onToggleOfflineMode = viewModel::toggleOfflineMode,
                                onSelectCourier = viewModel::selectCourier,
                                onPermissionResult = viewModel::onLocationPermissionResult,
                                onStartRealGps = viewModel::startRealGpsTracking,
                                onToggleSimulation = viewModel::toggleRouteSimulation,
                                onSetSimulationSpeed = viewModel::setSimulationSpeed,
                                onTriggerIncomingOffer = viewModel::triggerIncomingOfferSimulation,
                                onAcceptIncomingOffer = viewModel::acceptIncomingOffer,
                                onDismissIncomingOffer = viewModel::dismissIncomingOffer,
                                onSimulateOffRoute = viewModel::simulateOffRouteDeviation,
                                onRecalculateRoute = viewModel::recalculateRouteFromCurrentPosition,
                                onCenterCamera = viewModel::centerCamera,
                                onCompleteNextStopWithPod = viewModel::completeNextStopWithPod,
                                onCancelDelivery = viewModel::cancelActiveDelivery,
                                onInsertUrgentOrder = viewModel::insertUrgentOrderMidRoute,
                                onSendChatMessage = viewModel::sendOperationalChatMessage,
                                onSignIn = onRequestSignIn,
                                onSignOut = handleSignOut,
                                onResetDemo = viewModel::resetDemoScenario
                            )
                        }
                        composable(AppDestination.DISPATCH.route) {
                            DispatchBrokerageScreen(
                                state = state,
                                onAssignOrder = viewModel::assignOrderToCourier,
                                onAutoDispatchAll = viewModel::runAutoDispatchAll,
                                onCreateOrder = viewModel::createCustomOrder,
                                modifier = Modifier.statusBarsPadding()
                            )
                        }
                        composable(AppDestination.OPTIMIZER.route) {
                            RouteOptimizerScreen(
                                state = state,
                                onSelectObjective = viewModel::setRouteObjective,
                                onToggle2Opt = viewModel::toggleUse2Opt,
                                onApplyToMap = { navigateTo(AppDestination.MAP.route) },
                                modifier = Modifier.statusBarsPadding()
                            )
                        }
                        composable(AppDestination.HISTORY.route) {
                            TripHistoryScreen(
                                state = state,
                                modifier = Modifier.statusBarsPadding()
                            )
                        }
                        composable(AppDestination.OFFLINE.route) {
                            OfflineMapsScreen(
                                state = state,
                                onToggleOfflineMode = viewModel::toggleOfflineMode,
                                onToggleDarkTheme = viewModel::toggleDarkTheme,
                                onSelectDistanceUnit = viewModel::setDistanceUnit,
                                onSelectCurrency = viewModel::setCurrency,
                                onSelectTimeZone = viewModel::setTimeZoneId,
                                onSetTariffMultiplier = viewModel::setTariffMultiplier,
                                onDownloadRegion = viewModel::downloadOfflineRegion,
                                onDeleteRegion = viewModel::deleteOfflineRegion,
                                modifier = Modifier.statusBarsPadding()
                            )
                        }
                    }
                }
            }
        }
    }
}
