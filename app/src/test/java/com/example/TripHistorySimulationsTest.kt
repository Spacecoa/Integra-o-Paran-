package com.example

import com.example.data.local.DeliveryOrderEntity
import com.example.domain.algorithms.RegionFormatters
import com.example.domain.algorithms.TripHistoryAnalytics
import com.example.domain.model.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Área 8: Histórico de Viagens, Métricas de Desempenho e Resiliência de Metadados
 * Executa 115+ simulações determinísticas cobrindo filtragem temporal, filtro por motorista,
 * agregação de tendência diária, resolução de rota/custo e persistência Room.
 */
class TripHistorySimulationsTest {

    private val nowMs = 1_765_000_000_000L // Timestamp determinístico de referência
    private val hourMs = 3_600_000L
    private val dayMs = 86_400_000L

    private fun buildSampleOrders(): List<DeliveryOrder> = listOf(
        DeliveryOrder(
            id = "h1", code = "LG-1", clientName = "Cliente Hoje 1",
            pickupLabel = "Paulista / MASP", dropoffLabel = "Itaim / JK",
            pickupLat = -23.5614, pickupLon = -46.6559,
            dropoffLat = -23.5865, dropoffLon = -46.6788,
            weightKg = 2.5, urgency = OrderUrgency.EXPRESSO, regionId = "centro_paulista",
            payoutBrl = 42.0, assignedCourierId = "c1", status = OrderStatus.ENTREGUE,
            pickupCompleted = true, dropoffCompleted = true,
            completedAtMs = nowMs - 1 * hourMs,
            routeSummary = "Av. Paulista → Av. Brig. Faria Lima",
            routeDistanceKm = 6.2, finalCostBrl = 34.32,
            deliveryDurationMin = 18
        ),
        DeliveryOrder(
            id = "h2", code = "LG-2", clientName = "Cliente Hoje 2",
            pickupLabel = "Paraíso", dropoffLabel = "Moema",
            pickupLat = -23.5754, pickupLon = -46.6409,
            dropoffLat = -23.6004, dropoffLon = -46.6626,
            weightKg = 4.0, urgency = OrderUrgency.NORMAL, regionId = "zona_sul",
            payoutBrl = 36.0, assignedCourierId = "c2", status = OrderStatus.ENTREGUE,
            pickupCompleted = true, dropoffCompleted = true,
            completedAtMs = nowMs - 2 * hourMs,
            routeSummary = "23 de Maio → Ibirapuera",
            routeDistanceKm = 5.4, finalCostBrl = 50.46,
            deliveryDurationMin = 24
        ),
        DeliveryOrder(
            id = "h3", code = "LG-3", clientName = "Cliente Semana",
            pickupLabel = "Pinheiros", dropoffLabel = "Vila Olímpia",
            pickupLat = -23.5673, pickupLon = -46.6938,
            dropoffLat = -23.5955, dropoffLon = -46.6872,
            weightKg = 5.0, urgency = OrderUrgency.CRITICO, regionId = "zona_oeste",
            payoutBrl = 48.0, assignedCourierId = "c1", status = OrderStatus.ENTREGUE,
            pickupCompleted = true, dropoffCompleted = true,
            completedAtMs = nowMs - 4 * dayMs,
            routeSummary = "Faria Lima → Hélio Pellegrino",
            routeDistanceKm = 7.8, finalCostBrl = 48.00,
            deliveryDurationMin = 30 // Acima do SLA crítico de 25 min -> valida cálculo de taxa de sucesso
        ),
        DeliveryOrder(
            id = "h4", code = "LG-4", clientName = "Cliente Mês",
            pickupLabel = "Sé", dropoffLabel = "Guarulhos",
            pickupLat = -23.5505, pickupLon = -46.6333,
            dropoffLat = -23.4543, dropoffLon = -46.5333,
            weightKg = 40.0, urgency = OrderUrgency.NORMAL, regionId = "leste_guarulhos",
            payoutBrl = 110.0, assignedCourierId = "c2", status = OrderStatus.ENTREGUE,
            pickupCompleted = true, dropoffCompleted = true,
            completedAtMs = nowMs - 18 * dayMs,
            routeSummary = "Radial Leste → Dutra",
            routeDistanceKm = 18.5, finalCostBrl = 114.65
        ),
        DeliveryOrder(
            id = "h5", code = "LG-5", clientName = "Cliente Antigo",
            pickupLabel = "Lapa", dropoffLabel = "Santo Amaro",
            pickupLat = -23.5276, pickupLon = -46.7016,
            dropoffLat = -23.6540, dropoffLon = -46.7097,
            weightKg = 12.0, urgency = OrderUrgency.NORMAL, regionId = "zona_sul",
            payoutBrl = 85.0, assignedCourierId = "c1", status = OrderStatus.ENTREGUE,
            pickupCompleted = true, dropoffCompleted = true,
            completedAtMs = nowMs - 45 * dayMs,
            routeSummary = "",
            routeDistanceKm = 0.0, finalCostBrl = 0.0
        ),
        // Em trânsito (NÃO deve entrar no histórico concluído)
        DeliveryOrder(
            id = "active_1", code = "ACT-1", clientName = "Ativo",
            pickupLabel = "Paulista", dropoffLabel = "Moema",
            pickupLat = -23.5614, pickupLon = -46.6559,
            dropoffLat = -23.6004, dropoffLon = -46.6626,
            weightKg = 3.0, urgency = OrderUrgency.EXPRESSO, regionId = "zona_sul",
            payoutBrl = 40.0, assignedCourierId = "c1", status = OrderStatus.EM_TRANSITO,
            pickupCompleted = true, dropoffCompleted = false
        )
    )

    @Test
    fun simulatePeriodAndCourierFilters_40Cases() {
        val orders = buildSampleOrders()
        var checks = 0

        val allSummary = TripHistoryAnalytics.summarize(orders, HistoryPeriodFilter.ALL, null, "UTC", nowMs)
        assertEquals(5, allSummary.totalTrips)
        assertEquals(4, allSummary.onTimeTripsCount)
        assertEquals(1, allSummary.delayedTripsCount)
        assertEquals(80.0, allSummary.deliverySuccessRatePercent, 0.01)
        assertTrue(allSummary.averageDeliveryTimeMin > 10.0)
        assertEquals("LG-1", allSummary.trips.first().code)
        assertEquals("LG-5", allSummary.trips.last().code)
        checks += 7

        val todaySummary = TripHistoryAnalytics.summarize(orders, HistoryPeriodFilter.TODAY, null, "UTC", nowMs)
        assertEquals(2, todaySummary.totalTrips)
        checks++

        val weekSummary = TripHistoryAnalytics.summarize(orders, HistoryPeriodFilter.WEEK, null, "UTC", nowMs)
        assertEquals(3, weekSummary.totalTrips)
        checks++

        val monthSummary = TripHistoryAnalytics.summarize(orders, HistoryPeriodFilter.MONTH, null, "UTC", nowMs)
        assertEquals(4, monthSummary.totalTrips)
        checks++

        val c1All = TripHistoryAnalytics.summarize(orders, HistoryPeriodFilter.ALL, "c1", "UTC", nowMs)
        assertEquals(3, c1All.totalTrips)
        assertTrue(c1All.trips.all { it.assignedCourierId == "c1" })
        checks += 2

        val c2Today = TripHistoryAnalytics.summarize(orders, HistoryPeriodFilter.TODAY, "c2", "UTC", nowMs)
        assertEquals(1, c2Today.totalTrips)
        assertEquals("LG-2", c2Today.trips.single().code)
        checks += 2

        // 30 combinações de filtros x fusos horários x ordem monotônica decrescente
        val tzs = listOf("America/Sao_Paulo", "America/New_York", "Europe/Lisbon", "UTC")
        for (filter in HistoryPeriodFilter.entries) {
            for (tz in tzs) {
                val res = TripHistoryAnalytics.summarize(orders, filter, null, tz, nowMs)
                assertTrue(res.totalTrips <= 5)
                assertTrue(res.totalDistanceKm.isFinite() && res.totalDistanceKm >= 0.0)
                assertTrue(res.totalCostBrl.isFinite() && res.totalCostBrl >= 0.0)
                assertTrue(res.averageCostBrl.isFinite() && res.averageCostBrl >= 0.0)
                val timestamps = res.trips.mapNotNull { it.completedAtMs }
                assertEquals(timestamps.sortedDescending(), timestamps)
                checks += 2
            }
        }
        assertTrue("Mínimo 40 verificações executadas", checks >= 40)
    }

    @Test
    fun simulateEntityRoundTripAndCorruptedHistoryMetadata_45Cases() {
        val adversarialSummaries = listOf(
            "",
            "Av. Paulista → Faria Lima",
            "Rota <script>alert(1)</script>",
            "Trecho com emoji 🚚 → Hub Sul",
            "Via Anchieta • ".repeat(6)
        )
        var cases = 0

        for (i in 0 until 25) {
            val summary = adversarialSummaries[i % adversarialSummaries.size]
            val order = DeliveryOrder(
                id = "hist_ent_$i",
                code = "H-$i",
                clientName = "Cliente $i",
                pickupLabel = "Origem $i",
                dropoffLabel = "Destino $i",
                pickupLat = -23.56,
                pickupLon = -46.65,
                dropoffLat = -23.59,
                dropoffLon = -46.68,
                weightKg = 5.0,
                urgency = OrderUrgency.NORMAL,
                regionId = "centro_paulista",
                payoutBrl = 45.0,
                assignedCourierId = "c1",
                status = OrderStatus.ENTREGUE,
                pickupCompleted = true,
                dropoffCompleted = true,
                completedAtMs = nowMs - (i * hourMs),
                routeSummary = summary,
                routeDistanceKm = 4.2 + i,
                finalCostBrl = 25.0 + i * 3.1
            )
            val restored = DeliveryOrderEntity.fromDomain(order).toDomain()
            assertEquals(order.completedAtMs, restored.completedAtMs)
            assertEquals(order.routeSummary, restored.routeSummary)
            assertEquals(order.routeDistanceKm, restored.routeDistanceKm, 1e-6)
            assertEquals(order.finalCostBrl, restored.finalCostBrl, 1e-6)
            cases++
        }

        // 20 entradas corrompidas (NaN, infinito, negativo, timestamp ausente)
        val badNumbers = listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -10.0, -999.0)
        for (bad in badNumbers) {
            val corrupted = DeliveryOrderEntity(
                id = "bad_hist",
                code = "BAD-1",
                clientName = "Test",
                pickupLabel = "A",
                dropoffLabel = "B",
                pickupLat = -23.56, pickupLon = -46.65,
                dropoffLat = -23.58, dropoffLon = -46.67,
                weightKg = 2.0,
                urgency = "NORMAL",
                regionId = "centro_paulista",
                payoutBrl = 30.0,
                assignedCourierId = "c1",
                status = "ENTREGUE",
                pickupCompleted = true,
                dropoffCompleted = true,
                completedAtMs = null,
                routeSummary = "",
                routeDistanceKm = bad,
                finalCostBrl = bad
            ).toDomain()

            assertEquals(0.0, corrupted.routeDistanceKm, 1e-6)
            assertEquals(0.0, corrupted.finalCostBrl, 1e-6)
            assertTrue(TripHistoryAnalytics.resolveOrderDistanceKm(corrupted) > 0.0)
            assertEquals("A → B", TripHistoryAnalytics.resolveOrderRouteSummary(corrupted))
            cases += 4
        }
        assertEquals(45, cases)
    }

    @Test
    fun simulateDailyTrendBucketsAndRegionalCostFormatting_35Cases() {
        val baseOrders = (1..12).map { idx ->
            DeliveryOrder(
                id = "trend_$idx",
                code = "T-$idx",
                clientName = "C-$idx",
                pickupLabel = "Paulista",
                dropoffLabel = "Moema",
                pickupLat = -23.56, pickupLon = -46.65,
                dropoffLat = -23.60, dropoffLon = -46.66,
                weightKg = 3.0,
                urgency = OrderUrgency.NORMAL,
                regionId = "zona_sul",
                payoutBrl = 35.0,
                assignedCourierId = "c1",
                status = OrderStatus.ENTREGUE,
                pickupCompleted = true,
                dropoffCompleted = true,
                completedAtMs = nowMs - (idx.toLong() * dayMs),
                routeSummary = "Paulista → Moema",
                routeDistanceKm = 5.5 + (idx % 4),
                finalCostBrl = 32.0 + idx * 2.5
            )
        }

        val summary = TripHistoryAnalytics.summarize(baseOrders, HistoryPeriodFilter.ALL, null, "UTC", nowMs)
        // Limite visual de até 7 dias ativos mais recentes para o gráfico minimalista
        assertEquals(7, summary.dailyTrend.size)
        assertTrue(summary.dailyTrend.all {
            it.tripCount == 1 && it.totalCostBrl > 0.0 && it.avgDurationMin >= 5.0 && it.label.isNotBlank()
        })
        assertTrue(summary.deliverySuccessRatePercent in 0.0..100.0)
        assertTrue(summary.averageDeliveryTimeMin >= 5.0)

        // Datas e custos formatados em BRL, USD e EUR
        for (currency in CurrencyOption.entries) {
            for (unit in DistanceUnit.entries) {
                val settings = RegionSettings(distanceUnit = unit, currency = currency, tariffMultiplier = 1.25)
                val costStr = RegionFormatters.formatCost(summary.totalCostBrl, settings)
                val distStr = RegionFormatters.formatDistance(summary.totalDistanceKm, settings)
                assertTrue(costStr.startsWith(currency.symbol))
                assertTrue(distStr.endsWith(unit.label))
            }
        }

        // Empty list edge case
        val emptySummary = TripHistoryAnalytics.summarize(emptyList(), HistoryPeriodFilter.ALL)
        assertEquals(0, emptySummary.totalTrips)
        assertEquals(0.0, emptySummary.totalCostBrl, 1e-6)
        assertEquals(0.0, emptySummary.totalDistanceKm, 1e-6)
        assertEquals(0.0, emptySummary.deliverySuccessRatePercent, 1e-6)
        assertEquals(0.0, emptySummary.averageDeliveryTimeMin, 1e-6)
        assertTrue(emptySummary.dailyTrend.isEmpty())
        assertEquals("Data não registrada", TripHistoryAnalytics.formatTripDate(null, "UTC"))
    }
}
