package com.example.domain.model

data class LatLngPoint(
    val lat: Double,
    val lon: Double,
    val label: String = ""
)

enum class VehicleType(
    val displayName: String,
    val speedMultiplier: Double,
    val maxWeightKg: Double,
    val fuelLitersPerKm: Double,
    val co2GramsPerKm: Double
) {
    MOTO_EXPRESS("Moto Express", 1.25, 30.0, 0.032, 72.0),
    CARGO_BIKE("Bike Cargo", 0.78, 45.0, 0.0, 0.0),
    FIORINO_VAN("Fiorino Utilitário", 0.96, 650.0, 0.095, 215.0),
    VAN_REFRIGERADA("Van Refrigerada", 0.88, 1200.0, 0.128, 290.0)
}

enum class OrderUrgency(
    val displayName: String,
    val slaMinutes: Int,
    val weightMultiplier: Double
) {
    NORMAL("Padrão", 90, 1.0),
    EXPRESSO("Expresso", 45, 1.45),
    CRITICO("Crítico SLA", 25, 2.0)
}

enum class StopType(val displayName: String) {
    COLETA("Coleta"),
    ENTREGA("Entrega")
}

enum class StopStatus(val displayName: String) {
    PENDENTE("Pendente"),
    EM_ROTA("Em Rota"),
    CONCLUIDA("Concluída")
}

enum class OrderStatus(val displayName: String) {
    AGUARDANDO_MATCH("Aguardando"),
    DESPACHADO("Despachado"),
    EM_TRANSITO("Em Trânsito"),
    ENTREGUE("Entregue")
}

enum class RouteObjective(val displayName: String, val subtitle: String) {
    MAIS_RAPIDA("Mais Rápida", "Menor tempo com peso de vias arteriais"),
    MAIS_CURTA("Mais Curta", "Menor quilometragem total"),
    ECONOMICA("Econômica", "Menor consumo e menor emissão CO₂")
}

data class DeliveryOrder(
    val id: String,
    val code: String,
    val clientName: String,
    val pickupLabel: String,
    val dropoffLabel: String,
    val pickupLat: Double,
    val pickupLon: Double,
    val dropoffLat: Double,
    val dropoffLon: Double,
    val weightKg: Double,
    val urgency: OrderUrgency,
    val regionId: String,
    val payoutBrl: Double,
    val assignedCourierId: String? = null,
    val status: OrderStatus = OrderStatus.AGUARDANDO_MATCH,
    val pickupCompleted: Boolean = false,
    val dropoffCompleted: Boolean = false,
    val completedAtMs: Long? = null,
    val routeSummary: String = "",
    val routeDistanceKm: Double = 0.0,
    val finalCostBrl: Double = 0.0,
    val deliveryDurationMin: Int = 0
)

enum class HistoryPeriodFilter(val label: String, val days: Int?) {
    ALL("Tudo", null),
    TODAY("Hoje", 1),
    WEEK("7 dias", 7),
    MONTH("30 dias", 30)
}

data class Courier(
    val id: String,
    val name: String,
    val vehicleType: VehicleType,
    val plateOrCode: String,
    val currentLat: Double,
    val currentLon: Double,
    val headingDeg: Double,
    val speedKmh: Double,
    val currentLoadKg: Double,
    val rating: Double,
    val offlineRegionsReady: Set<String>,
    val activeStopsCount: Int = 0,
    val isAvailable: Boolean = true
)

data class RouteStop(
    val id: String,
    val sequenceIndex: Int,
    val orderId: String,
    val orderCode: String,
    val clientName: String,
    val stopType: StopType,
    val addressLabel: String,
    val lat: Double,
    val lon: Double,
    val etaMinutes: Int,
    val distanceFromPrevKm: Double,
    val regionId: String,
    val isOfflineCovered: Boolean,
    val urgency: OrderUrgency,
    val status: StopStatus
)

data class RouteSegment(
    val fromLabel: String,
    val toLabel: String,
    val roadSummary: String,
    val distanceKm: Double,
    val durationMin: Int,
    val polyline: List<LatLngPoint>,
    val isOfflineVerified: Boolean
)

data class OptimizedRoutePlan(
    val objective: RouteObjective,
    val used2Opt: Boolean,
    val stops: List<RouteStop>,
    val segments: List<RouteSegment>,
    val fullPolyline: List<LatLngPoint>,
    val totalDistanceKm: Double,
    val totalDurationMin: Int,
    val baselineDistanceKm: Double,
    val baselineDurationMin: Int,
    val distanceSavedKm: Double,
    val efficiencyGainPercent: Int,
    val fuelSavedLiters: Double,
    val co2SavedKg: Double,
    val estimatedDeliveryCostBrl: Double = 0.0
)

data class DispatchScoreBreakdown(
    val proximityScore: Int,       // 0..35
    val poolingSynergyScore: Int,  // 0..25
    val capacityFitScore: Int,     // 0..15
    val urgencySlaScore: Int,      // 0..15
    val offlineReadinessScore: Int,// 0..10
    val totalScore: Int,           // 0..100
    val deadheadKm: Double,
    val estimatedPickupEtaMin: Int,
    val rationale: String
)

data class DispatchMatchCandidate(
    val order: DeliveryOrder,
    val courier: Courier,
    val breakdown: DispatchScoreBreakdown,
    val isRecommended: Boolean
)

enum class SimulationSpeed(val label: String, val stepMultiplier: Double) {
    X1("1x", 1.0),
    X2("2x", 2.2),
    X5("5x", 5.0)
}

data class IncomingDispatchOffer(
    val order: DeliveryOrder,
    val matchScore: Int,
    val pickupEtaMin: Int,
    val remainingSeconds: Int,
    val totalSeconds: Int = 15
)

data class LiveTelemetryState(
    val lat: Double = -23.5614,
    val lon: Double = -46.6559,
    val speedKmh: Double = 0.0,
    val bearingDeg: Double = 0.0,
    val accuracyMeters: Float = 8.0f,
    val isRealGps: Boolean = false,
    val isSimulatingRoute: Boolean = false,
    val simulationSpeed: SimulationSpeed = SimulationSpeed.X2,
    val autoCompleteInSim: Boolean = true,
    val isOffRoute: Boolean = false,
    val distanceOffRouteMeters: Double = 0.0,
    val activeStopIndex: Int = 0,
    val distanceToNextStopKm: Double = 0.0,
    val etaToNextStopMin: Int = 0,
    val totalRemainingEtaMin: Int = 0,
    val initialJourneyEtaMin: Int = 0,
    val journeyProgressByEta: Float = 0f,
    val progressPercent: Int = 0,
    val isUsingOnlineStreetApi: Boolean = false,
    val rejectedGpsJumpsCount: Int = 0,
    val lastRejectedJumpKmh: Double = 0.0,
    val timestampMs: Long = System.currentTimeMillis()
)

data class OfflineMapRegion(
    val id: String,
    val name: String,
    val description: String,
    val minLat: Double,
    val maxLat: Double,
    val minLon: Double,
    val maxLon: Double,
    val zoomMin: Int,
    val zoomMax: Int,
    val estimatedTiles: Int,
    val estimatedSizeMb: Double,
    val cachedTiles: Int,
    val cachedSizeMb: Double,
    val graphNodesCount: Int,
    val isDownloaded: Boolean,
    val isDownloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val lastUpdatedMs: Long = 0L
)

enum class DistanceUnit(
    val label: String,
    val speedLabel: String,
    val factorFromKm: Double
) {
    KM("km", "km/h", 1.0),
    MI("mi", "mph", 0.621371)
}

enum class CurrencyOption(
    val code: String,
    val symbol: String,
    val rateFromBrl: Double
) {
    BRL("BRL", "R$", 1.0),
    USD("USD", "$", 0.19),
    EUR("EUR", "€", 0.17)
}

data class RegionSettings(
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
    val currency: CurrencyOption = CurrencyOption.BRL,
    val timeZoneId: String = "America/Sao_Paulo",
    val tariffMultiplier: Double = 1.0
)

data class ProofOfDeliveryRecord(
    val id: String,
    val orderId: String,
    val orderCode: String,
    val stopType: StopType,
    val receiverName: String,
    val photoUri: String? = null,
    val signatureStrokeCount: Int = 0,
    val timestampMs: Long = System.currentTimeMillis()
) {
    val hasSignature: Boolean get() = signatureStrokeCount > 0
}

