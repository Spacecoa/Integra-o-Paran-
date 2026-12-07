package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.LogisticsViewModel
import com.example.ui.screens.*
import com.example.ui.theme.RotaGridTheme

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
    OFFLINE("offline", "Offline", Icons.Filled.OfflinePin, Icons.Outlined.OfflinePin, "nav_offline")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: LogisticsViewModel = viewModel()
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

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useRail = maxWidth >= 600.dp

                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        bottomBar = {
                            if (!useRail) {
                                NavigationBar(
                                    windowInsets = WindowInsets.navigationBars,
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
                                            label = { Text(dest.label) }
                                        )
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
                                                Icon(
                                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                    contentDescription = dest.label
                                                )
                                            },
                                            label = { Text(dest.label) }
                                        )
                                    }
                                }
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
                                        onCompleteNextStop = viewModel::completeNextStop,
                                        onCancelDelivery = viewModel::cancelActiveDelivery,
                                        onInsertUrgentOrder = viewModel::insertUrgentOrderMidRoute,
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
                                composable(AppDestination.OFFLINE.route) {
                                    OfflineMapsScreen(
                                        state = state,
                                        onToggleOfflineMode = viewModel::toggleOfflineMode,
                                        onToggleDarkTheme = viewModel::toggleDarkTheme,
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
    }
}
