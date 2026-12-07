package com.example

import com.example.domain.algorithms.OfflineRoadRouter
import com.example.domain.algorithms.RouteOptimizer
import com.example.domain.model.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Área 3: Otimizador Multi-Parada 2-Opt e Custo Dinâmico (RouteOptimizer)
 * Executa 140+ simulações cobrindo precedência, busca local 2-Opt, falhas de dados e estimativa dinâmica de custo.
 */
class RouteOptimizerSimulationsTest {

    @Test
    fun simulateStochasticMultiOrderPrecedenceAnd2Opt_120Cases() {
        val rng = Random(2026)
        val hubs = OfflineRoadRouter.nodes
        var simCount = 0

        repeat(40) { scenarioIdx ->
            val orderCount = 1 + (scenarioIdx % 4) // 1..4 pedidos = 2..8 paradas
            val originHub = hubs[rng.nextInt(hubs.size)]
            val origin = LatLngPoint(originHub.lat, originHub.lon, originHub.name)

            val orders = (0 until orderCount).map { oIdx ->
                val pHub = hubs[rng.nextInt(hubs.size)]
                val dHub = hubs[rng.nextInt(hubs.size)]
                val urgency = OrderUrgency.entries[rng.nextInt(OrderUrgency.entries.size)]
                DeliveryOrder(
                    id = "sim_${scenarioIdx}_$oIdx",
                    code = "S-$scenarioIdx-$oIdx",
                    clientName = "Cliente $oIdx",
                    pickupLabel = pHub.name,
                    dropoffLabel = dHub.name,
                    pickupLat = pHub.lat,
                    pickupLon = pHub.lon,
                    dropoffLat = dHub.lat,
                    dropoffLon = dHub.lon,
                    weightKg = 1.0 + rng.nextDouble(20.0),
                    urgency = urgency,
                    regionId = dHub.regionId,
                    payoutBrl = 35.0,
                    pickupCompleted = (oIdx == 0 && scenarioIdx % 5 == 0)
                )
            }

            for (objective in RouteObjective.entries) {
                val vehicle = VehicleType.entries[(scenarioIdx + objective.ordinal) % VehicleType.entries.size]
                val plan = RouteOptimizer.buildRoutePlan(
                    origin = origin,
                    orders = orders,
                    objective = objective,
                    vehicleType = vehicle,
                    cachedRegionIds = setOf("centro_paulista", "zona_sul"),
                    use2Opt = true
                )

                // Verifica precedência estrita Coleta -> Entrega
                for (order in orders) {
                    if (!order.pickupCompleted && !order.dropoffCompleted) {
                        val pIdx = plan.stops.indexOfFirst { it.orderId == order.id && it.stopType == StopType.COLETA }
                        val dIdx = plan.stops.indexOfFirst { it.orderId == order.id && it.stopType == StopType.ENTREGA }
                        assertTrue("Sim #$simCount: Coleta ($pIdx) deve preceder Entrega ($dIdx)", pIdx in 0 until dIdx)
                    }
                }
                assertTrue("Distância finita", plan.totalDistanceKm.isFinite() && plan.totalDistanceKm > 0.0)
                assertTrue("Custo estimado positivo", plan.estimatedDeliveryCostBrl > 0.0 && plan.estimatedDeliveryCostBrl.isFinite())
                assertEquals("Segmentos == Paradas", plan.stops.size, plan.segments.size)
                simCount++
            }
        }
        assertEquals(120, simCount)
    }

    @Test
    fun simulateEmptyCompletedAndDegenerateOrderFailures_15Cases() {
        val origin = LatLngPoint(-23.5614, -46.6559)
        // Lista vazia
        val emptyPlan = RouteOptimizer.buildRoutePlan(origin, emptyList(), RouteObjective.MAIS_RAPIDA, VehicleType.MOTO_EXPRESS, emptySet())
        assertEquals(0, emptyPlan.stops.size)
        assertEquals(0.0, emptyPlan.estimatedDeliveryCostBrl, 1e-6)

        // Todos pedidos já entregues
        val doneOrder = DeliveryOrder(
            id = "done", code = "D1", clientName = "C", pickupLabel = "P", dropoffLabel = "D",
            pickupLat = -23.56, pickupLon = -46.65, dropoffLat = -23.57, dropoffLon = -46.66,
            weightKg = 2.0, urgency = OrderUrgency.NORMAL, regionId = "centro_paulista",
            payoutBrl = 20.0, pickupCompleted = true, dropoffCompleted = true
        )
        val donePlan = RouteOptimizer.buildRoutePlan(origin, listOf(doneOrder), RouteObjective.MAIS_CURTA, VehicleType.CARGO_BIKE, emptySet())
        assertEquals(0, donePlan.stops.size)
        assertEquals(0.0, donePlan.estimatedDeliveryCostBrl, 1e-6)

        // 13 variações de distâncias inválidas / limites para estimativa de custo
        val invalidDistances = listOf(-100.0, -0.001, 0.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
        for (v in VehicleType.entries) {
            for (d in invalidDistances) {
                val cost = RouteOptimizer.estimateDeliveryCostBrl(d, v)
                assertEquals("Distância inválida $d deve retornar custo 0.0", 0.0, cost, 1e-6)
            }
        }
    }

    @Test
    fun simulateDynamicRouteCostAndSavingsBehavior_16Cases() {
        for (v in VehicleType.entries) {
            val cShort = RouteOptimizer.estimateDeliveryCostBrl(5.0, v)
            val cMed = RouteOptimizer.estimateDeliveryCostBrl(15.0, v)
            val cLong = RouteOptimizer.estimateDeliveryCostBrl(30.0, v)
            assertTrue("Custo crescente com distância ($v)", cShort < cMed && cMed < cLong)
        }
        assertTrue(
            "Bike Cargo deve ser mais barata que Van Refrigerada para 10 km",
            RouteOptimizer.estimateDeliveryCostBrl(10.0, VehicleType.CARGO_BIKE) <
                RouteOptimizer.estimateDeliveryCostBrl(10.0, VehicleType.VAN_REFRIGERADA)
        )
    }
}
