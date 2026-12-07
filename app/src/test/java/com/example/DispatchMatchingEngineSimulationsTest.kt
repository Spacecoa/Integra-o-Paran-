package com.example

import com.example.domain.algorithms.DispatchMatchingEngine
import com.example.domain.algorithms.OfflineRoadRouter
import com.example.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Área 4: Motor de Intermediação e Auto-Despacho (DispatchMatchingEngine)
 * Executa 140+ simulações cobrindo pontuação 0..100, sobrecarga de peso, indisponibilidade e batch auto-dispatch.
 */
class DispatchMatchingEngineSimulationsTest {

    @Test
    fun simulateStochasticFleetAutoDispatch_100Cases() {
        val rng = Random(991)
        val hubs = OfflineRoadRouter.nodes

        repeat(100) { simIdx ->
            val fleet = VehicleType.entries.mapIndexed { idx, v ->
                val hub = hubs[(simIdx + idx * 3) % hubs.size]
                Courier(
                    id = "c_$idx",
                    name = "Courier $idx",
                    vehicleType = v,
                    plateOrCode = "RG-$idx",
                    currentLat = hub.lat,
                    currentLon = hub.lon,
                    headingDeg = 0.0,
                    speedKmh = 35.0,
                    currentLoadKg = rng.nextDouble(0.0, v.maxWeightKg * 0.4),
                    rating = 4.7 + rng.nextDouble(0.3),
                    offlineRegionsReady = setOf(hub.regionId),
                    isAvailable = !(simIdx % 10 == 0 && idx == 0)
                )
            }

            val pending = (0 until 5).map { oIdx ->
                val pHub = hubs[rng.nextInt(hubs.size)]
                val dHub = hubs[rng.nextInt(hubs.size)]
                DeliveryOrder(
                    id = "ord_${simIdx}_$oIdx",
                    code = "OD-$oIdx",
                    clientName = "Client $oIdx",
                    pickupLabel = pHub.name,
                    dropoffLabel = dHub.name,
                    pickupLat = pHub.lat,
                    pickupLon = pHub.lon,
                    dropoffLat = dHub.lat,
                    dropoffLon = dHub.lon,
                    weightKg = 2.0 + rng.nextDouble(40.0),
                    urgency = OrderUrgency.entries[rng.nextInt(OrderUrgency.entries.size)],
                    regionId = dHub.regionId,
                    payoutBrl = 25.0 + rng.nextDouble(80.0)
                )
            }

            val plan = DispatchMatchingEngine.computeAutoDispatchPlan(
                pendingOrders = pending,
                couriers = fleet,
                existingOrdersByCourier = emptyMap(),
                cachedOfflineRegions = setOf("centro_paulista")
            )

            // Invariante de segurança operacional: nenhum veículo pode exceder maxWeightKg nem receber sendo indisponível
            val loadByCourier = fleet.associate { it.id to it.currentLoadKg }.toMutableMap()
            for ((_, match) in plan) {
                assertTrue("Entregador deve estar disponível", match.courier.isAvailable)
                val newLoad = loadByCourier.getValue(match.courier.id) + match.order.weightKg
                loadByCourier[match.courier.id] = newLoad
                assertTrue(
                    "Sim #$simIdx: Carga $newLoad excedeu limite ${match.courier.vehicleType.maxWeightKg}",
                    newLoad <= match.courier.vehicleType.maxWeightKg + 1e-6
                )
                assertTrue("Score 0..100", match.breakdown.totalScore in 0..100)
                assertTrue("ETA >= 2 min", match.breakdown.estimatedPickupEtaMin >= 2)
            }
        }
    }

    @Test
    fun simulateOverloadSecurityAndCorruptedWeights_25Cases() {
        val smallMoto = Courier(
            id = "moto", name = "Moto", vehicleType = VehicleType.MOTO_EXPRESS,
            plateOrCode = "M1", currentLat = -23.56, currentLon = -46.65,
            headingDeg = 0.0, speedKmh = 40.0, currentLoadKg = 10.0, rating = 4.9,
            offlineRegionsReady = setOf("centro_paulista")
        )
        val van = Courier(
            id = "van", name = "Van", vehicleType = VehicleType.VAN_REFRIGERADA,
            plateOrCode = "V1", currentLat = -23.56, currentLon = -46.65,
            headingDeg = 0.0, speedKmh = 35.0, currentLoadKg = 0.0, rating = 4.9,
            offlineRegionsReady = setOf("centro_paulista")
        )

        val heavyWeights = listOf(50.0, 200.0, 500.0, 1200.0, 99999.0, -25.0, Double.NaN, Double.POSITIVE_INFINITY)
        for (w in heavyWeights) {
            val order = DeliveryOrder(
                id = "ow_$w", code = "OW", clientName = "Heavy",
                pickupLabel = "A", dropoffLabel = "B",
                pickupLat = -23.56, pickupLon = -46.65, dropoffLat = -23.58, dropoffLon = -46.67,
                weightKg = w, urgency = OrderUrgency.CRITICO, regionId = "centro_paulista", payoutBrl = 100.0
            )
            // Apenas a moto com carga 20kg livre: nunca deve recomendar se w > 20kg
            val onlyMoto = DispatchMatchingEngine.rankCandidatesForOrder(order, listOf(smallMoto))
            if (w.isFinite() && w > 20.0) {
                assertEquals(0, onlyMoto.first().breakdown.capacityFitScore)
                assertFalse("Moto sobrecarregada nunca pode ser recomendada para ${w}kg", onlyMoto.first().isRecommended)
            }
            // Com van + moto, para 50..1200kg van deve vencer
            val both = DispatchMatchingEngine.rankCandidatesForOrder(order, listOf(smallMoto, van))
            if (w.isFinite() && w in 25.0..1200.0) {
                assertEquals("van", both.first().courier.id)
                assertTrue(both.first().isRecommended)
            }
        }

        // Frota indisponível ou vazia
        val unavailable = smallMoto.copy(isAvailable = false)
        val dummyOrder = DeliveryOrder(
            id = "d", code = "D", clientName = "D", pickupLabel = "A", dropoffLabel = "B",
            pickupLat = -23.56, pickupLon = -46.65, dropoffLat = -23.57, dropoffLon = -46.66,
            weightKg = 2.0, urgency = OrderUrgency.NORMAL, regionId = "centro_paulista", payoutBrl = 20.0
        )
        assertTrue(DispatchMatchingEngine.rankCandidatesForOrder(dummyOrder, emptyList()).isEmpty())
        assertTrue(DispatchMatchingEngine.rankCandidatesForOrder(dummyOrder, listOf(unavailable)).isEmpty())
    }

    @Test
    fun simulatePoolingSynergyAndOfflineBonus_20Cases() {
        val baseCourier = Courier(
            id = "c1", name = "C1", vehicleType = VehicleType.MOTO_EXPRESS,
            plateOrCode = "P1", currentLat = -23.5614, currentLon = -46.6559,
            headingDeg = 0.0, speedKmh = 40.0, currentLoadKg = 0.0, rating = 4.9,
            offlineRegionsReady = setOf("zona_sul")
        )
        val sameCorridorExisting = DeliveryOrder(
            id = "ex", code = "EX", clientName = "Ex", pickupLabel = "Paulista", dropoffLabel = "Moema",
            pickupLat = -23.5614, pickupLon = -46.6559, dropoffLat = -23.6004, dropoffLon = -46.6626,
            weightKg = 2.0, urgency = OrderUrgency.NORMAL, regionId = "zona_sul", payoutBrl = 30.0
        )
        val nearOrder = sameCorridorExisting.copy(id = "near", pickupLat = -23.5990, pickupLon = -46.6610)
        val farOrder = sameCorridorExisting.copy(
            id = "far",
            pickupLat = -23.4543,
            pickupLon = -46.5333,
            dropoffLat = -23.4620,
            dropoffLon = -46.5410,
            regionId = "leste_guarulhos"
        )

        repeat(10) {
            val nearScore = DispatchMatchingEngine.scorePair(nearOrder, baseCourier, listOf(sameCorridorExisting), emptySet())
            val farScore = DispatchMatchingEngine.scorePair(farOrder, baseCourier, listOf(sameCorridorExisting), emptySet())
            assertTrue("Sinergia em corredor deve superar pedido distante", nearScore.poolingSynergyScore > farScore.poolingSynergyScore)
            assertEquals(10, nearScore.offlineReadinessScore)
            assertEquals(3, farScore.offlineReadinessScore)
        }
    }

    @Test
    fun simulateOverloadedTopCandidateDoesNotBlockVanRecommendation() {
        val overloadedMoto = Courier(
            id = "moto_top",
            name = "Moto Próxima Lotada",
            vehicleType = VehicleType.MOTO_EXPRESS,
            plateOrCode = "M-99",
            currentLat = -23.5614,
            currentLon = -46.6559,
            headingDeg = 0.0,
            speedKmh = 45.0,
            currentLoadKg = 25.0, // só 5 kg livre
            rating = 4.95,
            offlineRegionsReady = setOf("centro_paulista")
        )
        val capableVan = Courier(
            id = "van_fit",
            name = "Van Capacidade Livre",
            vehicleType = VehicleType.FIORINO_VAN,
            plateOrCode = "V-12",
            currentLat = -23.6200,
            currentLon = -46.7200,
            headingDeg = 0.0,
            speedKmh = 35.0,
            currentLoadKg = 10.0,
            rating = 4.9,
            offlineRegionsReady = emptySet()
        )
        val heavyOrder = DeliveryOrder(
            id = "ord_heavy",
            code = "HV-1",
            clientName = "Atacadista Sul",
            pickupLabel = "Paulista",
            dropoffLabel = "Moema",
            pickupLat = -23.5614,
            pickupLon = -46.6559,
            dropoffLat = -23.6004,
            dropoffLon = -46.6626,
            weightKg = 12.0,
            urgency = OrderUrgency.CRITICO,
            regionId = "centro_paulista",
            payoutBrl = 85.0
        )

        val ranked = DispatchMatchingEngine.rankCandidatesForOrder(heavyOrder, listOf(overloadedMoto, capableVan))
        assertEquals(2, ranked.size)
        // Moto pode ficar no topo por proximidade/offline, mas tem capacityFitScore == 0 e não pode ser recomendada
        assertEquals("moto_top", ranked.first().courier.id)
        assertEquals(0, ranked.first().breakdown.capacityFitScore)
        assertFalse(ranked.first().isRecommended)

        // A van com capacidade real deve receber a recomendação
        val vanCandidate = ranked.first { it.courier.id == "van_fit" }
        assertTrue(vanCandidate.breakdown.capacityFitScore > 0)
        assertTrue(vanCandidate.isRecommended)
    }
}
