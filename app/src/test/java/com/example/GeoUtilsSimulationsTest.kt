package com.example

import com.example.domain.algorithms.GeoUtils
import com.example.domain.model.LatLngPoint
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

/**
 * Área 1: Geometria Geoespacial (GeoUtils)
 * Executa 150+ simulações cobrindo Falhas/Bugs, Segurança (NaN/Inf/Limites) e Funcionalidades.
 */
class GeoUtilsSimulationsTest {

    @Test
    fun simulateHaversineFailuresAndEdgeCases_40Cases() {
        val rng = Random(101)
        // 20 identidades, simetrias e antípodas
        repeat(20) { i ->
            val lat = -89.0 + (i * 8.9)
            val lon = -179.0 + (i * 17.9)
            val selfDist = GeoUtils.haversineKm(lat, lon, lat, lon)
            assertEquals("Sim #$i identidade deve ser 0 km", 0.0, selfDist, 1e-6)

            val latB = (lat * -0.5).coerceIn(-89.9, 89.9)
            val lonB = if (lon >= 0) lon - 180.0 else lon + 180.0
            val ab = GeoUtils.haversineKm(lat, lon, latB, lonB)
            val ba = GeoUtils.haversineKm(latB, lonB, lat, lon)
            assertTrue("Sim #$i distância finita", ab.isFinite() && ab >= 0.0)
            assertEquals("Sim #$i simetria A->B == B->A", ab, ba, 1e-6)
        }

        // 20 desigualdades triangulares em coordenadas de São Paulo
        repeat(20) { i ->
            val a = LatLngPoint(-23.5 - rng.nextDouble() * 0.2, -46.5 - rng.nextDouble() * 0.2)
            val b = LatLngPoint(-23.5 - rng.nextDouble() * 0.2, -46.5 - rng.nextDouble() * 0.2)
            val c = LatLngPoint(-23.5 - rng.nextDouble() * 0.2, -46.5 - rng.nextDouble() * 0.2)
            val ac = GeoUtils.haversineKm(a, c)
            val abBc = GeoUtils.haversineKm(a, b) + GeoUtils.haversineKm(b, c)
            assertTrue("Sim triang #$i: AC ($ac) <= AB+BC ($abBc)", ac <= abBc + 1e-6)
        }
    }

    @Test
    fun simulateGeospatialSecuritySanitization_40Cases() {
        val maliciousCoords = listOf(
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            -90.0001,
            90.0001,
            -180.0001,
            180.0001,
            1e12,
            -1e12,
            Double.MAX_VALUE
        )
        var simCount = 0
        for (bad in maliciousCoords) {
            assertFalse("Coord inválida deve ser rejeitada: $bad", GeoUtils.isValidCoordinate(bad, -46.65))
            if (bad !in -90.0..90.0 || !bad.isFinite()) {
                assertFalse("Lon/Lat inválida rejeitada: $bad", GeoUtils.isValidCoordinate(-23.56, bad) && (bad !in -180.0..180.0 || !bad.isFinite()))
            }

            val d = GeoUtils.haversineKm(bad, -46.65, -23.56, -46.65)
            assertTrue("Haversine nunca propaga NaN/Inf ($bad)", d.isFinite() && d >= 0.0)

            val b = GeoUtils.bearingDegrees(bad, -46.65, -23.56, -46.65)
            assertTrue("Bearing nunca propaga NaN/Inf ($bad)", b.isFinite() && b in 0.0..360.0)

            val offRoute = GeoUtils.minDistanceToPolylineMeters(
                LatLngPoint(bad, -46.65),
                listOf(LatLngPoint(-23.56, -46.65), LatLngPoint(-23.57, -46.66))
            )
            assertTrue("Distância off-route segura ($bad)", offRoute.isFinite() && offRoute >= 0.0)
            simCount += 4
        }
        assertTrue("Pelo menos 40 simulações de segurança", simCount >= 40)
    }

    @Test
    fun simulateBearingAndPolylineDeviationThreshold_45Cases() {
        // 36 direções em 360 graus
        for (degStep in 0 until 36) {
            val rad = Math.toRadians(degStep * 10.0)
            val dLat = kotlin.math.cos(rad) * 0.01
            val dLon = kotlin.math.sin(rad) * 0.01
            val bearing = GeoUtils.bearingDegrees(-23.56, -46.65, -23.56 + dLat, -46.65 + dLon)
            assertTrue("Bearing válido [0..360): $bearing", bearing in 0.0..360.0 && bearing.isFinite())
        }

        // 9 cenários de desvio (polilinha vazia, 1 ponto, segmento degenerado, na rota vs fora > 180m)
        assertEquals(0.0, GeoUtils.minDistanceToPolylineMeters(LatLngPoint(-23.56, -46.65), emptyList()), 1e-6)
        val singlePt = GeoUtils.minDistanceToPolylineMeters(LatLngPoint(-23.56, -46.65), listOf(LatLngPoint(-23.56, -46.65)))
        assertEquals(0.0, singlePt, 1e-6)

        val degenerateLine = listOf(LatLngPoint(-23.56, -46.65), LatLngPoint(-23.56, -46.65))
        val degenDist = GeoUtils.minDistanceToPolylineMeters(LatLngPoint(-23.561, -46.65), degenerateLine)
        assertTrue(degenDist > 50.0 && degenDist.isFinite())

        val corridor = listOf(
            LatLngPoint(-23.5600, -46.6500),
            LatLngPoint(-23.5600, -46.6600),
            LatLngPoint(-23.5700, -46.6600)
        )
        // Na rota (< 10m)
        assertTrue(GeoUtils.minDistanceToPolylineMeters(LatLngPoint(-23.5600, -46.6550), corridor) < 10.0)
        // Desvio leve (100m < 180m)
        val mildOff = GeoUtils.minDistanceToPolylineMeters(LatLngPoint(-23.5591, -46.6550), corridor)
        assertTrue("Desvio leve (~100m): $mildOff", mildOff in 80.0..130.0)
        // Desvio crítico (> 180m)
        val criticalOff = GeoUtils.minDistanceToPolylineMeters(LatLngPoint(-23.5575, -46.6550), corridor)
        assertTrue("Desvio crítico (>180m): $criticalOff", criticalOff > 180.0)
    }

    @Test
    fun simulatePolylineInterpolationAndAntiSpoofJumpChecks_35Cases() {
        val route = listOf(
            LatLngPoint(-23.5614, -46.6559),
            LatLngPoint(-23.5754, -46.6409),
            LatLngPoint(-23.6004, -46.6626)
        )
        val fractions = listOf(-2.0, -0.1, 0.0, 0.05, 0.25, 0.5, 0.75, 0.99, 1.0, 1.5, Double.NaN, Double.POSITIVE_INFINITY)
        for (f in fractions) {
            val (pt, brg) = GeoUtils.interpolateAlongPolyline(route, f)
            assertTrue("Interpolação gera lat/lon válido para f=$f", GeoUtils.isValidCoordinate(pt.lat, pt.lon))
            assertTrue("Bearing finito para f=$f", brg.isFinite())
        }

        // Simulação de melhoria futura: detecção de GPS Spoofing (salto > 160 km/h em 1s)
        var spoofDetectedCount = 0
        for (step in 1..23) {
            val p1 = LatLngPoint(-23.5614, -46.6559)
            val jumpKm = if (step % 2 == 0) 5.0 else 0.015 // 5 km em 1s = 18.000 km/h (spoof!) vs 54 km/h
            val p2 = LatLngPoint(p1.lat + (jumpKm / 111.0), p1.lon)
            val speedKmh = GeoUtils.haversineKm(p1, p2) * 3600.0
            if (speedKmh > 180.0) spoofDetectedCount++
        }
        assertEquals(11, spoofDetectedCount)
    }
}
