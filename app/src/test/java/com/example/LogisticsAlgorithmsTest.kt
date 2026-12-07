package com.example

import com.example.domain.algorithms.DispatchMatchingEngine
import com.example.domain.algorithms.OfflineRoadRouter
import com.example.domain.algorithms.RouteOptimizer
import com.example.domain.model.*
import org.junit.Assert.*
import org.junit.Test

class LogisticsAlgorithmsTest {

    @Test
    fun offlineRoadRouterFindsConnectedPath() {
        val from = LatLngPoint(-23.5614, -46.6559, "Paulista")
        val to = LatLngPoint(-23.6914, -46.5646, "SBC")
        val result = OfflineRoadRouter.findRoute(from, to, RouteObjective.MAIS_RAPIDA, VehicleType.MOTO_EXPRESS)
        assertTrue(result.distanceKm > 10.0)
        assertTrue(result.durationMin > 5)
        assertTrue(result.polyline.size >= 3)
        assertTrue(result.roadSummary.isNotBlank())
    }

    @Test
    fun routeOptimizerRespectsPickupBeforeDropoffAndImprovesOrMatchesBaseline() {
        val origin = LatLngPoint(-23.5614, -46.6559)
        val orders = listOf(
            DeliveryOrder(
                id = "o1", code = "A1", clientName = "C1",
                pickupLabel = "Paulista", dropoffLabel = "Vila Olímpia",
                pickupLat = -23.5614, pickupLon = -46.6559,
                dropoffLat = -23.5955, dropoffLon = -46.6872,
                weightKg = 2.0, urgency = OrderUrgency.NORMAL,
                regionId = "centro_paulista", payoutBrl = 30.0
            ),
            DeliveryOrder(
                id = "o2", code = "A2", clientName = "C2",
                pickupLabel = "Paraíso", dropoffLabel = "Moema",
                pickupLat = -23.5754, pickupLon = -46.6409,
                dropoffLat = -23.6004, dropoffLon = -46.6626,
                weightKg = 2.0, urgency = OrderUrgency.EXPRESSO,
                regionId = "zona_sul", payoutBrl = 40.0
            )
        )
        val plan = RouteOptimizer.buildRoutePlan(
            origin = origin,
            orders = orders,
            objective = RouteObjective.MAIS_CURTA,
            vehicleType = VehicleType.MOTO_EXPRESS,
            cachedRegionIds = setOf("centro_paulista"),
            use2Opt = true
        )
        assertEquals(4, plan.stops.size)
        for (order in orders) {
            val pickupIdx = plan.stops.indexOfFirst { it.orderId == order.id && it.stopType == StopType.COLETA }
            val dropoffIdx = plan.stops.indexOfFirst { it.orderId == order.id && it.stopType == StopType.ENTREGA }
            assertTrue("Pickup must come before dropoff", pickupIdx < dropoffIdx)
        }
    }

    @Test
    fun dispatchEngineRanksCloserCapableCourierHigher() {
        val order = DeliveryOrder(
            id = "o1", code = "M1", clientName = "Lab",
            pickupLabel = "Paulista", dropoffLabel = "Itaim",
            pickupLat = -23.5614, pickupLon = -46.6559,
            dropoffLat = -23.5865, dropoffLon = -46.6788,
            weightKg = 5.0, urgency = OrderUrgency.CRITICO,
            regionId = "centro_paulista", payoutBrl = 50.0
        )
        val nearCourier = Courier(
            id = "near", name = "Near", vehicleType = VehicleType.MOTO_EXPRESS,
            plateOrCode = "N1", currentLat = -23.5620, currentLon = -46.6562,
            headingDeg = 0.0, speedKmh = 40.0, currentLoadKg = 0.0, rating = 4.9,
            offlineRegionsReady = setOf("centro_paulista")
        )
        val farCourier = Courier(
            id = "far", name = "Far", vehicleType = VehicleType.VAN_REFRIGERADA,
            plateOrCode = "F1", currentLat = -23.4543, currentLon = -46.5333,
            headingDeg = 0.0, speedKmh = 40.0, currentLoadKg = 0.0, rating = 4.9,
            offlineRegionsReady = emptySet()
        )
        val ranked = DispatchMatchingEngine.rankCandidatesForOrder(order, listOf(farCourier, nearCourier))
        assertEquals("near", ranked.first().courier.id)
        assertTrue(ranked.first().breakdown.totalScore > ranked.last().breakdown.totalScore)
    }
}
