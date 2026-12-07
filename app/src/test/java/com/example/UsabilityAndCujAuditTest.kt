package com.example

import com.example.data.local.DeliveryOrderEntity
import com.example.domain.algorithms.DispatchMatchingEngine
import com.example.domain.algorithms.GeoUtils
import com.example.domain.algorithms.OfflineRoadRouter
import com.example.domain.algorithms.RegionFormatters
import com.example.domain.algorithms.RouteOptimizer
import com.example.domain.algorithms.TripHistoryAnalytics
import com.example.domain.model.Courier
import com.example.domain.model.CurrencyOption
import com.example.domain.model.DeliveryOrder
import com.example.domain.model.DistanceUnit
import com.example.domain.model.HistoryPeriodFilter
import com.example.domain.model.LatLngPoint
import com.example.domain.model.OrderStatus
import com.example.domain.model.OrderUrgency
import com.example.domain.model.ProofOfDeliveryRecord
import com.example.domain.model.RegionSettings
import com.example.domain.model.RouteObjective
import com.example.domain.model.StopType
import com.example.domain.model.VehicleType
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verificação abrangente de usabilidade e Jornadas Críticas do Usuário (CUJs) em todo o app RotaGrid:
 * - Fluxo completo: Pedido -> Matching/Despacho -> Otimização -> Telemetria/ETA -> Coleta/Entrega POD -> Histórico.
 * - Carga pesada e matching justo por capacidade sem bloqueio.
 * - Detecção de desvio de rota, recálculo e configurações regionais (unidade, moeda, fuso).
 * - Auditoria estrutural de usabilidade e acessibilidade nos arquivos Compose (alvos >= 48dp, WindowInsets,
 *   testTags, contentDescriptions e ausência de botões sem ação).
 */
class UsabilityAndCujAuditTest {

    private fun hub(id: String): OfflineRoadRouter.RoadNode =
        OfflineRoadRouter.nodes.first { it.id == id }

    private fun sampleFleet(): List<Courier> = listOf(
        Courier(
            id = "c_moto",
            name = "Lucas Oliveira",
            vehicleType = VehicleType.MOTO_EXPRESS,
            plateOrCode = "RG-101",
            currentLat = -23.5614,
            currentLon = -46.6559,
            headingDeg = 0.0,
            speedKmh = 36.0,
            currentLoadKg = 4.0,
            rating = 4.9,
            offlineRegionsReady = setOf("centro_paulista", "zona_oeste"),
            activeStopsCount = 0,
            isAvailable = true
        ),
        Courier(
            id = "c_van",
            name = "Mariana Costa",
            vehicleType = VehicleType.VAN_REFRIGERADA,
            plateOrCode = "RG-302",
            currentLat = -23.5505,
            currentLon = -46.6333,
            headingDeg = 0.0,
            speedKmh = 30.0,
            currentLoadKg = 110.0,
            rating = 4.8,
            offlineRegionsReady = setOf("centro_paulista", "zona_sul", "zona_oeste"),
            activeStopsCount = 0,
            isAvailable = true
        )
    )

    private fun resolveProjectRoot(): File {
        val candidates = listOf(File("."), File(".."))
        return candidates.first { File(it, "app/src/main/java/com/example/MainActivity.kt").exists() }
    }

    @Test
    fun `cuj1 end to end order creation dispatch routing completion and trip history`() {
        val fleet = sampleFleet()
        val nowMs = 1_765_100_000_000L

        val pickupHub = hub("paulista")
        val dropoffHub = hub("pinheiros")

        // 1. Novo pedido criado na tela de Pedidos
        val newOrder = DeliveryOrder(
            id = "ord_cuj_1",
            code = "RG-9001",
            clientName = "Farmácia Central",
            pickupLabel = pickupHub.name,
            dropoffLabel = dropoffHub.name,
            pickupLat = pickupHub.lat,
            pickupLon = pickupHub.lon,
            dropoffLat = dropoffHub.lat,
            dropoffLon = dropoffHub.lon,
            weightKg = 8.0,
            urgency = OrderUrgency.EXPRESSO,
            regionId = dropoffHub.regionId,
            payoutBrl = 48.0,
            status = OrderStatus.AGUARDANDO_MATCH
        )

        // 2. Engine de despacho recomenda entregador compatível com capacidade e proximidade
        val ranked = DispatchMatchingEngine.rankCandidatesForOrder(newOrder, fleet)
        val recommended = ranked.firstOrNull { it.isRecommended }
        assertNotNull("Deve existir entregador recomendado", recommended)
        val chosenCourier = recommended!!.courier

        // 3. Despacha o pedido para o entregador escolhido
        val dispatchedOrder = newOrder.copy(
            assignedCourierId = chosenCourier.id,
            status = OrderStatus.DESPACHADO
        )

        // 4. Otimização de rota calcula caminho A* + custo + ETA respeitando Coleta antes da Entrega
        val plan = RouteOptimizer.buildRoutePlan(
            origin = LatLngPoint(chosenCourier.currentLat, chosenCourier.currentLon, chosenCourier.name),
            orders = listOf(dispatchedOrder),
            objective = RouteObjective.MAIS_RAPIDA,
            vehicleType = chosenCourier.vehicleType,
            cachedRegionIds = chosenCourier.offlineRegionsReady,
            use2Opt = true
        )
        assertEquals(2, plan.stops.size)
        assertEquals(StopType.COLETA, plan.stops[0].stopType)
        assertEquals(StopType.ENTREGA, plan.stops[1].stopType)
        assertTrue(plan.totalDistanceKm > 0.0)
        assertTrue(plan.estimatedDeliveryCostBrl > 0.0)

        // 5. Coleta confirmada com POD -> transição para EM_TRANSITO
        val afterPickup = dispatchedOrder.copy(
            pickupCompleted = true,
            status = OrderStatus.EM_TRANSITO
        )
        val pickupPod = ProofOfDeliveryRecord(
            id = "pod_1",
            orderId = afterPickup.id,
            orderCode = afterPickup.code,
            stopType = StopType.COLETA,
            receiverName = "Balcão Paulista",
            photoUri = null,
            signatureStrokeCount = 3,
            timestampMs = nowMs - 180_000L
        )
        assertTrue(pickupPod.hasSignature)

        // 6. Entrega finalizada com métricas reais da rota persistidas no Room Entity & domínio
        val routeSummary = plan.segments.joinToString(" -> ") { seg -> seg.roadSummary }
        val completedOrder = afterPickup.copy(
            dropoffCompleted = true,
            status = OrderStatus.ENTREGUE,
            completedAtMs = nowMs,
            routeSummary = routeSummary,
            routeDistanceKm = plan.totalDistanceKm,
            finalCostBrl = plan.estimatedDeliveryCostBrl
        )

        val roundTripped = DeliveryOrderEntity.fromDomain(completedOrder).toDomain()
        assertEquals(OrderStatus.ENTREGUE, roundTripped.status)
        assertEquals(plan.totalDistanceKm, roundTripped.routeDistanceKm, 0.001)
        assertEquals(plan.estimatedDeliveryCostBrl, roundTripped.finalCostBrl, 0.001)
        assertEquals(routeSummary, roundTripped.routeSummary)
        assertEquals(nowMs, roundTripped.completedAtMs)

        // 7. Histórico de Viagens exibe a entrega, total de distância, custo e série diária
        val history = TripHistoryAnalytics.summarize(
            allOrders = listOf(roundTripped),
            periodFilter = HistoryPeriodFilter.TODAY,
            courierFilterId = chosenCourier.id,
            timeZoneId = RegionSettings().timeZoneId,
            nowMs = nowMs
        )
        assertEquals(1, history.totalTrips)
        assertEquals(plan.totalDistanceKm, history.totalDistanceKm, 0.001)
        assertEquals(plan.estimatedDeliveryCostBrl, history.totalCostBrl, 0.001)
        assertEquals(1, history.dailyTrend.size)
    }

    @Test
    fun `cuj2 heavy cargo avoids moto overload and recommends van cleanly`() {
        val fleet = sampleFleet()
        val pickup = hub("lapa")
        val dropoff = hub("moema")
        val heavyOrder = DeliveryOrder(
            id = "ord_heavy",
            code = "RG-9002",
            clientName = "Atacadão Lapa",
            pickupLabel = pickup.name,
            dropoffLabel = dropoff.name,
            pickupLat = pickup.lat,
            pickupLon = pickup.lon,
            dropoffLat = dropoff.lat,
            dropoffLon = dropoff.lon,
            weightKg = 180.0,
            urgency = OrderUrgency.NORMAL,
            regionId = dropoff.regionId,
            payoutBrl = 135.0
        )
        val candidates = DispatchMatchingEngine.rankCandidatesForOrder(heavyOrder, fleet)
        val recommended = candidates.firstOrNull { it.isRecommended }
        assertNotNull(recommended)
        assertEquals("c_van", recommended!!.courier.id)
        assertFalse(candidates.first { it.courier.id == "c_moto" }.isRecommended)
    }

    @Test
    fun `cuj3 off route detection and regional formatting switch cleanly`() {
        val originNode = hub("se")
        val pickup = hub("paulista")
        val dropoff = hub("paraiso")
        val origin = LatLngPoint(originNode.lat, originNode.lon, originNode.name)
        val order = DeliveryOrder(
            id = "ord_dev",
            code = "RG-9003",
            clientName = "Tech Labs",
            pickupLabel = pickup.name,
            dropoffLabel = dropoff.name,
            pickupLat = pickup.lat,
            pickupLon = pickup.lon,
            dropoffLat = dropoff.lat,
            dropoffLon = dropoff.lon,
            weightKg = 4.0,
            urgency = OrderUrgency.CRITICO,
            regionId = dropoff.regionId,
            payoutBrl = 42.0,
            assignedCourierId = "c_moto",
            status = OrderStatus.DESPACHADO
        )
        val plan = RouteOptimizer.buildRoutePlan(
            origin = origin,
            orders = listOf(order),
            objective = RouteObjective.MAIS_RAPIDA,
            vehicleType = VehicleType.MOTO_EXPRESS,
            cachedRegionIds = setOf("centro_paulista"),
            use2Opt = true
        )
        val deviatedPosition = LatLngPoint(origin.lat + 0.009, origin.lon + 0.009)
        val distanceFromRoute = GeoUtils.minDistanceToPolylineMeters(deviatedPosition, plan.fullPolyline)
        assertTrue("Desvio simulado deve exceder 180m para disparar alerta", distanceFromRoute > 180.0)

        val recalculated = RouteOptimizer.buildRoutePlan(
            origin = deviatedPosition,
            orders = listOf(order),
            objective = RouteObjective.MAIS_RAPIDA,
            vehicleType = VehicleType.MOTO_EXPRESS,
            cachedRegionIds = setOf("centro_paulista"),
            use2Opt = true
        )
        assertTrue(recalculated.fullPolyline.size >= 2)
        assertTrue(recalculated.totalDistanceKm > 0.0)

        val usRegion = RegionSettings(
            distanceUnit = DistanceUnit.MI,
            currency = CurrencyOption.USD,
            timeZoneId = "America/New_York",
            tariffMultiplier = 1.25
        )
        val formattedMiles = RegionFormatters.formatDistance(plan.totalDistanceKm, usRegion)
        val formattedUsd = RegionFormatters.formatCost(plan.estimatedDeliveryCostBrl, usRegion)
        assertTrue(formattedMiles.contains("mi"))
        assertTrue(formattedUsd.contains("$"))
    }

    @Test
    fun `usability audit navigation ui touch targets accessibility and insets across screens`() {
        val root = resolveProjectRoot()
        val mainActivity = File(root, "app/src/main/java/com/example/MainActivity.kt").readText()
        assertTrue("MainActivity deve ativar enableEdgeToEdge()", mainActivity.contains("enableEdgeToEdge()"))
        assertTrue("MainActivity deve configurar rota HISTORY", mainActivity.contains("HISTORY(\"history\", \"Histórico\""))
        assertTrue("MainActivity deve suportar tablet NavigationRail", mainActivity.contains("NavigationRail"))
        assertTrue("MainActivity deve ter badge na aba de Pedidos", mainActivity.contains("BadgedBox"))
        assertTrue(
            "MainActivity deve iniciar direto no modo local de testes sem bloquear pelo login Google",
            mainActivity.contains("local_test_session") &&
                mainActivity.contains("onContinueWithoutLogin") &&
                !mainActivity.contains("if (user == null)")
        )

        val viewModelText = File(root, "app/src/main/java/com/example/ui/LogisticsViewModel.kt").readText()
        assertTrue(
            "LogisticsViewModel deve manter Firestore opcional com fallback local sem erros de permissão",
            viewModelText.contains("private val currentUserId: String? = null") &&
                viewModelText.contains("localOpsMessagesFlow") &&
                viewModelText.contains("val uid = currentUserId ?: return")
        )

        val chatSheetText = File(root, "app/src/main/java/com/example/ui/components/OperationalChatSheet.kt").readText()
        assertTrue(
            "OperationalChatSheet deve oferecer conexão Google opcional quando estiver em modo de teste local",
            chatSheetText.contains("cloud_sign_in_button") &&
                chatSheetText.contains("Conectar Google")
        )

        val screensDir = File(root, "app/src/main/java/com/example/ui/screens")
        val componentsDir = File(root, "app/src/main/java/com/example/ui/components")
        val allUiFiles = (screensDir.listFiles()?.toList().orEmpty() + componentsDir.listFiles()?.toList().orEmpty())
            .filter { file -> file.extension == "kt" }

        assertTrue("Deve haver pelo menos 8 arquivos de tela/componente", allUiFiles.size >= 8)

        allUiFiles.forEach { file ->
            val text = file.readText()
            assertFalse(
                "${file.name} não deve conter onClick = {} vazio",
                text.contains("onClick = {}")
            )
            assertFalse(
                "${file.name} não deve limitar alvos de toque abaixo de 48.dp",
                text.contains("minHeight = 44.dp") || text.contains("minHeight = 40.dp")
            )
        }

        val dispatchText = File(screensDir, "DispatchBrokerageScreen.kt").readText()
        assertTrue(
            "Scaffold aninhado em DispatchBrokerageScreen deve zerar WindowInsets",
            dispatchText.contains("contentWindowInsets = WindowInsets(0, 0, 0, 0)")
        )
        assertTrue(
            "Campo de peso em DispatchBrokerageScreen deve usar teclado decimal",
            dispatchText.contains("KeyboardType.Decimal")
        )

        val historyText = File(screensDir, "TripHistoryScreen.kt").readText()
        assertTrue(
            "TripHistoryScreen deve fornecer estado vazio com testTag e ação para limpar filtros",
            historyText.contains("trip_history_empty_state") &&
                historyText.contains("trip_history_clear_filters_button") &&
                historyText.contains("TripDashboardSummarySection")
        )
        val dashboardChartsText = File(componentsDir, "TripDashboardCharts.kt").readText()
        assertTrue(
            "TripDashboardCharts deve exibir gráficos acessíveis de taxa de sucesso e tempo médio",
            dashboardChartsText.contains("trip_history_dashboard_summary") &&
                dashboardChartsText.contains("success_rate_rechart") &&
                dashboardChartsText.contains("avg_delivery_time_rechart") &&
                dashboardChartsText.contains("avg_delivery_time_tooltip") &&
                dashboardChartsText.contains("contentDescription =")
        )

        val mapText = File(screensDir, "MapTrackingScreen.kt").readText()
        assertTrue(
            "MapTrackingScreen deve conter overlay com barra de progresso, custo estimado e testTags",
            mapText.contains("delivery_bottom_overlay") &&
                mapText.contains("delivery_journey_progress_bar") &&
                mapText.contains("delivery_estimated_cost_value") &&
                mapText.contains("recalculate_route_button")
        )
    }
}
