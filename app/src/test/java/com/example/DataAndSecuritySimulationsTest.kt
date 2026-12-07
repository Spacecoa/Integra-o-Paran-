package com.example

import com.example.data.local.CourierEntity
import com.example.data.local.DeliveryOrderEntity
import com.example.data.local.OfflineRegionEntity
import com.example.domain.model.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Área 6: Persistência Local Room, Entidades e Integridade de Dados (Data Layer & Security)
 * Executa 130+ simulações em JVM pura cobrindo mapeamento bidirecional Entity<->Domain,
 * proteção contra corrupção/enums inválidos e preservação segura de strings adversariais.
 */
class DataAndSecuritySimulationsTest {

    @Test
    fun simulateAdversarialStringsPreservationRoundTrip_50Cases() {
        val adversarialStrings = listOf(
            "'; DROP TABLE delivery_orders; --",
            "\" OR 1=1 --",
            "Robert'); DELETE FROM couriers WHERE '1'='1",
            "<script>alert('xss')</script>",
            "<img src=x onerror=alert(1)>",
            "../../../etc/passwd",
            "Cliente \u0000\u0007 Controle",
            "🔥🚀 Entrega Emoji Extremamente Longa ".repeat(10),
            "SELECT * FROM sqlite_master;",
            "UNION SELECT password FROM users--"
        )

        repeat(50) { idx ->
            val payload = adversarialStrings[idx % adversarialStrings.size]
            val order = DeliveryOrder(
                id = "sqli_$idx",
                code = "SEC-$idx",
                clientName = payload,
                pickupLabel = payload,
                dropoffLabel = "Destino $idx",
                pickupLat = -23.56,
                pickupLon = -46.65,
                dropoffLat = -23.59,
                dropoffLon = -46.68,
                weightKg = 3.5 + (idx % 10),
                urgency = OrderUrgency.entries[idx % OrderUrgency.entries.size],
                regionId = "centro_paulista",
                payoutBrl = 42.0 + idx
            )
            val entity = DeliveryOrderEntity.fromDomain(order)
            val roundTrip = entity.toDomain()
            assertEquals("Round-trip preserva id", order.id, roundTrip.id)
            assertEquals("Round-trip preserva clientName intacto", order.clientName, roundTrip.clientName)
            assertEquals("Round-trip preserva urgency", order.urgency, roundTrip.urgency)
            assertEquals("Round-trip preserva status", order.status, roundTrip.status)
        }
    }

    @Test
    fun simulateCorruptedEnumResilienceAndCourierMapping_40Cases() {
        val corruptedEnumNames = listOf("", "UNKNOWN", "SUPER_FAST", "null", "'; DROP", "12345", "cancelled_v1", "moto_v2", "INVALID", "NONE")
        var cases = 0

        for ((idx, badEnum) in corruptedEnumNames.withIndex()) {
            val corruptedOrderEntity = DeliveryOrderEntity(
                id = "bad_ord_$idx",
                code = "B-$idx",
                clientName = "Test",
                pickupLabel = "P",
                dropoffLabel = "D",
                pickupLat = -23.56, pickupLon = -46.65,
                dropoffLat = -23.58, dropoffLon = -46.67,
                weightKg = 1.0,
                urgency = badEnum,
                regionId = "centro_paulista",
                payoutBrl = 25.0,
                assignedCourierId = null,
                status = badEnum,
                pickupCompleted = false,
                dropoffCompleted = false
            )
            val domainOrder = corruptedOrderEntity.toDomain()
            assertEquals("Fallback seguro para NORMAL", OrderUrgency.NORMAL, domainOrder.urgency)
            assertEquals("Fallback seguro para AGUARDANDO_MATCH", OrderStatus.AGUARDANDO_MATCH, domainOrder.status)

            val corruptedCourierEntity = CourierEntity(
                id = "bad_cour_$idx",
                name = "Courier $idx",
                vehicleType = badEnum,
                plateOrCode = "X",
                currentLat = -23.56, currentLon = -46.65,
                headingDeg = 0.0, speedKmh = 30.0, currentLoadKg = 0.0,
                rating = 4.5,
                offlineRegionsCsv = ",,, ,",
                activeStopsCount = 0,
                isAvailable = true
            )
            val domainCourier = corruptedCourierEntity.toDomain()
            assertEquals("Fallback seguro para MOTO_EXPRESS", VehicleType.MOTO_EXPRESS, domainCourier.vehicleType)
            assertTrue("CSV vazio/corrompido gera Set vazio", domainCourier.offlineRegionsReady.isEmpty())
            cases += 4
        }
        assertEquals(40, cases)
    }

    @Test
    fun simulateCourierCsvAndOfflineRegionEntityMapping_40Cases() {
        var count = 0
        repeat(20) { idx ->
            val regions = if (idx % 3 == 0) emptySet() else setOf("centro_paulista", "zona_sul", "abc_anchieta")
            val courier = Courier(
                id = "c_$idx",
                name = "Motorista $idx",
                vehicleType = VehicleType.entries[idx % VehicleType.entries.size],
                plateOrCode = "RG-$idx",
                currentLat = -23.56,
                currentLon = -46.65,
                headingDeg = (idx * 18.0) % 360.0,
                speedKmh = 35.0,
                currentLoadKg = 10.0,
                rating = 4.9,
                offlineRegionsReady = regions
            )
            val restored = CourierEntity.fromDomain(courier).toDomain()
            assertEquals(courier.offlineRegionsReady, restored.offlineRegionsReady)
            assertEquals(courier.vehicleType, restored.vehicleType)
            count++

            val region = OfflineMapRegion(
                id = "reg_$idx", name = "Region $idx", description = "Desc $idx",
                minLat = -23.6, maxLat = -23.5, minLon = -46.7, maxLon = -46.6,
                zoomMin = 12, zoomMax = 14, estimatedTiles = 20, estimatedSizeMb = 0.5,
                cachedTiles = if (idx % 2 == 0) 20 else 0,
                cachedSizeMb = if (idx % 2 == 0) 0.5 else 0.0,
                graphNodesCount = 4,
                isDownloaded = idx % 2 == 0
            )
            val restoredRegion = OfflineRegionEntity.fromDomain(region).toDomain()
            assertEquals(region.isDownloaded, restoredRegion.isDownloaded)
            assertEquals(region.cachedTiles, restoredRegion.cachedTiles)
            count++
        }
        assertEquals(40, count)
    }
}
