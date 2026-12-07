package com.example.ui

import com.example.data.remote.DispatchOrderSync
import com.example.data.remote.OperationalChatMessage
import com.example.domain.model.*

data class LogisticsUiState(
    val orders: List<DeliveryOrder> = emptyList(),
    val couriers: List<Courier> = emptyList(),
    val offlineRegions: List<OfflineMapRegion> = emptyList(),
    val proofsOfDelivery: List<ProofOfDeliveryRecord> = emptyList(),
    val opsMessages: List<OperationalChatMessage> = emptyList(),
    val cloudDispatches: List<DispatchOrderSync> = emptyList(),
    val cloudSyncError: String? = null,
    val isCloudSynced: Boolean = false,
    val activeCourierId: String = "c1",
    val offlineModeEnabled: Boolean = false,
    val use2OptOptimization: Boolean = true,
    val routeObjective: RouteObjective = RouteObjective.MAIS_RAPIDA,
    val darkThemeEnabled: Boolean = false,
    val regionSettings: RegionSettings = RegionSettings(),
    val corridorPrefetchedTilesCount: Int = 0,
    val isPrefetchingCorridor: Boolean = false,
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

    val completedTrips: List<DeliveryOrder>
        get() = orders
            .filter { it.status == OrderStatus.ENTREGUE && it.dropoffCompleted }
            .sortedByDescending { it.completedAtMs ?: 0L }

    val cachedRegionIds: Set<String>
        get() = offlineRegions.filter { it.isDownloaded }.map { it.id }.toSet()
}
