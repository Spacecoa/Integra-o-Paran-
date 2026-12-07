package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.data.offline.OfflineMapTileEngine
import com.example.domain.algorithms.RegionFormatters
import com.example.domain.model.IncomingDispatchOffer
import com.example.domain.model.RegionSettings
import com.example.domain.model.SimulationSpeed
import com.example.domain.model.StopType
import com.example.domain.model.VehicleType
import com.example.ui.LogisticsUiState
import com.example.ui.components.OperationalChatSheet
import com.example.ui.components.OsmdroidRouteMap
import com.example.ui.components.ProofOfDeliverySheet
import org.osmdroid.views.MapView
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapTrackingScreen(
    state: LogisticsUiState,
    tileEngine: OfflineMapTileEngine,
    userEmail: String?,
    isGoogleSignedIn: Boolean,
    onToggleOfflineMode: (Boolean) -> Unit,
    onSelectCourier: (String) -> Unit,
    onPermissionResult: (Boolean) -> Unit,
    onStartRealGps: () -> Unit,
    onToggleSimulation: () -> Unit,
    onSetSimulationSpeed: (SimulationSpeed) -> Unit,
    onTriggerIncomingOffer: () -> Unit,
    onAcceptIncomingOffer: () -> Unit,
    onDismissIncomingOffer: () -> Unit,
    onSimulateOffRoute: () -> Unit,
    onRecalculateRoute: () -> Unit,
    onCenterCamera: () -> Unit,
    onCompleteNextStopWithPod: (String, String?, Int) -> Unit,
    onCancelDelivery: (String) -> Unit,
    onInsertUrgentOrder: () -> Unit,
    onSendChatMessage: (String, String) -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onResetDemo: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var mapViewRef by remember { mutableStateOf<MapView?>(null) }
    var showCourierPicker by remember { mutableStateOf(false) }
    var showTestDeck by remember { mutableStateOf(false) }
    var showOverlayMenu by remember { mutableStateOf(false) }
    var showCancelConfirmDialog by remember { mutableStateOf(false) }
    var showPodSheet by remember { mutableStateOf(false) }
    var showOpsChatSheet by remember { mutableStateOf(false) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        onPermissionResult(granted)
    }

    fun requestOrStartGps() {
        val fineGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            onStartRealGps()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Full-bleed Map powered by OpenStreetMap / ArcGIS API + Offline Vector Fallback
        OsmdroidRouteMap(
            tileEngine = tileEngine,
            routePlan = state.routePlan,
            activeOrders = state.activeCourierOrders,
            telemetry = state.telemetry,
            couriers = state.couriers,
            activeCourierId = state.activeCourierId,
            activeVehicleType = state.activeCourier?.vehicleType ?: VehicleType.MOTO_EXPRESS,
            offlineModeEnabled = state.offlineModeEnabled,
            centerTrigger = state.centerCameraTrigger,
            modifier = Modifier.fillMaxSize(),
            onMapViewReady = { mapViewRef = it }
        )

        // Minimalist Top Floating Pills (Driver | Live Sim + API/Offline)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Driver Selector Pill
                Surface(
                    onClick = { showCourierPicker = true },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    shadowElevation = 1.dp,
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("driver_selector_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        state.telemetry.isOffRoute -> MaterialTheme.colorScheme.error
                                        state.telemetry.isSimulatingRoute -> MaterialTheme.colorScheme.tertiary
                                        else -> MaterialTheme.colorScheme.secondary
                                    }
                                )
                        )
                        Text(
                            text = state.activeCourier?.name?.substringBefore(" ") ?: "Frota",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Trocar entregador",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Quick 1-Tap Live Simulation Pill
                    Surface(
                        onClick = onToggleSimulation,
                        shape = CircleShape,
                        color = if (state.telemetry.isSimulatingRoute) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("top_simulate_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (state.telemetry.isSimulatingRoute) Icons.Default.Stop else Icons.Default.PlayArrow,
                                contentDescription = "Alternar simulação em tempo real",
                                modifier = Modifier.size(16.dp),
                                tint = if (state.telemetry.isSimulatingRoute) {
                                    MaterialTheme.colorScheme.onTertiary
                                } else {
                                    MaterialTheme.colorScheme.onPrimary
                                }
                            )
                            Text(
                                text = if (state.telemetry.isSimulatingRoute) "Ao Vivo" else "Simular",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = if (state.telemetry.isSimulatingRoute) {
                                    MaterialTheme.colorScheme.onTertiary
                                } else {
                                    MaterialTheme.colorScheme.onPrimary
                                }
                            )
                        }
                    }

                    // Free Map API / Offline Mode Pill
                    Surface(
                        onClick = { onToggleOfflineMode(!state.offlineModeEnabled) },
                        shape = CircleShape,
                        color = if (state.offlineModeEnabled) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            1.dp,
                            if (state.offlineModeEnabled) {
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.outline
                            }
                        ),
                        shadowElevation = 1.dp,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("offline_mode_chip")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (state.offlineModeEnabled) Icons.Default.CloudOff else Icons.Default.Public,
                                contentDescription = "Alternar modo offline",
                                modifier = Modifier.size(15.dp),
                                tint = if (state.offlineModeEnabled) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.tertiary
                                }
                            )
                            Text(
                                text = if (state.offlineModeEnabled) "Offline" else "API",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (state.offlineModeEnabled) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                }
            }

            // Off-Route Alert Banner
            AnimatedVisibility(visible = state.telemetry.isOffRoute) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f)),
                    shadowElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Fora da rota (${state.telemetry.distanceOffRouteMeters.roundToInt()} m)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "Recálculo pronto (${if (state.offlineModeEnabled) "A* Offline" else "OSRM / A*"})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Button(
                            onClick = onRecalculateRoute,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("recalculate_route_button")
                        ) {
                            Text("Recalcular")
                        }
                    }
                }
            }

            // Live Uber/99 Incoming Dispatch Offer Card (During Test Simulation)
            AnimatedVisibility(visible = state.incomingOffer != null) {
                state.incomingOffer?.let { offer ->
                    IncomingOfferOverlayCard(
                        offer = offer,
                        regionSettings = state.regionSettings,
                        onAccept = onAcceptIncomingOffer,
                        onDismiss = onDismissIncomingOffer
                    )
                }
            }
        }

        // Consolidated Minimalist Map Controls Capsule + Chat Trigger
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 2.dp
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconButton(
                        onClick = { mapViewRef?.controller?.zoomIn() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("zoom_in_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Aproximar",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    HorizontalDivider(
                        modifier = Modifier.width(28.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    IconButton(
                        onClick = { mapViewRef?.controller?.zoomOut() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("zoom_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Remove,
                            contentDescription = "Afastar",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    HorizontalDivider(
                        modifier = Modifier.width(28.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    IconButton(
                        onClick = onCenterCamera,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("center_map_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MyLocation,
                            contentDescription = "Centralizar mapa",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }

            SmallFloatingActionButton(
                onClick = { showOpsChatSheet = true },
                shape = CircleShape,
                elevation = FloatingActionButtonDefaults.elevation(
                    defaultElevation = 2.dp,
                    pressedElevation = 4.dp
                ),
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("open_ops_chat_fab")
            ) {
                BadgedBox(
                    badge = {
                        if (state.opsMessages.isNotEmpty()) {
                            Badge { Text("${state.opsMessages.size}") }
                        }
                    }
                ) {
                    Icon(
                        imageVector = Icons.Default.Forum,
                        contentDescription = "Chat operacional com central",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Floating Uber/99 Bottom Delivery Overlay (Status, ETA, Driver Name)
        val nextStop = state.routePlan.stops.firstOrNull()
        val courier = state.activeCourier
        val arrivalClock = remember(
            state.telemetry.etaToNextStopMin,
            state.telemetry.timestampMs,
            state.regionSettings.timeZoneId
        ) {
            RegionFormatters.formatArrivalClock(
                baseTimestampMs = state.telemetry.timestampMs,
                etaMinutes = state.telemetry.etaToNextStopMin.coerceAtLeast(1),
                timeZoneId = state.regionSettings.timeZoneId
            )
        }
        val deliveryStatusText = when {
            state.telemetry.isOffRoute -> "Recalculando trajeto"
            nextStop == null -> "Entregas concluídas"
            nextStop.stopType == StopType.COLETA -> "A caminho da coleta"
            else -> "Em trânsito para entrega"
        }

        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            shadowElevation = 3.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .testTag("delivery_bottom_overlay")
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Minimalist drag indicator
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(28.dp)
                        .height(3.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outline)
                )

                AnimatedVisibility(visible = state.telemetry.isSimulatingRoute) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "AO VIVO • ${RegionFormatters.formatSpeed(state.telemetry.speedKmh, state.regionSettings)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            SimulationSpeed.entries.forEach { spd ->
                                val selected = state.telemetry.simulationSpeed == spd
                                Surface(
                                    onClick = { onSetSimulationSpeed(spd) },
                                    shape = CircleShape,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.tertiary
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainer
                                    },
                                    modifier = Modifier
                                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                        .testTag("sim_speed_${spd.name}")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 10.dp)
                                    ) {
                                        Text(
                                            text = spd.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onTertiary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Section 1: Animated Live Delivery Status & Hero ETA
                val targetStatusColor = when {
                    state.telemetry.isOffRoute -> MaterialTheme.colorScheme.error
                    nextStop == null -> MaterialTheme.colorScheme.secondary
                    nextStop.stopType == StopType.COLETA -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.tertiary
                }
                val animatedStatusColor by animateColorAsState(
                    targetValue = targetStatusColor,
                    animationSpec = tween(durationMillis = 380),
                    label = "status_color_transition"
                )
                val isTrackingPulseActive = nextStop != null ||
                    state.telemetry.isRealGps ||
                    state.telemetry.isSimulatingRoute

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AnimatedStatusBeacon(
                                color = animatedStatusColor,
                                isPulsing = isTrackingPulseActive
                            )
                            AnimatedContent(
                                targetState = deliveryStatusText,
                                transitionSpec = {
                                    (fadeIn(tween(240)) + slideInVertically { it / 3 }) togetherWith
                                        (fadeOut(tween(180)) + slideOutVertically { -it / 3 })
                                },
                                label = "delivery_status_text_transition"
                            ) { statusLabel ->
                                Text(
                                    text = statusLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (state.telemetry.isOffRoute) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                            }
                        }

                        AnimatedContent(
                            targetState = nextStop?.addressLabel ?: "Todas as entregas finalizadas",
                            transitionSpec = {
                                fadeIn(tween(260)) togetherWith fadeOut(tween(180))
                            },
                            label = "destination_address_transition"
                        ) { address ->
                            Text(
                                text = address,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    if (nextStop != null) {
                        Column(
                            horizontalAlignment = Alignment.End,
                            modifier = Modifier.padding(start = 12.dp)
                        ) {
                            AnimatedContent(
                                targetState = state.telemetry.etaToNextStopMin,
                                transitionSpec = {
                                    (fadeIn(tween(220)) + slideInVertically { it / 4 }) togetherWith
                                        (fadeOut(tween(160)) + slideOutVertically { -it / 4 })
                                },
                                label = "eta_transition"
                            ) { etaMin ->
                                Text(
                                    text = "$etaMin min",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "Chegada $arrivalClock",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Section 1B: Dynamic ETA-Driven Delivery Journey Progress Bar
                if (nextStop != null || state.completedOrdersCount > 0) {
                    DeliveryJourneyProgressBar(
                        progressFraction = state.telemetry.journeyProgressByEta,
                        remainingEtaMin = state.telemetry.totalRemainingEtaMin,
                        stopsRemaining = state.routePlan.stops.size,
                        isCompleted = nextStop == null,
                        isOffRoute = state.telemetry.isOffRoute,
                        accentColor = animatedStatusColor
                    )
                }

                // Section 1C: Flat Estimated Delivery Cost based on Current Route Distance & Region Settings
                if (nextStop != null && state.routePlan.totalDistanceKm > 0.0) {
                    val distanceText = RegionFormatters.formatDistance(state.routePlan.totalDistanceKm, state.regionSettings)
                    val costText = RegionFormatters.formatCost(state.routePlan.estimatedDeliveryCostBrl, state.regionSettings)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics {
                                contentDescription = "Custo estimado da entrega $costText para rota atual de $distanceText"
                            }
                            .testTag("delivery_estimated_cost_row"),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Rota atual • $distanceText",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = "Est.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                AnimatedContent(
                                    targetState = costText,
                                    transitionSpec = {
                                        (fadeIn(tween(220)) + slideInVertically { it / 3 }) togetherWith
                                            (fadeOut(tween(160)) + slideOutVertically { -it / 3 })
                                    },
                                    label = "estimated_cost_transition"
                                ) { formattedCost ->
                                    Text(
                                        text = formattedCost,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.testTag("delivery_estimated_cost_value")
                                    )
                                }
                            }
                        }
                        if (state.corridorPrefetchedTilesCount > 0 || state.telemetry.rejectedGpsJumpsCount > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (state.corridorPrefetchedTilesCount > 0) {
                                    Text(
                                        text = "Corredor offline: ${state.corridorPrefetchedTilesCount} tiles",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                if (state.telemetry.rejectedGpsJumpsCount > 0) {
                                    Text(
                                        text = "Anti-salto GPS: ${state.telemetry.rejectedGpsJumpsCount}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Section 2: Clean Uber/99 Driver Info Strip + Primary Action
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                            .clickable { showCourierPicker = true },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Driver Initials Avatar
                        val initials = remember(courier?.name) {
                            courier?.name
                                ?.split(" ")
                                ?.filter { it.isNotBlank() }
                                ?.take(2)
                                ?.joinToString("") { it.first().uppercase() }
                                ?: "RG"
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = initials,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = courier?.name ?: "Entregador",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (courier != null) {
                                    Text(
                                        text = "★ ${"%.1f".format(courier.rating)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = if (nextStop != null) {
                                    "${courier?.plateOrCode ?: ""} • ${RegionFormatters.formatDistance(state.telemetry.distanceToNextStopKm, state.regionSettings)}"
                                } else {
                                    courier?.plateOrCode ?: "Disponível"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(6.dp))

                    if (nextStop != null) {
                        Button(
                            onClick = { showPodSheet = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("complete_stop_button")
                        ) {
                            Text(
                                text = if (nextStop.stopType == StopType.COLETA) "Coletar" else "Entregar",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Button(
                            onClick = onResetDemo,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("reset_demo_button")
                        ) {
                            Text("Novo Turno")
                        }
                    }

                    // Discreet Settings / Options Menu inside Delivery Overlay
                    Box {
                        IconButton(
                            onClick = { showOverlayMenu = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("delivery_overlay_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.MoreVert,
                                contentDescription = "Opções da entrega",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        DropdownMenu(
                            expanded = showOverlayMenu,
                            onDismissRequest = { showOverlayMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Chat com a Central") },
                                leadingIcon = {
                                    Icon(Icons.Default.Forum, contentDescription = null)
                                },
                                onClick = {
                                    showOverlayMenu = false
                                    showOpsChatSheet = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Trocar motorista") },
                                leadingIcon = {
                                    Icon(Icons.Default.Person, contentDescription = null)
                                },
                                onClick = {
                                    showOverlayMenu = false
                                    showCourierPicker = true
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(if (showTestDeck) "Ocultar testes" else "Testes em tempo real")
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.Tune, contentDescription = null)
                                },
                                onClick = {
                                    showOverlayMenu = false
                                    showTestDeck = !showTestDeck
                                }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(if (isGoogleSignedIn) "Sair da conta Google" else "Conectar conta Google")
                                },
                                leadingIcon = {
                                    Icon(Icons.Default.SwitchAccount, contentDescription = null)
                                },
                                onClick = {
                                    showOverlayMenu = false
                                    if (isGoogleSignedIn) onSignOut() else onSignIn()
                                }
                            )
                            if (nextStop != null) {
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = "Cancelar entrega",
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.Cancel,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        showOverlayMenu = false
                                        showCancelConfirmDialog = true
                                    },
                                    modifier = Modifier.testTag("menu_cancel_delivery")
                                )
                            }
                        }
                    }
                }

                // Real-time test deck opens cleanly via the overflow (⋮) menu to keep the map unobstructed
                AnimatedVisibility(visible = showTestDeck) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AssistChip(
                            onClick = onToggleSimulation,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("toggle_sim_button"),
                            label = { Text(if (state.telemetry.isSimulatingRoute) "Parar Rota" else "Simular Rota") },
                            leadingIcon = {
                                Icon(
                                    if (state.telemetry.isSimulatingRoute) Icons.Default.Stop else Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        )
                        AssistChip(
                            onClick = onTriggerIncomingOffer,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("trigger_offer_button"),
                            label = { Text("Oferta 99/Uber") },
                            leadingIcon = {
                                Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                        AssistChip(
                            onClick = onSimulateOffRoute,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("simulate_deviation_button"),
                            label = { Text("Testar Desvio") },
                            leadingIcon = {
                                Icon(Icons.Default.TurnSharpRight, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                        AssistChip(
                            onClick = onInsertUrgentOrder,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("insert_urgent_order_button"),
                            label = { Text("+ Urgente") },
                            leadingIcon = {
                                Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                        AssistChip(
                            onClick = { requestOrStartGps() },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("real_gps_button"),
                            label = { Text(if (state.telemetry.isRealGps) "GPS Ativo" else "GPS Real") },
                            leadingIcon = {
                                Icon(Icons.Default.GpsFixed, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            }
        }
    }

    val stopToCancel = state.routePlan.stops.firstOrNull()
    if (showCancelConfirmDialog && stopToCancel != null) {
        AlertDialog(
            onDismissRequest = { showCancelConfirmDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = {
                Text(
                    text = "Cancelar entrega ${stopToCancel.orderCode}?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "A entrega para ${stopToCancel.clientName} (${stopToCancel.addressLabel}) será removida da rota atual e devolvida à fila de pedidos.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            dismissButton = {
                TextButton(
                    onClick = { showCancelConfirmDialog = false },
                    modifier = Modifier.testTag("cancel_dialog_dismiss")
                ) {
                    Text("Voltar")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCancelDelivery(stopToCancel.orderId)
                        showCancelConfirmDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("cancel_dialog_confirm")
                ) {
                    Text("Confirmar cancelamento")
                }
            }
        )
    }

    if (showCourierPicker) {
        ModalBottomSheet(onDismissRequest = { showCourierPicker = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Selecionar Unidade",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                state.couriers.forEach { courier ->
                    val selected = courier.id == state.activeCourierId
                    Surface(
                        onClick = {
                            onSelectCourier(courier.id)
                            showCourierPicker = false
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .testTag("courier_chip_${courier.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(courier.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    courier.plateOrCode,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (selected) {
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = "Selecionado",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (showPodSheet && stopToCancel != null) {
        ProofOfDeliverySheet(
            stop = stopToCancel,
            onDismiss = { showPodSheet = false },
            onConfirmWithPod = { receiverName, photoUri, strokesCount ->
                showPodSheet = false
                onCompleteNextStopWithPod(receiverName, photoUri, strokesCount)
            },
            onConfirmQuick = {
                showPodSheet = false
                onCompleteNextStopWithPod("", null, 0)
            }
        )
    }

    if (showOpsChatSheet) {
        OperationalChatSheet(
            messages = state.opsMessages,
            activeCourierName = state.activeCourier?.name ?: "Motorista",
            userEmail = userEmail,
            isGoogleSignedIn = isGoogleSignedIn,
            isCloudSynced = state.isCloudSynced,
            cloudSyncError = state.cloudSyncError,
            regionSettings = state.regionSettings,
            onSendMessage = onSendChatMessage,
            onSignIn = {
                showOpsChatSheet = false
                onSignIn()
            },
            onSignOut = {
                showOpsChatSheet = false
                onSignOut()
            },
            onDismiss = { showOpsChatSheet = false }
        )
    }
}

@Composable
private fun IncomingOfferOverlayCard(
    offer: IncomingDispatchOffer,
    regionSettings: RegionSettings,
    onAccept: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("incoming_offer_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = RegionFormatters.formatCost(offer.order.payoutBrl, regionSettings),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondary
                ) {
                    Text(
                        text = "${offer.matchScore}% match • ${offer.remainingSeconds}s",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            LinearProgressIndicator(
                progress = { (offer.remainingSeconds.toFloat() / offer.totalSeconds.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape),
                color = MaterialTheme.colorScheme.secondary,
                trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.25f)
            )

            Text(
                text = "${offer.order.pickupLabel} → ${offer.order.dropoffLabel}",
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("reject_offer_button")
                ) {
                    Text("Recusar")
                }
                Button(
                    onClick = onAccept,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    ),
                    modifier = Modifier
                        .weight(1.5f)
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("accept_offer_button")
                ) {
                    Text("Aceitar Corrida", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun AnimatedStatusBeacon(
    color: Color,
    isPulsing: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "live_beacon_pulse")
    val haloScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 2.4f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "beacon_halo_scale"
    )
    val haloAlpha by infiniteTransition.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "beacon_halo_alpha"
    )
    val coreScale by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "beacon_core_scale"
    )

    Box(
        modifier = modifier.size(18.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isPulsing) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .graphicsLayer {
                        scaleX = haloScale
                        scaleY = haloScale
                        alpha = haloAlpha
                    }
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Box(
            modifier = Modifier
                .size(9.dp)
                .graphicsLayer {
                    if (isPulsing) {
                        scaleX = coreScale
                        scaleY = coreScale
                    }
                }
                .clip(CircleShape)
                .background(color)
        )
    }
}

@Composable
private fun DeliveryJourneyProgressBar(
    progressFraction: Float,
    remainingEtaMin: Int,
    stopsRemaining: Int,
    isCompleted: Boolean,
    isOffRoute: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val clampedTarget = if (isCompleted) 1f else progressFraction.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clampedTarget,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "eta_journey_progress"
    )
    val pct = (animatedProgress * 100f).roundToInt().coerceIn(0, 100)
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val nodeSurfaceColor = MaterialTheme.colorScheme.surface

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = if (isCompleted) {
                    "Entrega 100% concluída"
                } else {
                    "Progresso da entrega baseado no ETA: $pct por cento concluído, faltam $remainingEtaMin minutos"
                }
            }
            .testTag("delivery_journey_progress_bar"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isCompleted) {
                    "Trajeto concluído • 100%"
                } else {
                    "Trajeto $pct% concluído"
                },
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = when {
                    isCompleted -> "Finalizado"
                    isOffRoute -> "Recalculando ETA"
                    stopsRemaining > 1 -> "ETA total $remainingEtaMin min • $stopsRemaining paradas"
                    else -> "Falta $remainingEtaMin min"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (isOffRoute) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
        ) {
            val barHeight = 4.dp.toPx()
            val radius = barHeight / 2f
            val cy = size.height / 2f
            val padX = 5.dp.toPx()
            val usableWidth = (size.width - padX * 2f).coerceAtLeast(1f)
            val fillWidth = usableWidth * animatedProgress

            // Base track
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(padX, cy - radius),
                size = Size(usableWidth, barHeight),
                cornerRadius = CornerRadius(radius, radius)
            )

            // Active progress bar based on remaining ETA
            if (fillWidth > 0.5f) {
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(padX, cy - radius),
                    size = Size(fillWidth, barHeight),
                    cornerRadius = CornerRadius(radius, radius)
                )
            }

            // Start & Destination milestone anchors
            drawCircle(
                color = if (animatedProgress > 0.01f) accentColor else trackColor,
                radius = 3.dp.toPx(),
                center = Offset(padX, cy)
            )
            drawCircle(
                color = if (animatedProgress >= 0.99f) accentColor else trackColor,
                radius = 3.dp.toPx(),
                center = Offset(padX + usableWidth, cy)
            )

            // Live journey position thumb
            val thumbX = padX + fillWidth
            drawCircle(
                color = nodeSurfaceColor,
                radius = 4.5.dp.toPx(),
                center = Offset(thumbX, cy)
            )
            drawCircle(
                color = accentColor,
                radius = 3.dp.toPx(),
                center = Offset(thumbX, cy)
            )
        }
    }
}
