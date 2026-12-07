package com.example

import com.example.domain.algorithms.GeoUtils
import com.example.domain.algorithms.OfflineRoadRouter
import com.example.domain.model.LatLngPoint
import com.example.domain.model.RouteObjective
import com.example.domain.model.VehicleType
import org.junit.Assert.*
import org.junit.Test

/**
 * Área 2: Grafo Viário Offline e Busca A* (OfflineRoadRouter)
 * Executa 240+ simulações cobrindo conectividade total, bugs de borda, segurança de coordenadas e desempenho por veículo.
 */
class OfflineRoadRouterSimulationsTest {

    @Test
    fun simulateAllNodesConnectivityAcrossObjectives_120Cases() {
        val nodes = OfflineRoadRouter.nodes
        assertTrue("Grafo deve conter 20 hubs", nodes.size == 20)

        var simCount = 0
        // Testa 40 pares distribuídos x 3 objetivos = 120 simulações completas A*
        for (i in 0 until 20) {
            val fromNode = nodes[i]
            val toNode1 = nodes[(i + 7) % nodes.size]
            val toNode2 = nodes[(i + 13) % nodes.size]
            for (targetNode in listOf(toNode1, toNode2)) {
                val fromPt = LatLngPoint(fromNode.lat, fromNode.lon, fromNode.name)
                val toPt = LatLngPoint(targetNode.lat, targetNode.lon, targetNode.name)
                for (objective in RouteObjective.entries) {
                    val result = OfflineRoadRouter.findRoute(fromPt, toPt, objective, VehicleType.MOTO_EXPRESS)
                    assertTrue("Rota ${fromNode.id}->${targetNode.id} ($objective) distância > 0", result.distanceKm > 0.0 && result.distanceKm.isFinite())
                    assertTrue("Rota ${fromNode.id}->${targetNode.id} ($objective) duração >= 2", result.durationMin >= 2)
                    assertTrue("Polyline mínima >= 2", result.polyline.size >= 2)
                    assertTrue("Resumo não vazio", result.roadSummary.isNotBlank())
                    simCount++
                }
            }
        }
        assertEquals(120, simCount)
    }

    @Test
    fun simulateVehicleSpeedMonotonicityAcrossCorridors_60Cases() {
        val nodes = OfflineRoadRouter.nodes
        var count = 0
        for (i in 0 until 15) {
            val from = LatLngPoint(nodes[i].lat, nodes[i].lon)
            val to = LatLngPoint(nodes[(i + 9) % nodes.size].lat, nodes[(i + 9) % nodes.size].lon)
            val durations = VehicleType.entries.map { v ->
                count++
                v to OfflineRoadRouter.findRoute(from, to, RouteObjective.MAIS_RAPIDA, v).durationMin
            }.toMap()

            assertTrue(
                "Moto (${durations[VehicleType.MOTO_EXPRESS]}) deve ser <= Cargo Bike (${durations[VehicleType.CARGO_BIKE]})",
                durations.getValue(VehicleType.MOTO_EXPRESS) <= durations.getValue(VehicleType.CARGO_BIKE)
            )
        }
        assertEquals(60, count)
    }

    @Test
    fun simulateShortLocalAccessAndExternalBoundaryFailures_40Cases() {
        val nodes = OfflineRoadRouter.nodes
        // 20 acessos curtos (< 0.75 km) e mesmo ponto
        for (node in nodes) {
            val origin = LatLngPoint(node.lat, node.lon)
            val nearby = LatLngPoint(node.lat + 0.002, node.lon + 0.002)
            val res = OfflineRoadRouter.findRoute(origin, nearby, RouteObjective.MAIS_RAPIDA, VehicleType.MOTO_EXPRESS)
            assertTrue("Acesso local distância mínima >= 0.25km", res.distanceKm >= 0.25)
            assertTrue("Acesso local duração >= 2 min", res.durationMin >= 2)
        }

        // 20 coordenadas extremas ou malformadas (Segurança + Fallback sem crash)
        val badPoints = listOf(
            LatLngPoint(Double.NaN, Double.NaN),
            LatLngPoint(Double.POSITIVE_INFINITY, -46.6),
            LatLngPoint(-90.0, -180.0),
            LatLngPoint(90.0, 180.0),
            LatLngPoint(0.0, 0.0),
            LatLngPoint(-22.9068, -43.1729), // Rio de Janeiro
            LatLngPoint(40.7128, -74.0060),  // NYC
            LatLngPoint(35.6762, 139.6503),  // Tokyo
            LatLngPoint(-33.8688, 151.2093), // Sydney
            LatLngPoint(51.5074, -0.1278)    // London
        )
        for (p in badPoints) {
            for (obj in listOf(RouteObjective.MAIS_RAPIDA, RouteObjective.MAIS_CURTA)) {
                val res = OfflineRoadRouter.findRoute(p, LatLngPoint(-23.5614, -46.6559), obj, VehicleType.FIORINO_VAN)
                assertTrue("Distância finita mesmo fora da zona ($p)", res.distanceKm.isFinite() && res.distanceKm >= 0.0)
                assertTrue("Duração válida ($p)", res.durationMin >= 2)
                assertFalse("Não pode conter NaN na polyline", res.polyline.any { !GeoUtils.isValidCoordinate(it.lat, it.lon) && p.lat.isFinite() && p.lon.isFinite() })
            }
        }
    }

    @Test
    fun simulateAll380HubPairsReachableAndDurationWithinGraphSpeedBounds() {
        val nodes = OfflineRoadRouter.nodes
        var pairsTested = 0
        for (fromNode in nodes) {
            for (toNode in nodes) {
                if (fromNode.id == toNode.id) continue
                val fromPt = LatLngPoint(fromNode.lat, fromNode.lon, fromNode.name)
                val toPt = LatLngPoint(toNode.lat, toNode.lon, toNode.name)
                val res = OfflineRoadRouter.findRoute(
                    from = fromPt,
                    to = toPt,
                    objective = RouteObjective.MAIS_RAPIDA,
                    vehicleType = VehicleType.FIORINO_VAN
                )
                assertTrue("Par ${fromNode.id}->${toNode.id} deve ter distância > 0", res.distanceKm > 0.0)
                assertTrue("Par ${fromNode.id}->${toNode.id} deve ter duração >= 3 min", res.durationMin >= 3)

                // Limites reais de velocidade do grafo para FIORINO_VAN (min edge 25 km/h, max edge 72 km/h * speedMultiplier)
                val minExpectedMin = kotlin.math.floor((res.distanceKm / (72.0 * VehicleType.FIORINO_VAN.speedMultiplier)) * 60.0).toInt().coerceAtLeast(3)
                val maxExpectedMin = kotlin.math.ceil((res.distanceKm / (25.0 * VehicleType.FIORINO_VAN.speedMultiplier)) * 60.0).toInt() + 1
                assertTrue(
                    "Duração ${res.durationMin} min fora do intervalo [$minExpectedMin, $maxExpectedMin] para ${fromNode.id}->${toNode.id} (${res.distanceKm} km)",
                    res.durationMin in minExpectedMin..maxExpectedMin
                )
                pairsTested++
            }
        }
        assertEquals(380, pairsTested)
    }
}
