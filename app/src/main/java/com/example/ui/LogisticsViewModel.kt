package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.location.LiveLocationTracker
import com.example.data.location.LocationFilterOutcome
import com.example.data.offline.OfflineMapTileEngine
import com.example.data.preferences.AppPreferences
import com.example.data.remote.CloudFleetRepository
import com.example.data.remote.DispatchOrderSync
import com.example.data.remote.OperationalChatMessage
import com.example.data.repository.LogisticsRepository
import com.example.domain.algorithms.DispatchMatchingEngine
import com.example.domain.algorithms.GeoUtils
import com.example.domain.algorithms.OfflineRoadRouter
import com.example.domain.algorithms.RouteOptimizer
import com.example.domain.model.*
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class LogisticsViewModel(
    val tileEngine: OfflineMapTileEngine,
    private val preferences: AppPreferences,
    private val repository: LogisticsRepository,
    private val locationTracker: LiveLocationTracker,
    private val cloudRepository: CloudFleetRepository,
    private val currentUserId: String? = null
) : ViewModel() {

    private data class ExtraUiParams(
        val regionSettings: RegionSettings = RegionSettings(),
        val proofs: List<ProofOfDeliveryRecord> = emptyList(),
        val opsMessages: List<OperationalChatMessage> = emptyList(),
        val cloudDispatches: List<DispatchOrderSync> = emptyList(),
        val cloudError: String? = null,
        val corridorTiles: Int = 0,
        val isPrefetching: Boolean = false
    )

    private val activeCourierId = MutableStateFlow("c1")
    private val telemetryState = MutableStateFlow(LiveTelemetryState())
    private val simulatedFleetPositions = MutableStateFlow<Map<String, LatLngPoint>>(emptyMap())
    private val osrmRouteOverlay = MutableStateFlow<Pair<String, Pair<OptimizedRoutePlan, Boolean>>?>(null)
    private val incomingOfferFlow = MutableStateFlow<IncomingDispatchOffer?>(null)
    private val hasLocationPermission = MutableStateFlow(false)
    private val centerCameraTrigger = MutableStateFlow(0)
    private val snackbarMessage = MutableStateFlow<String?>(null)
    private val cloudErrorFlow = MutableStateFlow<String?>(null)
    private val corridorPrefetchState = MutableStateFlow(0 to false)
    private val localOpsMessagesFlow = MutableStateFlow<List<OperationalChatMessage>>(emptyList())

    private var gpsJob: Job? = null
    private var simJob: Job? = null
    private var offerTimerJob: Job? = null
    private var prefetchJob: Job? = null
    private var simProgress: Double = 0.0
    private var lastOsrmKey: String = ""
    private var lastPrefetchKey: String = ""
    private var lastCloudTelemetrySyncMs: Long = 0L
    private val journeyBaselineEtaMap = mutableMapOf<String, Double>()

    private val safeOpsMessagesFlow: Flow<List<OperationalChatMessage>> =
        if (currentUserId == null) {
            localOpsMessagesFlow
        } else {
            cloudRepository.observeOpsMessages(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w("LogisticsVM", "Erro ao observar chat operacional", root)
                    cloudErrorFlow.value = root.localizedMessage ?: "Sincronização offline temporária"
                    emit(emptyList())
                }
        }

    private val safeCloudDispatchesFlow: Flow<List<DispatchOrderSync>> =
        if (currentUserId == null) {
            flowOf(emptyList())
        } else {
            cloudRepository.observeDispatches(currentUserId)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val root = firestoreError ?: error
                    Log.w("LogisticsVM", "Erro ao observar corridas na nuvem", root)
                    emit(emptyList())
                }
        }

    private val extraParamsFlow: Flow<ExtraUiParams> = combine(
        preferences.regionSettings,
        repository.proofsOfDelivery,
        safeOpsMessagesFlow,
        safeCloudDispatchesFlow,
        cloudErrorFlow,
        corridorPrefetchState
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        ExtraUiParams(
            regionSettings = values[0] as RegionSettings,
            proofs = values[1] as List<ProofOfDeliveryRecord>,
            opsMessages = values[2] as List<OperationalChatMessage>,
            cloudDispatches = values[3] as List<DispatchOrderSync>,
            cloudError = values[4] as String?,
            corridorTiles = (values[5] as Pair<Int, Boolean>).first,
            isPrefetching = (values[5] as Pair<Int, Boolean>).second
        )
    }

    val uiState: StateFlow<LogisticsUiState> = combine(
        repository.orders,
        repository.couriers,
        repository.offlineRegions,
        preferences.offlineModeEnabled,
        preferences.use2OptOptimization,
        preferences.routeObjective,
        preferences.darkThemeEnabled,
        activeCourierId,
        telemetryState,
        simulatedFleetPositions,
        osrmRouteOverlay,
        incomingOfferFlow,
        hasLocationPermission,
        centerCameraTrigger,
        snackbarMessage,
        extraParamsFlow
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val orders = values[0] as List<DeliveryOrder>
        @Suppress("UNCHECKED_CAST")
        val rawCouriers = values[1] as List<Courier>
        @Suppress("UNCHECKED_CAST")
        val regions = values[2] as List<OfflineMapRegion>
        val offlineMode = values[3] as Boolean
        val use2Opt = values[4] as Boolean
        val objective = values[5] as RouteObjective
        val darkTheme = values[6] as Boolean
        val selectedCourierId = values[7] as String
        val rawTelemetry = values[8] as LiveTelemetryState
        @Suppress("UNCHECKED_CAST")
        val fleetPositions = values[9] as Map<String, LatLngPoint>
        @Suppress("UNCHECKED_CAST")
        val osrmCached = values[10] as Pair<String, Pair<OptimizedRoutePlan, Boolean>>?
        val incomingOffer = values[11] as IncomingDispatchOffer?
        val permGranted = values[12] as Boolean
        val centerTrigger = values[13] as Int
        val snack = values[14] as String?
        val extra = values[15] as ExtraUiParams

        tileEngine.forceOfflineMode = offlineMode
        tileEngine.useDarkCartography = darkTheme

        val couriers = rawCouriers.map { c ->
            val simPt = fleetPositions[c.id]
            if (simPt != null) c.copy(currentLat = simPt.lat, currentLon = simPt.lon) else c
        }

        val activeCourier = couriers.find { it.id == selectedCourierId } ?: couriers.firstOrNull()
        val cachedRegionIds = regions.filter { it.isDownloaded }.map { it.id }.toSet()

        val activeOrdersForCourier = orders.filter {
            it.assignedCourierId == (activeCourier?.id ?: selectedCourierId) &&
                it.status != OrderStatus.ENTREGUE
        }

        val origin = if (rawTelemetry.isRealGps || rawTelemetry.isSimulatingRoute || rawTelemetry.isOffRoute) {
            LatLngPoint(rawTelemetry.lat, rawTelemetry.lon, "Posição Atual")
        } else {
            LatLngPoint(
                activeCourier?.currentLat ?: -23.5614,
                activeCourier?.currentLon ?: -46.6559,
                activeCourier?.name ?: "Base"
            )
        }

        val basePlan = RouteOptimizer.buildRoutePlan(
            origin = origin,
            orders = activeOrdersForCourier,
            objective = objective,
            vehicleType = activeCourier?.vehicleType ?: VehicleType.MOTO_EXPRESS,
            cachedRegionIds = cachedRegionIds,
            use2Opt = use2Opt
        )

        val planKey = buildPlanKey(
            courierId = activeCourier?.id ?: selectedCourierId,
            origin = origin,
            orders = activeOrdersForCourier,
            objective = objective,
            use2Opt = use2Opt,
            offlineMode = offlineMode,
            isOffRoute = rawTelemetry.isOffRoute
        )

        if (!offlineMode && activeOrdersForCourier.isNotEmpty() && planKey != lastOsrmKey) {
            lastOsrmKey = planKey
            requestOsrmEnrichment(
                planKey = planKey,
                origin = origin,
                basePlan = basePlan,
                vehicleType = activeCourier?.vehicleType ?: VehicleType.MOTO_EXPRESS
            )
        }

        val (finalPlan, isOnlineStreetApi) = if (!offlineMode && osrmCached != null && osrmCached.first == planKey) {
            osrmCached.second
        } else {
            basePlan to false
        }

        // Phase 2: Predictive corridor tile prefetching when route polyline stabilizes online
        val prefetchKey = "$planKey|${finalPlan.fullPolyline.size}|$darkTheme"
        if (!offlineMode && finalPlan.fullPolyline.size >= 2 && prefetchKey != lastPrefetchKey) {
            lastPrefetchKey = prefetchKey
            triggerCorridorPrefetch(finalPlan.fullPolyline)
        }

        val existingByCourier = orders
            .filter { it.assignedCourierId != null && it.status != OrderStatus.ENTREGUE }
            .groupBy { it.assignedCourierId!! }

        val pendingOrders = orders.filter {
            it.assignedCourierId == null && it.status == OrderStatus.AGUARDANDO_MATCH
        }

        val candidates = DispatchMatchingEngine.generateFleetMatches(
            pendingOrders = pendingOrders,
            couriers = couriers,
            existingOrdersByCourier = existingByCourier,
            cachedOfflineRegions = cachedRegionIds
        )

        val enrichedTelemetry = enrichTelemetryWithRoute(
            base = rawTelemetry.copy(isUsingOnlineStreetApi = isOnlineStreetApi),
            courierId = activeCourier?.id ?: selectedCourierId,
            activeOrders = activeOrdersForCourier,
            hasCompletedOrders = orders.any {
                it.assignedCourierId == (activeCourier?.id ?: selectedCourierId) &&
                    it.status == OrderStatus.ENTREGUE
            },
            origin = origin,
            routePlan = finalPlan,
            vehicleType = activeCourier?.vehicleType ?: VehicleType.MOTO_EXPRESS
        )

        LogisticsUiState(
            orders = orders,
            couriers = couriers,
            offlineRegions = regions,
            proofsOfDelivery = extra.proofs,
            opsMessages = extra.opsMessages,
            cloudDispatches = extra.cloudDispatches,
            cloudSyncError = extra.cloudError,
            isCloudSynced = currentUserId != null && extra.cloudError == null && (extra.cloudDispatches.isNotEmpty() || extra.opsMessages.isNotEmpty()),
            activeCourierId = activeCourier?.id ?: selectedCourierId,
            offlineModeEnabled = offlineMode,
            use2OptOptimization = use2Opt,
            routeObjective = objective,
            darkThemeEnabled = darkTheme,
            regionSettings = extra.regionSettings,
            corridorPrefetchedTilesCount = extra.corridorTiles,
            isPrefetchingCorridor = extra.isPrefetching,
            routePlan = finalPlan,
            dispatchCandidates = candidates,
            telemetry = enrichedTelemetry,
            incomingOffer = incomingOffer,
            hasLocationPermission = permGranted,
            centerCameraTrigger = centerTrigger,
            snackbarMessage = snack
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LogisticsUiState()
    )

    init {
        viewModelScope.launch {
            repository.ensureSeedData()
            val uid = currentUserId ?: return@launch
            val couriers = repository.couriers.first()
            val orders = repository.orders.first()
            couriers.forEach { cloudRepository.syncCourierUnit(uid, it) }
            orders.filter { it.status != OrderStatus.ENTREGUE }.take(4).forEach { order ->
                cloudRepository.syncOrderState(uid, order, order.payoutBrl * 0.72, false, null)
            }
        }
    }

    private fun triggerCorridorPrefetch(polyline: List<LatLngPoint>) {
        prefetchJob?.cancel()
        prefetchJob = viewModelScope.launch {
            corridorPrefetchState.value = corridorPrefetchState.value.first to true
            val cachedCount = runCatching { tileEngine.prefetchCorridorTiles(polyline, maxTiles = 90) }.getOrDefault(0)
            corridorPrefetchState.value = cachedCount to false
        }
    }

    private fun buildPlanKey(
        courierId: String,
        origin: LatLngPoint,
        orders: List<DeliveryOrder>,
        objective: RouteObjective,
        use2Opt: Boolean,
        offlineMode: Boolean,
        isOffRoute: Boolean
    ): String {
        val orderSig = orders.joinToString(",") { "${it.id}:${it.pickupCompleted}:${it.dropoffCompleted}" }
        val originSig = if (isOffRoute || telemetryState.value.isRealGps) {
            "%.3f,%.3f".format(java.util.Locale.US, origin.lat, origin.lon)
        } else {
            "nom"
        }
        return "$courierId|$originSig|$orderSig|${objective.name}|$use2Opt|$offlineMode|$isOffRoute"
    }

    private fun requestOsrmEnrichment(
        planKey: String,
        origin: LatLngPoint,
        basePlan: OptimizedRoutePlan,
        vehicleType: VehicleType
    ) {
        viewModelScope.launch {
            val enriched = RouteOptimizer.enrichWithStreetApi(
                origin = origin,
                basePlan = basePlan,
                vehicleType = vehicleType,
                forceOffline = false
            )
            if (lastOsrmKey == planKey) {
                osrmRouteOverlay.value = planKey to enriched
            }
        }
    }

    private fun enrichTelemetryWithRoute(
        base: LiveTelemetryState,
        courierId: String,
        activeOrders: List<DeliveryOrder>,
        hasCompletedOrders: Boolean,
        origin: LatLngPoint,
        routePlan: OptimizedRoutePlan,
        vehicleType: VehicleType
    ): LiveTelemetryState {
        val nextStop = routePlan.stops.firstOrNull()
        val distNextKm = if (nextStop != null) {
            GeoUtils.haversineKm(origin.lat, origin.lon, nextStop.lat, nextStop.lon) * 1.15
        } else 0.0

        val firstLegPreciseMin = if (nextStop != null) {
            (distNextKm / (36.0 * vehicleType.speedMultiplier)) * 60.0
        } else 0.0

        val etaNextMin = if (nextStop != null) {
            firstLegPreciseMin.roundToInt().coerceAtLeast(1)
        } else 0

        val subsequentLegsPreciseMin = routePlan.segments.drop(1).sumOf { it.durationMin.toDouble() }
        val totalRemainingPreciseMin = if (nextStop != null) firstLegPreciseMin + subsequentLegsPreciseMin else 0.0
        val totalRemainingEtaMin = if (nextStop != null) etaNextMin + routePlan.segments.drop(1).sumOf { it.durationMin } else 0

        val journeyKey = "$courierId|${activeOrders.map { it.id }.sorted().joinToString(",")}"
        val (initialEtaMin, etaJourneyProgress) = if (nextStop == null) {
            0 to if (hasCompletedOrders) 1f else 0f
        } else {
            val baselineMin = journeyBaselineEtaMap.getOrPut(journeyKey) {
                totalRemainingPreciseMin.coerceAtLeast(1.0)
            }
            val ratio = computeEtaProgressFraction(
                baselineEtaMin = baselineMin,
                remainingEtaMin = totalRemainingPreciseMin,
                hasActiveStops = true,
                hasCompletedOrders = hasCompletedOrders
            )
            baselineMin.roundToInt().coerceAtLeast(1) to ratio
        }

        val offRouteMeters = if (routePlan.fullPolyline.size >= 2 && (base.isRealGps || base.isOffRoute)) {
            GeoUtils.minDistanceToPolylineMeters(origin, routePlan.fullPolyline)
        } else 0.0

        return base.copy(
            lat = origin.lat,
            lon = origin.lon,
            distanceToNextStopKm = distNextKm,
            etaToNextStopMin = etaNextMin,
            totalRemainingEtaMin = totalRemainingEtaMin,
            initialJourneyEtaMin = initialEtaMin,
            journeyProgressByEta = etaJourneyProgress,
            isOffRoute = offRouteMeters > 180.0,
            distanceOffRouteMeters = offRouteMeters
        )
    }

    fun onLocationPermissionResult(granted: Boolean) {
        hasLocationPermission.value = granted
        if (granted) startRealGpsTracking()
        else snackbarMessage.value = "Permissão de GPS negada. Use a simulação em tempo real para testar."
    }

    fun startRealGpsTracking() {
        simJob?.cancel()
        gpsJob?.cancel()
        gpsJob = viewModelScope.launch {
            var prevAcceptedPoint: LatLngPoint? = null
            var prevAcceptedTimeMs: Long? = null
            telemetryState.update { it.copy(isRealGps = true, isSimulatingRoute = false) }
            locationTracker.observeLocationUpdates()
                .catch {
                    telemetryState.update { it.copy(isRealGps = false) }
                    snackbarMessage.value = "Sinal de GPS indisponível no momento."
                }
                .collect { loc ->
                    val nowMs = System.currentTimeMillis()
                    when (val outcome = LiveLocationTracker.evaluateGpsReading(
                        prevPoint = prevAcceptedPoint,
                        prevTimestampMs = prevAcceptedTimeMs,
                        lat = loc.latitude,
                        lon = loc.longitude,
                        reportedSpeedMs = loc.speed,
                        bearingDeg = loc.bearing,
                        accuracyMeters = loc.accuracy,
                        nowTimestampMs = nowMs
                    )) {
                        is LocationFilterOutcome.Accepted -> {
                            prevAcceptedPoint = outcome.point
                            prevAcceptedTimeMs = outcome.timestampMs
                            telemetryState.update {
                                it.copy(
                                    lat = outcome.point.lat,
                                    lon = outcome.point.lon,
                                    speedKmh = outcome.speedKmh,
                                    bearingDeg = outcome.bearingDeg,
                                    accuracyMeters = outcome.accuracyMeters,
                                    isRealGps = true,
                                    isSimulatingRoute = false,
                                    timestampMs = outcome.timestampMs
                                )
                            }
                            syncActiveCourierPositionToCloudIfDue(outcome.point, outcome.bearingDeg, outcome.speedKmh)
                        }
                        is LocationFilterOutcome.Rejected -> {
                            telemetryState.update {
                                it.copy(
                                    rejectedGpsJumpsCount = it.rejectedGpsJumpsCount + 1,
                                    lastRejectedJumpKmh = outcome.estimatedJumpKmh
                                )
                            }
                            if (outcome.estimatedJumpKmh > 0.0) {
                                snackbarMessage.value = outcome.reason
                            }
                        }
                    }
                }
        }
    }

    private fun syncActiveCourierPositionToCloudIfDue(
        point: LatLngPoint,
        bearingDeg: Double,
        speedKmh: Double
    ) {
        val uid = currentUserId ?: return
        val now = System.currentTimeMillis()
        if (now - lastCloudTelemetrySyncMs < 4000L) return
        lastCloudTelemetrySyncMs = now
        val courier = uiState.value.activeCourier ?: return
        viewModelScope.launch {
            cloudRepository.syncCourierUnit(
                uid,
                courier.copy(
                    currentLat = point.lat,
                    currentLon = point.lon,
                    headingDeg = bearingDeg,
                    speedKmh = speedKmh
                )
            )
        }
    }

    fun stopTracking() {
        gpsJob?.cancel()
        simJob?.cancel()
        simulatedFleetPositions.value = emptyMap()
        telemetryState.update {
            it.copy(isRealGps = false, isSimulatingRoute = false, speedKmh = 0.0)
        }
    }

    fun setSimulationSpeed(speed: SimulationSpeed) {
        telemetryState.update { it.copy(simulationSpeed = speed) }
    }

    fun toggleRouteSimulation() {
        if (telemetryState.value.isSimulatingRoute) {
            stopTracking()
            return
        }
        gpsJob?.cancel()
        simJob?.cancel()
        val initialPolyline = uiState.value.routePlan.fullPolyline
        if (initialPolyline.size < 2) {
            snackbarMessage.value = "Nenhuma rota ativa. Restaure o turno ou despache um pedido."
            return
        }
        simProgress = 0.0
        var tickCount = 0
        var lastStopCompletedAtTick = -10

        simJob = viewModelScope.launch {
            while (true) {
                val snapshot = uiState.value
                val activePolyline = snapshot.routePlan.fullPolyline
                if (activePolyline.size < 2) {
                    stopTracking()
                    break
                }

                val speedMode = telemetryState.value.simulationSpeed
                val (pt, bearing) = GeoUtils.interpolateAlongPolyline(activePolyline, simProgress)
                val simulatedKmh = 36.0 + (8.0 * sin(tickCount * 0.4))

                telemetryState.update {
                    it.copy(
                        lat = pt.lat,
                        lon = pt.lon,
                        speedKmh = simulatedKmh,
                        bearingDeg = bearing,
                        accuracyMeters = 3.5f,
                        isRealGps = false,
                        isSimulatingRoute = true,
                        isOffRoute = false,
                        progressPercent = (simProgress * 100.0).roundToInt(),
                        timestampMs = System.currentTimeMillis()
                    )
                }
                syncActiveCourierPositionToCloudIfDue(pt, bearing, simulatedKmh)

                val angle = tickCount * 0.14 * speedMode.stepMultiplier
                simulatedFleetPositions.value = buildMap {
                    snapshot.couriers.filter { it.id != snapshot.activeCourierId }.forEachIndexed { idx, courier ->
                        val phase = angle + idx * 1.9
                        val radius = 0.0065
                        put(
                            courier.id,
                            LatLngPoint(
                                courier.currentLat + radius * sin(phase),
                                courier.currentLon + radius * cos(phase)
                            )
                        )
                    }
                }

                val nextStop = snapshot.routePlan.stops.firstOrNull()
                if (telemetryState.value.autoCompleteInSim && nextStop != null && (tickCount - lastStopCompletedAtTick) > 6) {
                    val distMeters = GeoUtils.haversineKm(pt.lat, pt.lon, nextStop.lat, nextStop.lon) * 1000.0
                    if (distMeters < 140.0) {
                        lastStopCompletedAtTick = tickCount
                        val completed = completeStopInternal(
                            snapshot = snapshot,
                            stop = nextStop,
                            receiverName = "",
                            photoUri = null,
                            signatureStrokeCount = 0
                        )
                        if (completed) {
                            simProgress = 0.0
                            snackbarMessage.value = "Simulação: ${nextStop.stopType.displayName} ${nextStop.orderCode} concluída!"
                        }
                    }
                }

                delay(360L)
                tickCount++
                simProgress += 0.012 * speedMode.stepMultiplier
                if (simProgress > 1.0) simProgress = 0.0
            }
        }
    }

    fun triggerIncomingOfferSimulation() {
        offerTimerJob?.cancel()
        val offerOrder = DeliveryOrder(
            id = "ord_live_${System.currentTimeMillis()}",
            code = "99-${(100..999).random()}",
            clientName = "Farmácia 24h Jardins",
            pickupLabel = "Av. Brigadeiro Luís Antônio",
            dropoffLabel = "Moema / Av. Ibirapuera",
            pickupLat = -23.5698,
            pickupLon = -46.6472,
            dropoffLat = -23.6004,
            dropoffLon = -46.6626,
            weightKg = 2.5,
            urgency = OrderUrgency.CRITICO,
            regionId = "zona_sul",
            payoutBrl = 68.50
        )

        incomingOfferFlow.value = IncomingDispatchOffer(
            order = offerOrder,
            matchScore = 96,
            pickupEtaMin = 4,
            remainingSeconds = 15,
            totalSeconds = 15
        )

        offerTimerJob = viewModelScope.launch {
            for (sec in 14 downTo 0) {
                delay(1000L)
                val current = incomingOfferFlow.value ?: break
                if (sec == 0) {
                    incomingOfferFlow.value = null
                    snackbarMessage.value = "Oferta simulada expirou (sem resposta)."
                } else {
                    incomingOfferFlow.value = current.copy(remainingSeconds = sec)
                }
            }
        }
    }

    fun acceptIncomingOffer() {
        offerTimerJob?.cancel()
        val offer = incomingOfferFlow.value ?: return
        incomingOfferFlow.value = null
        viewModelScope.launch {
            val activeId = uiState.value.activeCourierId
            val assigned = offer.order.copy(
                assignedCourierId = activeId,
                status = OrderStatus.DESPACHADO
            )
            repository.upsertOrder(assigned)
            val uid = currentUserId
            if (uid != null) {
                cloudRepository.syncOrderState(uid, assigned, assigned.payoutBrl * 0.78, false, null)
                snackbarMessage.value = "Corrida ${assigned.code} aceita e sincronizada na nuvem!"
            } else {
                snackbarMessage.value = "Corrida ${assigned.code} aceita!"
            }
        }
    }

    fun dismissIncomingOffer() {
        offerTimerJob?.cancel()
        incomingOfferFlow.value = null
        snackbarMessage.value = "Oferta recusada. Algoritmo buscando próximo entregador."
    }

    fun simulateOffRouteDeviation() {
        simJob?.cancel()
        gpsJob?.cancel()
        val current = telemetryState.value
        telemetryState.update {
            it.copy(
                lat = current.lat + 0.0044,
                lon = current.lon + 0.0040,
                speedKmh = 38.0,
                isRealGps = false,
                isSimulatingRoute = false,
                isOffRoute = true,
                timestampMs = System.currentTimeMillis()
            )
        }
        centerCameraTrigger.value += 1
        snackbarMessage.value = "Desvio simulado! Toque em Recalcular para corrigir a rota."
    }

    fun recalculateRouteFromCurrentPosition() {
        val current = telemetryState.value
        lastOsrmKey = ""
        telemetryState.update {
            it.copy(isOffRoute = false, distanceOffRouteMeters = 0.0, timestampMs = System.currentTimeMillis())
        }
        centerCameraTrigger.value += 1
        val mode = if (uiState.value.offlineModeEnabled) "grafo A* offline" else "OSRM / A*"
        snackbarMessage.value = "Rota recalculada via $mode a partir de (${"%.4f".format(current.lat)}, ${"%.4f".format(current.lon)})."
    }

    fun centerCamera() {
        centerCameraTrigger.value += 1
    }

    fun toggleOfflineMode(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setOfflineMode(enabled)
            lastOsrmKey = ""
            snackbarMessage.value = if (enabled) {
                "Modo Offline: tiles locais e grafo A* 100% sem rede."
            } else {
                "Online: mapa ArcGIS/OSM, OSRM e nuvem ativos."
            }
        }
    }

    fun toggleDarkTheme(enabled: Boolean) {
        viewModelScope.launch { preferences.setDarkTheme(enabled) }
    }

    fun setRouteObjective(objective: RouteObjective) {
        viewModelScope.launch { preferences.setRouteObjective(objective) }
    }

    fun toggleUse2Opt(enabled: Boolean) {
        viewModelScope.launch { preferences.setUse2Opt(enabled) }
    }

    fun setDistanceUnit(unit: DistanceUnit) {
        viewModelScope.launch { preferences.setDistanceUnit(unit) }
    }

    fun setCurrency(currency: CurrencyOption) {
        viewModelScope.launch { preferences.setCurrency(currency) }
    }

    fun setTimeZoneId(timeZoneId: String) {
        viewModelScope.launch { preferences.setTimeZoneId(timeZoneId) }
    }

    fun setTariffMultiplier(multiplier: Double) {
        viewModelScope.launch { preferences.setTariffMultiplier(multiplier) }
    }

    fun selectCourier(courierId: String) {
        stopTracking()
        val courier = uiState.value.couriers.find { it.id == courierId }
        if (courier != null) {
            telemetryState.value = LiveTelemetryState(
                lat = courier.currentLat,
                lon = courier.currentLon,
                bearingDeg = courier.headingDeg,
                speedKmh = 0.0
            )
        }
        activeCourierId.value = courierId
        centerCameraTrigger.value += 1
    }

    fun assignOrderToCourier(order: DeliveryOrder, courierId: String) {
        viewModelScope.launch {
            val assignedNow = repository.assignOrderToCourier(order, courierId)
            if (!assignedNow) return@launch
            val assigned = order.copy(assignedCourierId = courierId, status = OrderStatus.DESPACHADO)
            currentUserId?.let { uid ->
                cloudRepository.syncOrderState(uid, assigned, order.payoutBrl * 0.78, false, null)
            }
            val courierName = uiState.value.couriers.find { it.id == courierId }?.name ?: courierId
            snackbarMessage.value = "Pedido ${order.code} intermediado para $courierName."
        }
    }

    fun runAutoDispatchAll() {
        viewModelScope.launch {
            val state = uiState.value
            val existingByCourier = state.orders
                .filter { it.assignedCourierId != null && it.status != OrderStatus.ENTREGUE }
                .groupBy { it.assignedCourierId!! }

            val plan = DispatchMatchingEngine.computeAutoDispatchPlan(
                pendingOrders = state.pendingOrders,
                couriers = state.couriers,
                existingOrdersByCourier = existingByCourier,
                cachedOfflineRegions = state.cachedRegionIds
            )
            if (plan.isEmpty()) {
                snackbarMessage.value = "Nenhum pedido pendente para auto-despacho."
                return@launch
            }
            for ((_, match) in plan) {
                repository.assignOrderToCourier(match.order, match.courier.id)
                currentUserId?.let { uid ->
                    cloudRepository.syncOrderState(
                        uid,
                        match.order.copy(assignedCourierId = match.courier.id, status = OrderStatus.DESPACHADO),
                        match.order.payoutBrl * 0.78,
                        false,
                        null
                    )
                }
            }
            snackbarMessage.value = if (currentUserId != null) {
                "${plan.size} pedidos despachados e sincronizados."
            } else {
                "${plan.size} pedidos despachados."
            }
        }
    }

    fun createCustomOrder(
        clientName: String,
        pickupNodeId: String,
        dropoffNodeId: String,
        weightKg: Double,
        urgency: OrderUrgency
    ) {
        viewModelScope.launch {
            val pickup = OfflineRoadRouter.nodes.find { it.id == pickupNodeId } ?: OfflineRoadRouter.nodes.first()
            val dropoff = OfflineRoadRouter.nodes.find { it.id == dropoffNodeId } ?: OfflineRoadRouter.nodes.last()
            val distKm = GeoUtils.haversineKm(pickup.lat, pickup.lon, dropoff.lat, dropoff.lon)
            val sanitizedName = sanitizeClientName(clientName)
            val safeWeightKg = sanitizeWeightKg(weightKg)
            val payout = (18.0 + distKm * 4.2 * urgency.weightMultiplier).coerceAtLeast(22.0)
            val newOrder = DeliveryOrder(
                id = "ord_${System.currentTimeMillis()}",
                code = "MK-${(1000..9999).random()}",
                clientName = sanitizedName,
                pickupLabel = pickup.name,
                dropoffLabel = dropoff.name,
                pickupLat = pickup.lat,
                pickupLon = pickup.lon,
                dropoffLat = dropoff.lat,
                dropoffLon = dropoff.lon,
                weightKg = safeWeightKg,
                urgency = urgency,
                regionId = dropoff.regionId,
                payoutBrl = payout
            )
            repository.upsertOrder(newOrder)
            currentUserId?.let { uid ->
                cloudRepository.syncOrderState(uid, newOrder, payout * 0.75, false, null)
            }
            snackbarMessage.value = "Pedido ${newOrder.code} adicionado à fila."
        }
    }

    fun insertUrgentOrderMidRoute() {
        viewModelScope.launch {
            val courier = uiState.value.activeCourier ?: return@launch
            val urgentOrder = DeliveryOrder(
                id = "ord_urg_${System.currentTimeMillis()}",
                code = "EX-${(500..999).random()}",
                clientName = "Cirúrgico Urgente SLA",
                pickupLabel = "Itaim Bibi / JK",
                dropoffLabel = "Paraíso / 23 de Maio",
                pickupLat = -23.5865,
                pickupLon = -46.6788,
                dropoffLat = -23.5754,
                dropoffLon = -46.6409,
                weightKg = 1.8,
                urgency = OrderUrgency.CRITICO,
                regionId = "centro_paulista",
                payoutBrl = 74.00,
                assignedCourierId = courier.id,
                status = OrderStatus.DESPACHADO
            )
            repository.upsertOrder(urgentOrder)
            currentUserId?.let { uid ->
                cloudRepository.syncOrderState(uid, urgentOrder, 56.0, false, null)
            }
            snackbarMessage.value = "Pedido crítico ${urgentOrder.code} inserido na rota!"
        }
    }

    fun completeNextStopWithPod(
        receiverName: String = "",
        photoUri: String? = null,
        signatureStrokeCount: Int = 0
    ) {
        viewModelScope.launch {
            val snapshot = uiState.value
            val nextStop = snapshot.routePlan.stops.firstOrNull() ?: return@launch
            val cleanReceiver = sanitizeClientName(receiverName.ifBlank { nextStop.clientName })
            val hasPod = !photoUri.isNullOrBlank() || signatureStrokeCount > 0 || receiverName.isNotBlank()

            val completed = completeStopInternal(
                snapshot = snapshot,
                stop = nextStop,
                receiverName = receiverName,
                photoUri = photoUri,
                signatureStrokeCount = signatureStrokeCount
            )
            if (!completed) return@launch

            telemetryState.update {
                it.copy(lat = nextStop.lat, lon = nextStop.lon, timestampMs = System.currentTimeMillis())
            }
            simProgress = 0.0
            snackbarMessage.value = if (hasPod) {
                "${nextStop.stopType.displayName} ${nextStop.orderCode} confirmada (${cleanReceiver})!"
            } else {
                "${nextStop.stopType.displayName} ${nextStop.orderCode} confirmada!"
            }
        }
    }

    private suspend fun completeStopInternal(
        snapshot: LogisticsUiState,
        stop: RouteStop,
        receiverName: String,
        photoUri: String?,
        signatureStrokeCount: Int
    ): Boolean {
        val order = snapshot.orders.find { it.id == stop.orderId } ?: return false
        val cleanReceiver = sanitizeClientName(receiverName.ifBlank { stop.clientName })
        val hasPod = !photoUri.isNullOrBlank() || signatureStrokeCount > 0 || receiverName.isNotBlank()
        val nowMs = System.currentTimeMillis()

        val segment = snapshot.routePlan.segments.getOrNull(stop.sequenceIndex - 1)
            ?: snapshot.routePlan.segments.firstOrNull()
        val legDistKm = (segment?.distanceKm ?: stop.distanceFromPrevKm).coerceAtLeast(0.5)
        val totalOrderDistKm = if (stop.stopType == StopType.ENTREGA) {
            maxOf(order.routeDistanceKm + legDistKm, legDistKm)
        } else {
            legDistKm
        }
        val summary = buildString {
            if (order.routeSummary.isNotBlank() && stop.stopType == StopType.ENTREGA) {
                append(order.routeSummary)
                if (!segment?.roadSummary.isNullOrBlank()) {
                    append(" → ")
                    append(segment.roadSummary)
                }
            } else {
                append(
                    segment?.roadSummary?.takeIf { it.isNotBlank() }
                        ?: "${order.pickupLabel.substringBefore(" /")} → ${order.dropoffLabel.substringBefore(" /")}"
                )
            }
        }.take(96)
        val vehicle = snapshot.activeCourier?.vehicleType ?: VehicleType.MOTO_EXPRESS
        val legDurationMin = (segment?.durationMin ?: ((legDistKm / (34.0 * vehicle.speedMultiplier)) * 60.0).roundToInt())
            .coerceAtLeast(3)
        val totalOrderDurationMin = if (stop.stopType == StopType.ENTREGA) {
            (order.deliveryDurationMin + legDurationMin).coerceAtLeast(legDurationMin)
        } else {
            legDurationMin
        }
        val computedCost = RouteOptimizer.estimateDeliveryCostBrl(totalOrderDistKm, vehicle)
            .coerceAtLeast(order.payoutBrl.takeIf { it > 0.0 } ?: 0.0)

        val updatedOrder = repository.markStopCompleted(
            order = order,
            stopType = stop.stopType,
            routeSummary = summary,
            routeDistanceKm = totalOrderDistKm,
            finalCostBrl = computedCost,
            deliveryDurationMin = totalOrderDurationMin,
            completedAtMs = nowMs
        ) ?: return false

        if (hasPod) {
            repository.saveProofOfDelivery(
                ProofOfDeliveryRecord(
                    id = "${order.id}_${stop.stopType.name}_$nowMs",
                    orderId = order.id,
                    orderCode = order.code,
                    stopType = stop.stopType,
                    receiverName = cleanReceiver,
                    photoUri = photoUri,
                    signatureStrokeCount = signatureStrokeCount.coerceAtLeast(0),
                    timestampMs = nowMs
                )
            )
        }

        currentUserId?.let { uid ->
            cloudRepository.syncOrderState(
                userId = uid,
                order = updatedOrder,
                estimatedCostBrl = if (stop.stopType == StopType.ENTREGA) computedCost else snapshot.routePlan.estimatedDeliveryCostBrl,
                podRecorded = hasPod,
                podReceiverName = if (hasPod) cleanReceiver else null
            )
        }
        return true
    }

    fun cancelActiveDelivery(orderId: String) {
        viewModelScope.launch {
            val order = uiState.value.orders.find { it.id == orderId } ?: return@launch
            val cancelled = order.copy(
                assignedCourierId = null,
                status = OrderStatus.AGUARDANDO_MATCH,
                pickupCompleted = false,
                dropoffCompleted = false
            )
            lastOsrmKey = ""
            simProgress = 0.0
            repository.upsertOrder(cancelled)
            currentUserId?.let { uid ->
                cloudRepository.syncOrderState(uid, cancelled, 0.0, false, null)
            }
            snackbarMessage.value = "Entrega ${order.code} cancelada e devolvida à fila."
        }
    }

    fun sendOperationalChatMessage(senderRole: String, body: String) {
        viewModelScope.launch {
            val courier = uiState.value.activeCourier
            val senderName = if (senderRole == "CENTRAL") "Central RotaGrid" else (courier?.name ?: "Motorista")
            val uid = currentUserId
            if (uid == null) {
                val cleanBody = body.trim().take(280)
                if (cleanBody.isNotEmpty()) {
                    localOpsMessagesFlow.update { current ->
                        current + OperationalChatMessage(
                            id = "local_${System.currentTimeMillis()}",
                            senderRole = senderRole,
                            senderName = senderName,
                            courierId = courier?.id ?: "c1",
                            body = cleanBody,
                            createdAt = com.google.firebase.Timestamp.now()
                        )
                    }
                }
                return@launch
            }
            val res = cloudRepository.sendOpsMessage(
                userId = uid,
                senderRole = senderRole,
                senderName = senderName,
                courierId = courier?.id ?: "c1",
                body = body
            )
            if (res.isFailure) {
                snackbarMessage.value = "Não foi possível enviar mensagem agora."
            }
        }
    }

    fun downloadOfflineRegion(region: OfflineMapRegion) {
        viewModelScope.launch {
            repository.downloadOfflineRegion(region)
            snackbarMessage.value = "Mapa offline '${region.name}' salvo (${region.estimatedTiles} tiles)."
        }
    }

    fun deleteOfflineRegion(region: OfflineMapRegion) {
        viewModelScope.launch {
            repository.removeOfflineRegion(region)
            snackbarMessage.value = "Cache de '${region.name}' removido."
        }
    }

    fun resetDemoScenario() {
        viewModelScope.launch {
            stopTracking()
            lastOsrmKey = ""
            lastPrefetchKey = ""
            journeyBaselineEtaMap.clear()
            repository.resetDemoScenario()
            centerCameraTrigger.value += 1
            snackbarMessage.value = "Turno de entregas restaurado."
        }
    }

    fun clearSnackbar() {
        snackbarMessage.value = null
    }

    companion object {
        fun sanitizeClientName(raw: String): String =
            raw.filter { !it.isISOControl() }
                .trim()
                .take(60)
                .ifBlank { "Cliente Express" }

        fun sanitizeWeightKg(raw: Double): Double =
            if (raw.isFinite()) raw.coerceIn(0.5, 1200.0) else 5.0

        fun computeEtaProgressFraction(
            baselineEtaMin: Double,
            remainingEtaMin: Double,
            hasActiveStops: Boolean,
            hasCompletedOrders: Boolean
        ): Float {
            if (!hasActiveStops) return if (hasCompletedOrders) 1f else 0f
            if (!baselineEtaMin.isFinite() || baselineEtaMin <= 0.0 || !remainingEtaMin.isFinite()) return 0f
            return ((baselineEtaMin - remainingEtaMin) / baselineEtaMin).toFloat().coerceIn(0f, 0.99f)
        }

        fun isPlausibleGpsJump(
            prev: LatLngPoint,
            next: LatLngPoint,
            elapsedSeconds: Double,
            maxSpeedKmh: Double = 180.0
        ): Boolean {
            if (!GeoUtils.isValidCoordinate(prev.lat, prev.lon) || !GeoUtils.isValidCoordinate(next.lat, next.lon)) return false
            if (!elapsedSeconds.isFinite() || elapsedSeconds <= 0.0) return false
            val distKm = GeoUtils.haversineKm(prev, next)
            val speedKmh = distKm / (elapsedSeconds / 3600.0)
            return speedKmh <= maxSpeedKmh
        }
    }
}
