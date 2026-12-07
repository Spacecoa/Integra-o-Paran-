package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.example.data.local.LogisticsDatabase
import com.example.data.location.LiveLocationTracker
import com.example.data.offline.OfflineMapTileEngine
import com.example.data.preferences.AppPreferences
import com.example.data.repository.LogisticsRepository
import com.example.domain.algorithms.DispatchMatchingEngine
import com.example.domain.algorithms.GeoUtils
import com.example.domain.algorithms.OfflineRoadRouter
import com.example.domain.algorithms.RouteOptimizer
import com.example.domain.model.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class LogisticsUiState(
    val orders: List<DeliveryOrder> = emptyList(),
    val couriers: List<Courier> = emptyList(),
    val offlineRegions: List<OfflineMapRegion> = emptyList(),
    val activeCourierId: String = "c1",
    val offlineModeEnabled: Boolean = false,
    val use2OptOptimization: Boolean = true,
    val routeObjective: RouteObjective = RouteObjective.MAIS_RAPIDA,
    val darkThemeEnabled: Boolean = false,
    val routePlan: OptimizedRoutePlan = OptimizedRoutePlan(
        objective = RouteObjective.MAIS_RAPIDA,
        used2Opt = true,
        stops = emptyList(),
        segments = emptyList(),
        fullPolyline = emptyList(),
        totalDistanceKm = 0.0,
        totalDurationMin = 0,
        baselineDistanceKm = 0.0,
        baselineDurationMin = 0,
        distanceSavedKm = 0.0,
        efficiencyGainPercent = 0,
        fuelSavedLiters = 0.0,
        co2SavedKg = 0.0
    ),
    val dispatchCandidates: List<DispatchMatchCandidate> = emptyList(),
    val telemetry: LiveTelemetryState = LiveTelemetryState(),
    val incomingOffer: IncomingDispatchOffer? = null,
    val hasLocationPermission: Boolean = false,
    val centerCameraTrigger: Int = 0,
    val snackbarMessage: String? = null
) {
    val activeCourier: Courier?
        get() = couriers.find { it.id == activeCourierId } ?: couriers.firstOrNull()

    val pendingOrders: List<DeliveryOrder>
        get() = orders.filter { it.assignedCourierId == null && it.status == OrderStatus.AGUARDANDO_MATCH }

    val activeCourierOrders: List<DeliveryOrder>
        get() = orders.filter { it.assignedCourierId == activeCourierId && it.status != OrderStatus.ENTREGUE }

    val completedOrdersCount: Int
        get() = orders.count { it.status == OrderStatus.ENTREGUE }

    val cachedRegionIds: Set<String>
        get() = offlineRegions.filter { it.isDownloaded }.map { it.id }.toSet()
}

class LogisticsViewModel(application: Application) : AndroidViewModel(application) {

    private val database: LogisticsDatabase = Room.databaseBuilder(
        application,
        LogisticsDatabase::class.java,
        "rotagrid_logistics.db"
    ).build()

    val tileEngine = OfflineMapTileEngine(application)
    private val preferences = AppPreferences(application)
    private val repository = LogisticsRepository(database.logisticsDao(), tileEngine)
    private val locationTracker = LiveLocationTracker(application)

    private val activeCourierId = MutableStateFlow("c1")
    private val telemetryState = MutableStateFlow(LiveTelemetryState())
    private val simulatedFleetPositions = MutableStateFlow<Map<String, LatLngPoint>>(emptyMap())
    private val osrmRouteOverlay = MutableStateFlow<Pair<String, Pair<OptimizedRoutePlan, Boolean>>?>(null)
    private val incomingOfferFlow = MutableStateFlow<IncomingDispatchOffer?>(null)
    private val hasLocationPermission = MutableStateFlow(false)
    private val centerCameraTrigger = MutableStateFlow(0)
    private val snackbarMessage = MutableStateFlow<String?>(null)

    private var gpsJob: Job? = null
    private var simJob: Job? = null
    private var offerTimerJob: Job? = null
    private var simProgress: Double = 0.0
    private var lastOsrmKey: String = ""
    private val journeyBaselineEtaMap = mutableMapOf<String, Double>()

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
        snackbarMessage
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

        tileEngine.forceOfflineMode = offlineMode
        tileEngine.useDarkCartography = darkTheme

        // Overlay simulated fleet positions on secondary couriers when simulation is active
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
            orders = activeOrdersForCourier,
            objective = objective,
            use2Opt = use2Opt,
            offlineMode = offlineMode,
            isOffRoute = rawTelemetry.isOffRoute
        )

        // Trigger async OSRM real-street enrichment whenever stop sequence / mode changes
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
            activeCourierId = activeCourier?.id ?: selectedCourierId,
            offlineModeEnabled = offlineMode,
            use2OptOptimization = use2Opt,
            routeObjective = objective,
            darkThemeEnabled = darkTheme,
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
        }
    }

    private fun buildPlanKey(
        courierId: String,
        orders: List<DeliveryOrder>,
        objective: RouteObjective,
        use2Opt: Boolean,
        offlineMode: Boolean,
        isOffRoute: Boolean
    ): String {
        val orderSig = orders.joinToString(",") { "${it.id}:${it.pickupCompleted}:${it.dropoffCompleted}" }
        return "$courierId|$orderSig|${objective.name}|$use2Opt|$offlineMode|$isOffRoute"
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
        val totalRemainingPreciseMin = if (nextStop != null) {
            firstLegPreciseMin + subsequentLegsPreciseMin
        } else 0.0
        val totalRemainingEtaMin = if (nextStop != null) {
            etaNextMin + routePlan.segments.drop(1).sumOf { it.durationMin }
        } else 0

        val journeyKey = "$courierId|${activeOrders.map { it.id }.sorted().joinToString(",")}"
        val (initialEtaMin, etaJourneyProgress) = if (nextStop == null) {
            val doneProgress = if (hasCompletedOrders) 1f else 0f
            0 to doneProgress
        } else {
            val storedBaseline = journeyBaselineEtaMap[journeyKey]
            val baselineMin = if (storedBaseline == null) {
                val seeded = totalRemainingPreciseMin.coerceAtLeast(1.0)
                journeyBaselineEtaMap[journeyKey] = seeded
                seeded
            } else {
                storedBaseline
            }
            val ratio = ((baselineMin - totalRemainingPreciseMin) / baselineMin)
                .toFloat()
                .coerceIn(0f, 0.99f)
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
        if (granted) {
            startRealGpsTracking()
        } else {
            snackbarMessage.value = "Permissão de GPS negada. Use a simulação em tempo real para testar."
        }
    }

    fun startRealGpsTracking() {
        simJob?.cancel()
        gpsJob?.cancel()
        gpsJob = viewModelScope.launch {
            telemetryState.update { it.copy(isRealGps = true, isSimulatingRoute = false) }
            locationTracker.observeLocationUpdates()
                .catch {
                    telemetryState.update { it.copy(isRealGps = false) }
                    snackbarMessage.value = "Sinal de GPS indisponível no momento."
                }
                .collect { loc ->
                    telemetryState.update {
                        it.copy(
                            lat = loc.latitude,
                            lon = loc.longitude,
                            speedKmh = (loc.speed * 3.6).toDouble().coerceAtLeast(0.0),
                            bearingDeg = loc.bearing.toDouble(),
                            accuracyMeters = loc.accuracy,
                            isRealGps = true,
                            isSimulatingRoute = false,
                            timestampMs = System.currentTimeMillis()
                        )
                    }
                }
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

    fun toggleAutoCompleteInSim(enabled: Boolean) {
        telemetryState.update { it.copy(autoCompleteInSim = enabled) }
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

                // Animate secondary fleet couriers along realistic metropolitan patrol orbits
                val angle = tickCount * 0.14 * speedMode.stepMultiplier
                val fleetMap = buildMap {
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
                simulatedFleetPositions.value = fleetMap

                // Check automatic arrival at next stop during simulation
                val nextStop = snapshot.routePlan.stops.firstOrNull()
                if (telemetryState.value.autoCompleteInSim && nextStop != null && (tickCount - lastStopCompletedAtTick) > 6) {
                    val distMeters = GeoUtils.haversineKm(pt.lat, pt.lon, nextStop.lat, nextStop.lon) * 1000.0
                    if (distMeters < 140.0) {
                        lastStopCompletedAtTick = tickCount
                        val order = snapshot.orders.find { it.id == nextStop.orderId }
                        if (order != null) {
                            repository.markStopCompleted(order, nextStop.stopType)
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
            payoutBrl = 68.50,
            assignedCourierId = null,
            status = OrderStatus.AGUARDANDO_MATCH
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
            snackbarMessage.value = "Corrida ${assigned.code} aceita e inserida na rota!"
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
            it.copy(
                isOffRoute = false,
                distanceOffRouteMeters = 0.0,
                timestampMs = System.currentTimeMillis()
            )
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
                "Online: mapa ArcGIS/OSM e rotas OSRM ativos."
            }
        }
    }

    fun toggleDarkTheme(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setDarkTheme(enabled)
        }
    }

    fun setRouteObjective(objective: RouteObjective) {
        viewModelScope.launch {
            preferences.setRouteObjective(objective)
        }
    }

    fun toggleUse2Opt(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setUse2Opt(enabled)
        }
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
            repository.assignOrderToCourier(order, courierId)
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
            }
            snackbarMessage.value = "${plan.size} pedidos despachados pelo algoritmo."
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
            val payout = (18.0 + distKm * 4.2 * urgency.weightMultiplier).coerceAtLeast(22.0)
            val newOrder = DeliveryOrder(
                id = "ord_${System.currentTimeMillis()}",
                code = "MK-${(1000..9999).random()}",
                clientName = clientName.ifBlank { "Cliente Express" },
                pickupLabel = pickup.name,
                dropoffLabel = dropoff.name,
                pickupLat = pickup.lat,
                pickupLon = pickup.lon,
                dropoffLat = dropoff.lat,
                dropoffLon = dropoff.lon,
                weightKg = weightKg,
                urgency = urgency,
                regionId = dropoff.regionId,
                payoutBrl = payout,
                assignedCourierId = null,
                status = OrderStatus.AGUARDANDO_MATCH
            )
            repository.upsertOrder(newOrder)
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
            snackbarMessage.value = "Pedido crítico ${urgentOrder.code} inserido na rota!"
        }
    }

    fun completeNextStop() {
        viewModelScope.launch {
            val nextStop = uiState.value.routePlan.stops.firstOrNull() ?: return@launch
            val order = uiState.value.orders.find { it.id == nextStop.orderId } ?: return@launch
            repository.markStopCompleted(order, nextStop.stopType)
            telemetryState.update {
                it.copy(
                    lat = nextStop.lat,
                    lon = nextStop.lon,
                    timestampMs = System.currentTimeMillis()
                )
            }
            simProgress = 0.0
            snackbarMessage.value = "${nextStop.stopType.displayName} ${nextStop.orderCode} confirmada!"
        }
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
            snackbarMessage.value = "Entrega ${order.code} cancelada e devolvida à fila."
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
            journeyBaselineEtaMap.clear()
            repository.resetDemoScenario()
            centerCameraTrigger.value += 1
            snackbarMessage.value = "Turno de entregas restaurado."
        }
    }

    fun clearSnackbar() {
        snackbarMessage.value = null
    }
}
