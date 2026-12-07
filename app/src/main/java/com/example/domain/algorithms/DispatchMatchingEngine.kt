package com.example.domain.algorithms

import com.example.domain.model.*
import kotlin.math.roundToInt

/**
 * Modern Brokerage & Ride-Hailing style Dispatch Matching Engine.
 * Evaluates (Order x Courier) pairs using multi-factor scoring:
 * - Proximity & Deadhead ETA (35 pts)
 * - Route Pooling / Batching Synergy (25 pts)
 * - Vehicle Capacity Utilization Fit (15 pts)
 * - SLA Urgency & Vehicle Speed Fit (15 pts)
 * - Offline Map Region Readiness (10 pts)
 */
object DispatchMatchingEngine {

    fun rankCandidatesForOrder(
        order: DeliveryOrder,
        couriers: List<Courier>,
        existingOrdersByCourier: Map<String, List<DeliveryOrder>> = emptyMap(),
        cachedOfflineRegions: Set<String> = emptySet()
    ): List<DispatchMatchCandidate> {
        val candidates = couriers
            .filter { it.isAvailable }
            .map { courier ->
                val activeOrders = existingOrdersByCourier[courier.id].orEmpty()
                val breakdown = scorePair(order, courier, activeOrders, cachedOfflineRegions)
                DispatchMatchCandidate(
                    order = order,
                    courier = courier,
                    breakdown = breakdown,
                    isRecommended = false
                )
            }
            .sortedByDescending { it.breakdown.totalScore }

        val bestFitCourierId = candidates
            .firstOrNull { it.breakdown.capacityFitScore > 0 }
            ?.courier
            ?.id

        return candidates.map { candidate ->
            candidate.copy(isRecommended = candidate.courier.id == bestFitCourierId)
        }
    }

    fun generateFleetMatches(
        pendingOrders: List<DeliveryOrder>,
        couriers: List<Courier>,
        existingOrdersByCourier: Map<String, List<DeliveryOrder>> = emptyMap(),
        cachedOfflineRegions: Set<String> = emptySet()
    ): List<DispatchMatchCandidate> {
        // Return top-ranked match per pending order, plus runners-up if desired
        val sortedOrders = pendingOrders.sortedByDescending { it.urgency.weightMultiplier }
        val result = mutableListOf<DispatchMatchCandidate>()

        for (order in sortedOrders) {
            val ranked = rankCandidatesForOrder(
                order = order,
                couriers = couriers,
                existingOrdersByCourier = existingOrdersByCourier,
                cachedOfflineRegions = cachedOfflineRegions
            )
            result.addAll(ranked.take(2))
        }
        return result
    }

    /**
     * Greedy Dispatch Assignment (auto-despacho guloso): matches each pending order
     * to the highest-scoring courier respecting weight capacity limits.
     */
    fun computeAutoDispatchPlan(
        pendingOrders: List<DeliveryOrder>,
        couriers: List<Courier>,
        existingOrdersByCourier: Map<String, List<DeliveryOrder>>,
        cachedOfflineRegions: Set<String>
    ): Map<String, DispatchMatchCandidate> {
        val assignments = mutableMapOf<String, DispatchMatchCandidate>()
        val simulatedLoad = couriers.associate { it.id to it.currentLoadKg }.toMutableMap()
        val simulatedOrders = existingOrdersByCourier.mapValues { it.value.toMutableList() }.toMutableMap()

        val priorityOrders = pendingOrders.sortedWith(
            compareByDescending<DeliveryOrder> { it.urgency.weightMultiplier }
                .thenByDescending { it.payoutBrl }
        )

        for (order in priorityOrders) {
            val eligible = couriers.filter { courier ->
                val projectedLoad = (simulatedLoad[courier.id] ?: 0.0) + order.weightKg
                courier.isAvailable && projectedLoad <= courier.vehicleType.maxWeightKg
            }
            val best = eligible
                .map { courier ->
                    val updatedCourier = courier.copy(
                        currentLoadKg = simulatedLoad[courier.id] ?: courier.currentLoadKg
                    )
                    val breakdown = scorePair(
                        order = order,
                        courier = updatedCourier,
                        activeCourierOrders = simulatedOrders[courier.id].orEmpty(),
                        cachedOfflineRegions = cachedOfflineRegions
                    )
                    DispatchMatchCandidate(order, updatedCourier, breakdown, isRecommended = true)
                }
                .maxByOrNull { it.breakdown.totalScore }

            if (best != null) {
                assignments[order.id] = best
                simulatedLoad[best.courier.id] = (simulatedLoad[best.courier.id] ?: 0.0) + order.weightKg
                simulatedOrders.getOrPut(best.courier.id) { mutableListOf() }.add(order)
            }
        }
        return assignments
    }

    fun scorePair(
        order: DeliveryOrder,
        courier: Courier,
        activeCourierOrders: List<DeliveryOrder>,
        cachedOfflineRegions: Set<String>
    ): DispatchScoreBreakdown {
        val deadheadKm = GeoUtils.haversineKm(
            courier.currentLat,
            courier.currentLon,
            order.pickupLat,
            order.pickupLon
        ) * 1.15

        val pickupEtaMin = ((deadheadKm / (36.0 * courier.vehicleType.speedMultiplier)) * 60.0)
            .roundToInt()
            .coerceAtLeast(2)

        // 1. Proximity & Deadhead Score (0..35)
        val proximityScore = (35.0 - (deadheadKm * 2.4)).roundToInt().coerceIn(4, 35)

        // 2. Pooling / Batching Synergy Score (0..25)
        val poolingScore = if (activeCourierOrders.isEmpty()) {
            21 // Clean immediate dispatch
        } else {
            val avgDistToExisting = activeCourierOrders.map { existing ->
                val pickupDist = GeoUtils.haversineKm(order.pickupLat, order.pickupLon, existing.dropoffLat, existing.dropoffLon)
                val dropoffDist = GeoUtils.haversineKm(order.dropoffLat, order.dropoffLon, existing.dropoffLat, existing.dropoffLon)
                (pickupDist + dropoffDist) / 2.0
            }.average()
            // High synergy if along same corridor (< 3km)
            (25.0 - (avgDistToExisting * 2.8)).roundToInt().coerceIn(4, 25)
        }

        // 3. Capacity Fit Score (0..15)
        val safeWeightKg = if (order.weightKg.isFinite()) order.weightKg.coerceAtLeast(0.0) else 0.0
        val remainingCap = (courier.vehicleType.maxWeightKg - courier.currentLoadKg).coerceAtLeast(0.0)
        val capacityScore = when {
            safeWeightKg > remainingCap -> 0
            safeWeightKg <= 15.0 && courier.vehicleType in listOf(VehicleType.MOTO_EXPRESS, VehicleType.CARGO_BIKE) -> 15
            safeWeightKg > 25.0 && courier.vehicleType in listOf(VehicleType.FIORINO_VAN, VehicleType.VAN_REFRIGERADA) -> 15
            else -> 11
        }

        // 4. Urgency & SLA Fit (0..15)
        val urgencyScore = when (order.urgency) {
            OrderUrgency.CRITICO -> if (courier.vehicleType == VehicleType.MOTO_EXPRESS && pickupEtaMin <= 12) 15 else 10
            OrderUrgency.EXPRESSO -> if (pickupEtaMin <= 18) 14 else 9
            OrderUrgency.NORMAL -> 12
        }

        // 5. Offline Coverage Readiness (0..10)
        val courierHasRegion = order.regionId in courier.offlineRegionsReady || order.regionId in cachedOfflineRegions
        val offlineScore = if (courierHasRegion) 10 else 3

        val total = (proximityScore + poolingScore + capacityScore + urgencyScore + offlineScore).coerceIn(0, 100)

        val rationale = buildString {
            append("Deslocamento vazio de ${"%.1f".format(deadheadKm)} km (${pickupEtaMin} min)")
            if (activeCourierOrders.isNotEmpty() && poolingScore >= 18) {
                append(" • Alta sinergia de agrupamento em corredor")
            }
            if (courierHasRegion) {
                append(" • Mapa offline validado")
            }
        }

        return DispatchScoreBreakdown(
            proximityScore = proximityScore,
            poolingSynergyScore = poolingScore,
            capacityFitScore = capacityScore,
            urgencySlaScore = urgencyScore,
            offlineReadinessScore = offlineScore,
            totalScore = total,
            deadheadKm = deadheadKm,
            estimatedPickupEtaMin = pickupEtaMin,
            rationale = rationale
        )
    }
}
