package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.domain.model.*

@Entity(tableName = "delivery_orders")
data class DeliveryOrderEntity(
    @PrimaryKey val id: String,
    val code: String,
    val clientName: String,
    val pickupLabel: String,
    val dropoffLabel: String,
    val pickupLat: Double,
    val pickupLon: Double,
    val dropoffLat: Double,
    val dropoffLon: Double,
    val weightKg: Double,
    val urgency: String,
    val regionId: String,
    val payoutBrl: Double,
    val assignedCourierId: String?,
    val status: String,
    val pickupCompleted: Boolean,
    val dropoffCompleted: Boolean,
    val completedAtMs: Long? = null,
    val routeSummary: String = "",
    val routeDistanceKm: Double = 0.0,
    val finalCostBrl: Double = 0.0,
    val deliveryDurationMin: Int = 0
) {
    fun toDomain(): DeliveryOrder = DeliveryOrder(
        id = id,
        code = code,
        clientName = clientName,
        pickupLabel = pickupLabel,
        dropoffLabel = dropoffLabel,
        pickupLat = pickupLat,
        pickupLon = pickupLon,
        dropoffLat = dropoffLat,
        dropoffLon = dropoffLon,
        weightKg = weightKg,
        urgency = runCatching { OrderUrgency.valueOf(urgency) }.getOrDefault(OrderUrgency.NORMAL),
        regionId = regionId,
        payoutBrl = payoutBrl,
        assignedCourierId = assignedCourierId,
        status = runCatching { OrderStatus.valueOf(status) }.getOrDefault(OrderStatus.AGUARDANDO_MATCH),
        pickupCompleted = pickupCompleted,
        dropoffCompleted = dropoffCompleted,
        completedAtMs = completedAtMs,
        routeSummary = routeSummary,
        routeDistanceKm = if (routeDistanceKm.isFinite() && routeDistanceKm >= 0.0) routeDistanceKm else 0.0,
        finalCostBrl = if (finalCostBrl.isFinite() && finalCostBrl >= 0.0) finalCostBrl else 0.0,
        deliveryDurationMin = deliveryDurationMin.coerceAtLeast(0)
    )

    companion object {
        fun fromDomain(order: DeliveryOrder): DeliveryOrderEntity = DeliveryOrderEntity(
            id = order.id,
            code = order.code,
            clientName = order.clientName,
            pickupLabel = order.pickupLabel,
            dropoffLabel = order.dropoffLabel,
            pickupLat = order.pickupLat,
            pickupLon = order.pickupLon,
            dropoffLat = order.dropoffLat,
            dropoffLon = order.dropoffLon,
            weightKg = order.weightKg,
            urgency = order.urgency.name,
            regionId = order.regionId,
            payoutBrl = order.payoutBrl,
            assignedCourierId = order.assignedCourierId,
            status = order.status.name,
            pickupCompleted = order.pickupCompleted,
            dropoffCompleted = order.dropoffCompleted,
            completedAtMs = order.completedAtMs,
            routeSummary = order.routeSummary,
            routeDistanceKm = if (order.routeDistanceKm.isFinite() && order.routeDistanceKm >= 0.0) order.routeDistanceKm else 0.0,
            finalCostBrl = if (order.finalCostBrl.isFinite() && order.finalCostBrl >= 0.0) order.finalCostBrl else 0.0,
            deliveryDurationMin = order.deliveryDurationMin.coerceAtLeast(0)
        )
    }
}

@Entity(tableName = "couriers")
data class CourierEntity(
    @PrimaryKey val id: String,
    val name: String,
    val vehicleType: String,
    val plateOrCode: String,
    val currentLat: Double,
    val currentLon: Double,
    val headingDeg: Double,
    val speedKmh: Double,
    val currentLoadKg: Double,
    val rating: Double,
    val offlineRegionsCsv: String,
    val activeStopsCount: Int,
    val isAvailable: Boolean
) {
    fun toDomain(): Courier = Courier(
        id = id,
        name = name,
        vehicleType = runCatching { VehicleType.valueOf(vehicleType) }.getOrDefault(VehicleType.MOTO_EXPRESS),
        plateOrCode = plateOrCode,
        currentLat = currentLat,
        currentLon = currentLon,
        headingDeg = headingDeg,
        speedKmh = speedKmh,
        currentLoadKg = currentLoadKg,
        rating = rating,
        offlineRegionsReady = offlineRegionsCsv.split(",").filter { it.isNotBlank() }.toSet(),
        activeStopsCount = activeStopsCount,
        isAvailable = isAvailable
    )

    companion object {
        fun fromDomain(courier: Courier): CourierEntity = CourierEntity(
            id = courier.id,
            name = courier.name,
            vehicleType = courier.vehicleType.name,
            plateOrCode = courier.plateOrCode,
            currentLat = courier.currentLat,
            currentLon = courier.currentLon,
            headingDeg = courier.headingDeg,
            speedKmh = courier.speedKmh,
            currentLoadKg = courier.currentLoadKg,
            rating = courier.rating,
            offlineRegionsCsv = courier.offlineRegionsReady.joinToString(","),
            activeStopsCount = courier.activeStopsCount,
            isAvailable = courier.isAvailable
        )
    }
}

@Entity(tableName = "offline_regions")
data class OfflineRegionEntity(
    @PrimaryKey val id: String,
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
    val lastUpdatedMs: Long
) {
    fun toDomain(isDownloading: Boolean = false, progress: Float = 0f): OfflineMapRegion =
        OfflineMapRegion(
            id = id,
            name = name,
            description = description,
            minLat = minLat,
            maxLat = maxLat,
            minLon = minLon,
            maxLon = maxLon,
            zoomMin = zoomMin,
            zoomMax = zoomMax,
            estimatedTiles = estimatedTiles,
            estimatedSizeMb = estimatedSizeMb,
            cachedTiles = cachedTiles,
            cachedSizeMb = cachedSizeMb,
            graphNodesCount = graphNodesCount,
            isDownloaded = isDownloaded,
            isDownloading = isDownloading,
            downloadProgress = progress,
            lastUpdatedMs = lastUpdatedMs
        )

    companion object {
        fun fromDomain(region: OfflineMapRegion): OfflineRegionEntity = OfflineRegionEntity(
            id = region.id,
            name = region.name,
            description = region.description,
            minLat = region.minLat,
            maxLat = region.maxLat,
            minLon = region.minLon,
            maxLon = region.maxLon,
            zoomMin = region.zoomMin,
            zoomMax = region.zoomMax,
            estimatedTiles = region.estimatedTiles,
            estimatedSizeMb = region.estimatedSizeMb,
            cachedTiles = region.cachedTiles,
            cachedSizeMb = region.cachedSizeMb,
            graphNodesCount = region.graphNodesCount,
            isDownloaded = region.isDownloaded,
            lastUpdatedMs = region.lastUpdatedMs
        )
    }
}

@Entity(tableName = "proofs_of_delivery")
data class ProofOfDeliveryEntity(
    @PrimaryKey val id: String,
    val orderId: String,
    val orderCode: String,
    val stopType: String,
    val receiverName: String,
    val photoUri: String?,
    val signatureStrokeCount: Int,
    val timestampMs: Long
) {
    fun toDomain(): ProofOfDeliveryRecord = ProofOfDeliveryRecord(
        id = id,
        orderId = orderId,
        orderCode = orderCode,
        stopType = runCatching { StopType.valueOf(stopType) }.getOrDefault(StopType.ENTREGA),
        receiverName = receiverName,
        photoUri = photoUri,
        signatureStrokeCount = signatureStrokeCount.coerceAtLeast(0),
        timestampMs = timestampMs
    )

    companion object {
        fun fromDomain(record: ProofOfDeliveryRecord): ProofOfDeliveryEntity = ProofOfDeliveryEntity(
            id = record.id,
            orderId = record.orderId,
            orderCode = record.orderCode,
            stopType = record.stopType.name,
            receiverName = record.receiverName,
            photoUri = record.photoUri,
            signatureStrokeCount = record.signatureStrokeCount,
            timestampMs = record.timestampMs
        )
    }
}

