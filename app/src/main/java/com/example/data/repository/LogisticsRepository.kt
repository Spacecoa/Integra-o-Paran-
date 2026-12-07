package com.example.data.repository

import com.example.data.local.*
import com.example.data.offline.OfflineMapTileEngine
import com.example.domain.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class LogisticsRepository(
    private val dao: LogisticsDao,
    private val tileEngine: OfflineMapTileEngine
) {
    private val activeDownloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())

    val orders: Flow<List<DeliveryOrder>> = dao.observeOrders().map { list ->
        list.map { it.toDomain() }
    }

    val couriers: Flow<List<Courier>> = dao.observeCouriers().map { list ->
        list.map { it.toDomain() }
    }

    val proofsOfDelivery: Flow<List<ProofOfDeliveryRecord>> = dao.observeProofsOfDelivery().map { list ->
        list.map { it.toDomain() }
    }

    val offlineRegions: Flow<List<OfflineMapRegion>> = combine(
        dao.observeOfflineRegions(),
        activeDownloadProgress
    ) { entities, progressMap ->
        entities.map { entity ->
            val progress = progressMap[entity.id]
            entity.toDomain(
                isDownloading = progress != null,
                progress = progress ?: if (entity.isDownloaded) 1f else 0f
            )
        }
    }

    suspend fun ensureSeedData() {
        if (dao.countCouriers() == 0) {
            dao.upsertCouriers(seedCouriers().map { CourierEntity.fromDomain(it) })
        }
        if (dao.countRegions() == 0) {
            val regions = seedRegions()
            dao.upsertRegions(regions.map { OfflineRegionEntity.fromDomain(it) })
        }
        if (dao.countOrders() == 0) {
            dao.upsertOrders(seedOrders().map { DeliveryOrderEntity.fromDomain(it) })
        }
    }

    suspend fun upsertOrder(order: DeliveryOrder) {
        dao.upsertOrder(DeliveryOrderEntity.fromDomain(order))
    }

    suspend fun assignOrderToCourier(order: DeliveryOrder, courierId: String): Boolean {
        if (order.status != OrderStatus.AGUARDANDO_MATCH || order.assignedCourierId != null) {
            return false
        }
        val updated = order.copy(
            assignedCourierId = courierId,
            status = OrderStatus.DESPACHADO
        )
        dao.upsertOrder(DeliveryOrderEntity.fromDomain(updated))
        return true
    }

    suspend fun markStopCompleted(
        order: DeliveryOrder,
        stopType: StopType,
        routeSummary: String = "",
        routeDistanceKm: Double = 0.0,
        finalCostBrl: Double = 0.0,
        deliveryDurationMin: Int = 0,
        completedAtMs: Long = System.currentTimeMillis()
    ): DeliveryOrder? {
        val alreadyDone = when (stopType) {
            StopType.COLETA -> order.pickupCompleted || order.status == OrderStatus.ENTREGUE
            StopType.ENTREGA -> order.dropoffCompleted || order.status == OrderStatus.ENTREGUE
        }
        if (alreadyDone) return null

        val updated = when (stopType) {
            StopType.COLETA -> order.copy(
                pickupCompleted = true,
                status = OrderStatus.EM_TRANSITO,
                routeSummary = routeSummary.ifBlank { order.routeSummary },
                routeDistanceKm = if (routeDistanceKm > 0.0) routeDistanceKm else order.routeDistanceKm,
                deliveryDurationMin = if (deliveryDurationMin > 0) deliveryDurationMin else order.deliveryDurationMin
            )
            StopType.ENTREGA -> order.copy(
                pickupCompleted = true,
                dropoffCompleted = true,
                status = OrderStatus.ENTREGUE,
                completedAtMs = completedAtMs,
                routeSummary = routeSummary.ifBlank {
                    "${order.pickupLabel.substringBefore(" /")} → ${order.dropoffLabel.substringBefore(" /")}"
                },
                routeDistanceKm = if (routeDistanceKm > 0.0) routeDistanceKm else order.routeDistanceKm,
                finalCostBrl = if (finalCostBrl > 0.0) finalCostBrl else order.payoutBrl,
                deliveryDurationMin = if (deliveryDurationMin > 0) deliveryDurationMin else order.deliveryDurationMin
            )
        }
        dao.upsertOrder(DeliveryOrderEntity.fromDomain(updated))
        return updated
    }

    suspend fun downloadOfflineRegion(region: OfflineMapRegion) {
        activeDownloadProgress.value = activeDownloadProgress.value + (region.id to 0.05f)
        try {
            val (tileCount, sizeMb) = tileEngine.downloadRegion(region) { done, total, _ ->
                val pct = (done.toFloat() / total.toFloat()).coerceIn(0.05f, 0.99f)
                activeDownloadProgress.value = activeDownloadProgress.value + (region.id to pct)
            }
            val updated = region.copy(
                cachedTiles = tileCount,
                cachedSizeMb = sizeMb,
                isDownloaded = true,
                lastUpdatedMs = System.currentTimeMillis()
            )
            dao.upsertRegion(OfflineRegionEntity.fromDomain(updated))
        } finally {
            activeDownloadProgress.value = activeDownloadProgress.value - region.id
        }
    }

    suspend fun removeOfflineRegion(region: OfflineMapRegion) {
        tileEngine.deleteRegionCache(region)
        val cleared = region.copy(
            cachedTiles = 0,
            cachedSizeMb = 0.0,
            isDownloaded = false,
            lastUpdatedMs = 0L
        )
        dao.upsertRegion(OfflineRegionEntity.fromDomain(cleared))
    }

    suspend fun saveProofOfDelivery(record: ProofOfDeliveryRecord) {
        dao.upsertProofOfDelivery(ProofOfDeliveryEntity.fromDomain(record))
    }

    suspend fun resetDemoScenario() {
        dao.upsertCouriers(seedCouriers().map { CourierEntity.fromDomain(it) })
        dao.upsertOrders(seedOrders().map { DeliveryOrderEntity.fromDomain(it) })
        dao.clearProofsOfDelivery()
    }

    private fun seedCouriers(): List<Courier> = listOf(
        Courier(
            id = "c1",
            name = "Rafael Mendes",
            vehicleType = VehicleType.MOTO_EXPRESS,
            plateOrCode = "RG-402 • Moto",
            currentLat = -23.5614,
            currentLon = -46.6559,
            headingDeg = 215.0,
            speedKmh = 42.0,
            currentLoadKg = 6.5,
            rating = 4.94,
            offlineRegionsReady = setOf("centro_paulista", "zona_sul"),
            activeStopsCount = 4
        ),
        Courier(
            id = "c2",
            name = "Camila Duarte",
            vehicleType = VehicleType.FIORINO_VAN,
            plateOrCode = "RG-819 • Fiorino",
            currentLat = -23.5754,
            currentLon = -46.6409,
            headingDeg = 180.0,
            speedKmh = 36.0,
            currentLoadKg = 85.0,
            rating = 4.91,
            offlineRegionsReady = setOf("centro_paulista", "abc_anchieta"),
            activeStopsCount = 1
        ),
        Courier(
            id = "c3",
            name = "Lucas Ferreira",
            vehicleType = VehicleType.CARGO_BIKE,
            plateOrCode = "RG-117 • Cargo",
            currentLat = -23.5673,
            currentLon = -46.6938,
            headingDeg = 120.0,
            speedKmh = 21.0,
            currentLoadKg = 8.0,
            rating = 4.88,
            offlineRegionsReady = setOf("zona_oeste", "centro_paulista"),
            activeStopsCount = 0
        ),
        Courier(
            id = "c4",
            name = "Bruno Alencar",
            vehicleType = VehicleType.VAN_REFRIGERADA,
            plateOrCode = "RG-905 • Van",
            currentLat = -23.5403,
            currentLon = -46.5764,
            headingDeg = 270.0,
            speedKmh = 48.0,
            currentLoadKg = 140.0,
            rating = 4.97,
            offlineRegionsReady = setOf("leste_guarulhos", "centro_paulista"),
            activeStopsCount = 0
        )
    )

    private fun seedOrders(): List<DeliveryOrder> = listOf(
        // Active assigned orders on courier c1 (intentionally suboptimal initial ordering so 2-Opt shows clear gains!)
        DeliveryOrder(
            id = "ord_101",
            code = "LG-4810",
            clientName = "FarmaTech Centro",
            pickupLabel = "Av. Paulista, 1374",
            dropoffLabel = "Vila Olímpia / Berrini",
            pickupLat = -23.5614,
            pickupLon = -46.6559,
            dropoffLat = -23.5955,
            dropoffLon = -46.6872,
            weightKg = 3.2,
            urgency = OrderUrgency.EXPRESSO,
            regionId = "centro_paulista",
            payoutBrl = 42.50,
            assignedCourierId = "c1",
            status = OrderStatus.EM_TRANSITO,
            pickupCompleted = true,
            dropoffCompleted = false
        ),
        DeliveryOrder(
            id = "ord_102",
            code = "LG-4812",
            clientName = "MedSupply Paulista",
            pickupLabel = "Pinheiros / Faria Lima",
            dropoffLabel = "Moema / Ibirapuera",
            pickupLat = -23.5673,
            pickupLon = -46.6938,
            dropoffLat = -23.6004,
            dropoffLon = -46.6626,
            weightKg = 4.8,
            urgency = OrderUrgency.CRITICO,
            regionId = "zona_sul",
            payoutBrl = 58.00,
            assignedCourierId = "c1",
            status = OrderStatus.DESPACHADO,
            pickupCompleted = false,
            dropoffCompleted = false
        ),
        DeliveryOrder(
            id = "ord_103",
            code = "LG-4815",
            clientName = "AutoPeças Barra Funda",
            pickupLabel = "Paraíso / 23 de Maio",
            dropoffLabel = "Itaim Bibi / JK",
            pickupLat = -23.5754,
            pickupLon = -46.6409,
            dropoffLat = -23.5865,
            dropoffLon = -46.6788,
            weightKg = 2.4,
            urgency = OrderUrgency.NORMAL,
            regionId = "centro_paulista",
            payoutBrl = 31.90,
            assignedCourierId = "c1",
            status = OrderStatus.DESPACHADO,
            pickupCompleted = false,
            dropoffCompleted = false
        ),
        // Pending orders in Brokerage Marketplace Queue
        DeliveryOrder(
            id = "ord_201",
            code = "MK-9021",
            clientName = "Lab Diagnóstica Sul",
            pickupLabel = "República / Consolação",
            dropoffLabel = "Brooklin / Marginal",
            pickupLat = -23.5431,
            pickupLon = -46.6428,
            dropoffLat = -23.6114,
            dropoffLon = -46.6974,
            weightKg = 5.0,
            urgency = OrderUrgency.CRITICO,
            regionId = "centro_paulista",
            payoutBrl = 64.00,
            assignedCourierId = null,
            status = OrderStatus.AGUARDANDO_MATCH
        ),
        DeliveryOrder(
            id = "ord_202",
            code = "MK-9024",
            clientName = "E-Commerce Express",
            pickupLabel = "Ipiranga / Av. do Estado",
            dropoffLabel = "São Bernardo Hub ABC",
            pickupLat = -23.5912,
            pickupLon = -46.6059,
            dropoffLat = -23.6914,
            dropoffLon = -46.5646,
            weightKg = 48.0,
            urgency = OrderUrgency.EXPRESSO,
            regionId = "abc_anchieta",
            payoutBrl = 118.00,
            assignedCourierId = null,
            status = OrderStatus.AGUARDANDO_MATCH
        ),
        DeliveryOrder(
            id = "ord_203",
            code = "MK-9029",
            clientName = "BioFrio Alimentos",
            pickupLabel = "Tatuapé / Radial Leste",
            dropoffLabel = "Hub Logístico Guarulhos",
            pickupLat = -23.5403,
            pickupLon = -46.5764,
            dropoffLat = -23.4543,
            dropoffLon = -46.5333,
            weightKg = 210.0,
            urgency = OrderUrgency.NORMAL,
            regionId = "leste_guarulhos",
            payoutBrl = 165.00,
            assignedCourierId = null,
            status = OrderStatus.AGUARDANDO_MATCH
        ),
        // Historical completed deliveries for immediate Trip History & performance-over-time tracking
        DeliveryOrder(
            id = "ord_hist_1",
            code = "LG-4782",
            clientName = "Clínica Bela Vista",
            pickupLabel = "Av. Paulista, 900",
            dropoffLabel = "Moema / Bem-Te-Vi",
            pickupLat = -23.5632,
            pickupLon = -46.6524,
            dropoffLat = -23.6004,
            dropoffLon = -46.6626,
            weightKg = 2.1,
            urgency = OrderUrgency.EXPRESSO,
            regionId = "zona_sul",
            payoutBrl = 36.80,
            assignedCourierId = "c1",
            status = OrderStatus.ENTREGUE,
            pickupCompleted = true,
            dropoffCompleted = true,
            completedAtMs = System.currentTimeMillis() - 2L * 3_600_000L,
            routeSummary = "Av. Paulista → 23 de Maio → Ibirapuera",
            routeDistanceKm = 6.9,
            finalCostBrl = 36.84,
            deliveryDurationMin = 18
        ),
        DeliveryOrder(
            id = "ord_hist_2",
            code = "LG-4755",
            clientName = "TechParts Faria Lima",
            pickupLabel = "Barra Funda / Memorial",
            dropoffLabel = "Itaim Bibi / Faria Lima",
            pickupLat = -23.5269,
            pickupLon = -46.6675,
            dropoffLat = -23.5865,
            dropoffLon = -46.6788,
            weightKg = 6.4,
            urgency = OrderUrgency.NORMAL,
            regionId = "zona_oeste",
            payoutBrl = 44.20,
            assignedCourierId = "c1",
            status = OrderStatus.ENTREGUE,
            pickupCompleted = true,
            dropoffCompleted = true,
            completedAtMs = System.currentTimeMillis() - 26L * 3_600_000L,
            routeSummary = "Av. Pacaembu → Rebouças → Faria Lima",
            routeDistanceKm = 8.9,
            finalCostBrl = 44.04,
            deliveryDurationMin = 24
        ),
        DeliveryOrder(
            id = "ord_hist_3",
            code = "LG-4719",
            clientName = "Distribuidora Anchieta",
            pickupLabel = "Ipiranga / Nazaré",
            dropoffLabel = "São Bernardo Hub ABC",
            pickupLat = -23.5912,
            pickupLon = -46.6059,
            dropoffLat = -23.6914,
            dropoffLon = -46.5646,
            weightKg = 92.0,
            urgency = OrderUrgency.EXPRESSO,
            regionId = "abc_anchieta",
            payoutBrl = 96.50,
            assignedCourierId = "c2",
            status = OrderStatus.ENTREGUE,
            pickupCompleted = true,
            dropoffCompleted = true,
            completedAtMs = System.currentTimeMillis() - 3L * 86_400_000L,
            routeSummary = "Via Anchieta → Sacomã → SBC",
            routeDistanceKm = 14.8,
            finalCostBrl = 96.52,
            deliveryDurationMin = 36
        ),
        DeliveryOrder(
            id = "ord_hist_4",
            code = "LG-4680",
            clientName = "LogFarma Zona Norte",
            pickupLabel = "Sé / Praça Clóvis",
            dropoffLabel = "Santana / Voluntários",
            pickupLat = -23.5505,
            pickupLon = -46.6333,
            dropoffLat = -23.5015,
            dropoffLon = -46.6285,
            weightKg = 3.6,
            urgency = OrderUrgency.CRITICO,
            regionId = "centro_paulista",
            payoutBrl = 39.40,
            assignedCourierId = "c1",
            status = OrderStatus.ENTREGUE,
            pickupCompleted = true,
            dropoffCompleted = true,
            completedAtMs = System.currentTimeMillis() - 6L * 86_400_000L,
            routeSummary = "Av. Tiradentes → Cruzeiro do Sul",
            routeDistanceKm = 7.6,
            finalCostBrl = 39.36,
            deliveryDurationMin = 29
        )
    )

    private fun seedRegions(): List<OfflineMapRegion> = listOf(
        OfflineMapRegion(
            id = "centro_paulista",
            name = "Centro & Paulista",
            description = "Corredor Sé, Consolação, Paulista, Paraíso e 23 de Maio",
            minLat = -23.585,
            maxLat = -23.535,
            minLon = -46.670,
            maxLon = -46.620,
            zoomMin = 12,
            zoomMax = 14,
            estimatedTiles = 30,
            estimatedSizeMb = 1.8,
            cachedTiles = 30,
            cachedSizeMb = 1.6,
            graphNodesCount = 6,
            isDownloaded = true,
            lastUpdatedMs = System.currentTimeMillis()
        ),
        OfflineMapRegion(
            id = "zona_sul",
            name = "Zona Sul & Berrini",
            description = "Itaim Bibi, Vila Olímpia, Moema, Brooklin e Santo Amaro",
            minLat = -23.655,
            maxLat = -23.580,
            minLon = -46.715,
            maxLon = -46.650,
            zoomMin = 12,
            zoomMax = 14,
            estimatedTiles = 42,
            estimatedSizeMb = 2.6,
            cachedTiles = 0,
            cachedSizeMb = 0.0,
            graphNodesCount = 5,
            isDownloaded = false
        ),
        OfflineMapRegion(
            id = "zona_oeste",
            name = "Zona Oeste & Marginal",
            description = "Pinheiros, Faria Lima, Barra Funda, Lapa e Butantã",
            minLat = -23.580,
            maxLat = -23.515,
            minLon = -46.720,
            maxLon = -46.660,
            zoomMin = 12,
            zoomMax = 14,
            estimatedTiles = 36,
            estimatedSizeMb = 2.2,
            cachedTiles = 0,
            cachedSizeMb = 0.0,
            graphNodesCount = 4,
            isDownloaded = false
        ),
        OfflineMapRegion(
            id = "abc_anchieta",
            name = "Corredor Anchieta & ABC",
            description = "Ipiranga, Sacomã, Via Anchieta e Hub São Bernardo",
            minLat = -23.705,
            maxLat = -23.585,
            minLon = -46.620,
            maxLon = -46.550,
            zoomMin = 12,
            zoomMax = 14,
            estimatedTiles = 48,
            estimatedSizeMb = 3.1,
            cachedTiles = 0,
            cachedSizeMb = 0.0,
            graphNodesCount = 3,
            isDownloaded = false
        ),
        OfflineMapRegion(
            id = "leste_guarulhos",
            name = "Zona Leste & Guarulhos",
            description = "Radial Leste, Tatuapé, Penha, Santana e Hub Aeroporto",
            minLat = -23.550,
            maxLat = -23.445,
            minLon = -46.635,
            maxLon = -46.520,
            zoomMin = 12,
            zoomMax = 14,
            estimatedTiles = 54,
            estimatedSizeMb = 3.5,
            cachedTiles = 0,
            cachedSizeMb = 0.0,
            graphNodesCount = 4,
            isDownloaded = false
        )
    )
}
