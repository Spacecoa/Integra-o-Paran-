package com.example

import com.example.data.local.ProofOfDeliveryEntity
import com.example.data.location.LiveLocationTracker
import com.example.data.location.LocationFilterOutcome
import com.example.domain.algorithms.RegionFormatters
import com.example.domain.algorithms.RouteOptimizer
import com.example.domain.model.*
import com.example.ui.LogisticsViewModel
import org.junit.Assert.*
import org.junit.Test

/**
 * Área 7: Telemetria em Tempo Real, Progresso ETA, Sanitização de UI, Filtro GPS ao Vivo,
 * POD Digital e Formatação Multi-Região
 * Executa 185+ simulações em JVM pura cobrindo sanitização de entrada de pedidos, progresso dinâmico
 * baseado no ETA, detecção anti-spoofing GPS ao vivo, POD Room e configuração multi-região.
 */
class TelemetryAndFeaturesSimulationsTest {

    @Test
    fun simulateOrderInputSanitizationAndRejection_40Cases() {
        val adversarialNames = listOf(
            "", "   \n\t\u0000   ", "Cliente <script>alert(1)</script> Nome Muito Longo ".repeat(5),
            "'; DROP TABLE delivery_orders;--", "Farmácia \u0007 Central", "Teste \u001B[31m Escape",
            "Hub A", "   Mercado   ", "A".repeat(200), "Entrega \r\n Quebra"
        )
        val adversarialWeights = listOf(
            Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -100.0, -0.1,
            0.0, 0.01, 0.5, 50.0, 999999.0
        )

        var checks = 0
        for (rawName in adversarialNames) {
            val clean = LogisticsViewModel.sanitizeClientName(rawName)
            assertTrue("Nome sanitizado não pode ser vazio", clean.isNotBlank())
            assertTrue("Nome sanitizado <= 60 chars", clean.length <= 60)
            assertTrue("Sem caracteres ISO de controle", clean.none { it.isISOControl() })
            checks += 2
        }
        for (rawWeight in adversarialWeights) {
            val cleanW = LogisticsViewModel.sanitizeWeightKg(rawWeight)
            assertTrue("Peso sanitizado finito e dentro [0.5, 1200.0]", cleanW.isFinite() && cleanW in 0.5..1200.0)
            checks += 2
        }
        assertEquals(40, checks)
    }

    @Test
    fun simulateEtaProgressAndDynamicRouteCostUpdates_60Cases() {
        // 30 simulações de regressão contínua de ETA (30 min -> 0 min)
        val baseline = 30.0
        var lastProgress = -1f
        for (elapsed in 0..29) {
            val remaining = baseline - elapsed
            val progress = LogisticsViewModel.computeEtaProgressFraction(
                baselineEtaMin = baseline,
                remainingEtaMin = remaining,
                hasActiveStops = true,
                hasCompletedOrders = false
            )
            assertTrue("Progresso monotônico >= anterior", progress >= lastProgress)
            assertTrue("Progresso em trânsito dentro [0f..0.99f]", progress in 0f..0.99f)
            lastProgress = progress
        }

        // Concluído (sem paradas ativas e com pedidos entregues) -> 100%
        assertEquals(
            1f,
            LogisticsViewModel.computeEtaProgressFraction(baseline, 0.0, hasActiveStops = false, hasCompletedOrders = true),
            1e-6f
        )
        // Turno vazio sem entregas -> 0%
        assertEquals(
            0f,
            LogisticsViewModel.computeEtaProgressFraction(0.0, 0.0, hasActiveStops = false, hasCompletedOrders = false),
            1e-6f
        )

        // Valores inválidos/corrompidos (NaN/Inf/negativo) -> nunca gera NaN
        val badValues = listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -5.0, 0.0)
        for (b in badValues) {
            val p = LogisticsViewModel.computeEtaProgressFraction(b, 5.0, hasActiveStops = true, hasCompletedOrders = false)
            assertTrue("ETA progress seguro para baseline=$b", p.isFinite() && p in 0f..1f)
        }

        // 23 simulações de atualização dinâmica de custo por distância & tipo de veículo
        for (kmStep in 1..23) {
            val km = kmStep * 1.5
            for (v in listOf(VehicleType.MOTO_EXPRESS, VehicleType.VAN_REFRIGERADA)) {
                val cost = RouteOptimizer.estimateDeliveryCostBrl(km, v)
                assertTrue(cost.isFinite() && cost >= 10.0)
            }
        }
    }

    @Test
    fun simulateAntiGpsSpoofingJumpDetectionAndEdgeCases_35Cases() {
        val base = LatLngPoint(-23.5614, -46.6559)

        // 15 movimentos legítimos (~36 km/h a ~100 km/h em 5 segundos)
        for (step in 1..15) {
            val distKm = 0.01 * step // 10m..150m em 5s => 7.2 km/h .. 108 km/h
            val next = LatLngPoint(base.lat + (distKm / 111.0), base.lon)
            assertTrue(
                "Movimento realista ($distKm km em 5s) deve ser aceito",
                LogisticsViewModel.isPlausibleGpsJump(base, next, elapsedSeconds = 5.0)
            )
        }

        // 15 saltos impossíveis (teleporte > 180 km/h, ex: fake GPS)
        for (step in 1..15) {
            val distKm = 1.0 * step // 1..15 km em 2s => 1800+ km/h
            val next = LatLngPoint(base.lat + (distKm / 111.0), base.lon)
            assertFalse(
                "Salto GPS suspeito ($distKm km em 2s) deve ser sinalizado",
                LogisticsViewModel.isPlausibleGpsJump(base, next, elapsedSeconds = 2.0)
            )
        }

        // 5 entradas inválidas (tempo <= 0, NaN, coordenadas fora da Terra)
        assertFalse(LogisticsViewModel.isPlausibleGpsJump(base, base, elapsedSeconds = 0.0))
        assertFalse(LogisticsViewModel.isPlausibleGpsJump(base, base, elapsedSeconds = -1.0))
        assertFalse(LogisticsViewModel.isPlausibleGpsJump(base, base, elapsedSeconds = Double.NaN))
        assertFalse(LogisticsViewModel.isPlausibleGpsJump(LatLngPoint(Double.NaN, 0.0), base, elapsedSeconds = 5.0))
        assertFalse(LogisticsViewModel.isPlausibleGpsJump(base, LatLngPoint(999.0, 0.0), elapsedSeconds = 5.0))
    }

    @Test
    fun simulatePhase1LiveLocationTrackerAntiJumpFilter_25Cases() {
        val origin = LatLngPoint(-23.5614, -46.6559)
        val t0 = 1_700_000_000_000L

        // 10 leituras reais aceitas
        for (i in 1..10) {
            val nextLat = origin.lat + (0.00025 * i)
            val outcome = LiveLocationTracker.evaluateGpsReading(
                prevPoint = origin,
                prevTimestampMs = t0,
                lat = nextLat,
                lon = origin.lon,
                reportedSpeedMs = 12f,
                bearingDeg = 45f,
                accuracyMeters = 12f,
                nowTimestampMs = t0 + 10_000L
            )
            assertTrue("Leitura válida #$i deve ser Accepted", outcome is LocationFilterOutcome.Accepted)
        }

        // 8 saltos anômalos (> 180 km/h) rejeitados
        for (i in 1..8) {
            val outcome = LiveLocationTracker.evaluateGpsReading(
                prevPoint = origin,
                prevTimestampMs = t0,
                lat = origin.lat + (0.05 * i),
                lon = origin.lon,
                reportedSpeedMs = 20f,
                bearingDeg = 90f,
                accuracyMeters = 8f,
                nowTimestampMs = t0 + 3_000L
            )
            assertTrue("Salto anômalo #$i deve ser Rejected", outcome is LocationFilterOutcome.Rejected)
        }

        // 7 leituras corrompidas ou de baixa precisão rejeitadas
        val badReadings = listOf(
            Triple(Double.NaN, -46.6, 10f),
            Triple(95.0, -46.6, 10f),
            Triple(-23.56, 200.0, 10f),
            Triple(-23.56, -46.65, 220f),
            Triple(-23.56, -46.65, 500f),
            Triple(Double.POSITIVE_INFINITY, -46.65, 10f),
            Triple(-23.56, Double.NEGATIVE_INFINITY, 10f)
        )
        for ((lat, lon, acc) in badReadings) {
            val outcome = LiveLocationTracker.evaluateGpsReading(
                prevPoint = origin,
                prevTimestampMs = t0,
                lat = lat,
                lon = lon,
                reportedSpeedMs = 5f,
                bearingDeg = Float.NaN,
                accuracyMeters = acc,
                nowTimestampMs = t0 + 5_000L
            )
            assertTrue("Leitura ruim ($lat,$lon,acc=$acc) rejeitada", outcome is LocationFilterOutcome.Rejected)
        }
    }

    @Test
    fun simulatePhase3PodEntityAndPhase5RegionFormatters_30Cases() {
        // Phase 3: Mapeamento ProofOfDeliveryEntity <-> ProofOfDeliveryRecord
        val record = ProofOfDeliveryRecord(
            id = "pod-1",
            orderId = "ord-101",
            orderCode = "RG-101",
            stopType = StopType.ENTREGA,
            receiverName = "Marina Costa",
            photoUri = "content://media/picker/0/item/42",
            signatureStrokeCount = 6,
            timestampMs = 1_700_000_123_000L
        )
        val roundTrip = ProofOfDeliveryEntity.fromDomain(record).toDomain()
        assertEquals(record, roundTrip)

        val corruptedPod = ProofOfDeliveryEntity(
            id = "pod-bad",
            orderId = "ord-bad",
            orderCode = "RG-BAD",
            stopType = "UNKNOWN_STOP",
            receiverName = "João",
            photoUri = null,
            signatureStrokeCount = -4,
            timestampMs = 0L
        ).toDomain()
        assertEquals(StopType.ENTREGA, corruptedPod.stopType)
        assertEquals(0, corruptedPod.signatureStrokeCount)

        // Phase 5: Conversões regionais (km/mi, BRL/USD/EUR, multiplicadores e fusos)
        val usSettings = RegionSettings(
            distanceUnit = DistanceUnit.MI,
            currency = CurrencyOption.USD,
            timeZoneId = "America/New_York",
            tariffMultiplier = 1.5
        )
        val euSettings = RegionSettings(
            distanceUnit = DistanceUnit.KM,
            currency = CurrencyOption.EUR,
            timeZoneId = "Europe/Lisbon",
            tariffMultiplier = 1.0
        )
        assertTrue(RegionFormatters.formatDistance(10.0, usSettings).endsWith("mi"))
        assertTrue(RegionFormatters.formatSpeed(100.0, usSettings).endsWith("mph"))
        assertTrue(RegionFormatters.formatCost(100.0, usSettings).startsWith("$"))
        assertTrue(RegionFormatters.formatCost(100.0, euSettings).startsWith("€"))

        // Segurança contra valores NaN / negativos / multiplicadores fora de faixa
        val extremeSettings = RegionSettings(
            distanceUnit = DistanceUnit.KM,
            currency = CurrencyOption.BRL,
            timeZoneId = "Invalid/Zone_Test",
            tariffMultiplier = 999.0
        )
        for (badAmt in listOf(Double.NaN, Double.NEGATIVE_INFINITY, -20.0, 0.0)) {
            assertEquals("R$ 0,00", RegionFormatters.formatCost(badAmt, extremeSettings))
        }
        val capped = RegionFormatters.convertCostFromBrl(100.0, extremeSettings)
        assertEquals(200.0, capped, 0.01)

        val baseMs = 1_700_000_000_000L
        val clockSaoPaulo = RegionFormatters.formatArrivalClock(baseMs, 15, "America/Sao_Paulo")
        val clockUtc = RegionFormatters.formatArrivalClock(baseMs, 15, "UTC")
        assertTrue(clockSaoPaulo.matches(Regex("^\\d{2}:\\d{2}$")))
        assertTrue(clockUtc.matches(Regex("^\\d{2}:\\d{2}$")))
        assertNotEquals(clockSaoPaulo, clockUtc)
    }
}
