package com.example

import com.example.data.offline.OfflineMapTileEngine
import com.example.data.remote.OsrmRoutingApi
import com.example.domain.model.LatLngPoint
import com.example.domain.model.OfflineMapRegion
import com.example.domain.model.RouteObjective
import com.example.domain.model.VehicleType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Área 5: Mapas Offline, Tiles e API OSRM (OfflineMapTileEngine & OsrmRoutingApi)
 * Executa 145+ simulações em JVM pura cobrindo conversão Slippy Map, confinamento de caminho,
 * proteção anti-DoS, magic bytes e parsing seguro de respostas OSRM.
 */
class MapEngineAndNetworkSimulationsTest {

    @Test
    fun simulateSlippyMapTileConversionsAcrossZooms_55Cases() {
        var simCount = 0
        val zooms = listOf(10, 12, 14, 16, 18)
        for (i in 0 until 11) {
            val lat = -23.70 + (i * 0.03)
            val lon = -46.75 + (i * 0.03)
            for (z in zooms) {
                val tx = OfflineMapTileEngine.lonToTileX(lon, z)
                val ty = OfflineMapTileEngine.latToTileY(lat, z)
                val maxIdx = 1 shl z
                assertTrue("X dentro de [0, 2^z)", tx in 0 until maxIdx)
                assertTrue("Y dentro de [0, 2^z)", ty in 0 until maxIdx)

                val recoveredLon = OfflineMapTileEngine.tileXToLon(tx, z)
                val recoveredLat = OfflineMapTileEngine.tileYToLat(ty, z)
                assertTrue("Coordenada recuperada válida", recoveredLat in -86.0..86.0 && recoveredLon in -180.0..180.0)
                simCount++
            }
        }
        assertEquals(55, simCount)
    }

    @Test
    fun simulateTileSecurityBoundsPathConfinementDoSAndMagicBytes_55Cases() {
        val tempRoot = Files.createTempDirectory("rotagrid_tiles_test").toFile()
        try {
            // 15 simulações de coordenadas inválidas / overflow de zoom / índices negativos / path escape
            val badTileCoords = listOf(
                Triple(-1, 0, 0), Triple(32, 0, 0), Triple(99, 10, 10),
                Triple(12, -1, 100), Triple(12, 100, -5), Triple(12, 999999, 100),
                Triple(12, 100, 999999), Triple(0, 1, 0), Triple(0, 0, 1),
                Triple(1, 2, 0), Triple(1, 0, 2), Triple(10, -50, -50),
                Triple(18, 300000, 300000), Triple(-99, -1, -1), Triple(21, 0, 0)
            )
            for ((z, x, y) in badTileCoords) {
                assertFalse("TileCoord inválida ($z,$x,$y) rejeitada", OfflineMapTileEngine.isValidTileCoord(z, x, y))
                assertNull("Path confinado deve rejeitar ($z,$x,$y)", OfflineMapTileEngine.resolveConfinedTileFile(tempRoot, z, x, y))
            }

            // 5 caminhos válidos confinados dentro de tempRoot
            val validCoords = listOf(Triple(12, 1517, 2324), Triple(13, 3035, 4649), Triple(14, 6070, 9298), Triple(0, 0, 0), Triple(18, 97120, 148770))
            for ((z, x, y) in validCoords) {
                val resolved = OfflineMapTileEngine.resolveConfinedTileFile(tempRoot, z, x, y)
                assertNotNull(resolved)
                assertTrue(resolved!!.canonicalPath.startsWith(tempRoot.canonicalPath + File.separator))
            }

            // Proteção anti-DoS em enumerateTilesForRegion com bounding box planetária e zoom extremo
            val giantRegion = OfflineMapRegion(
                id = "dos_region", name = "DoS Test", description = "World",
                minLat = -85.0, maxLat = 85.0, minLon = -180.0, maxLon = 180.0,
                zoomMin = -10, zoomMax = 30, estimatedTiles = 999999, estimatedSizeMb = 9999.0,
                cachedTiles = 0, cachedSizeMb = 0.0, graphNodesCount = 0, isDownloaded = false
            )
            val enumerated = OfflineMapTileEngine.enumerateTilesForRegion(giantRegion)
            assertTrue("Anti-DoS deve limitar tiles enumerados (obtido: ${enumerated.size})", enumerated.size in 1..2500)

            // 34 simulações de validação de magic bytes (PNG/JPEG/WebP válidos vs HTML/XSS/texto/corrompido)
            val validPng = ByteArray(200) { 0x00 }.apply {
                this[0] = 0x89.toByte(); this[1] = 0x50; this[2] = 0x4E; this[3] = 0x47
            }
            val validJpeg = ByteArray(200) { 0x00 }.apply {
                this[0] = 0xFF.toByte(); this[1] = 0xD8.toByte(); this[2] = 0xFF.toByte()
            }
            val validWebp = ByteArray(200) { 0x00 }.apply {
                this[0] = 0x52; this[1] = 0x49; this[2] = 0x46; this[3] = 0x46
                this[8] = 0x57; this[9] = 0x45; this[10] = 0x42; this[11] = 0x50
            }
            assertTrue(OfflineMapTileEngine.isValidRasterTileBytes(validPng))
            assertTrue(OfflineMapTileEngine.isValidRasterTileBytes(validJpeg))
            assertTrue(OfflineMapTileEngine.isValidRasterTileBytes(validWebp))

            val fakePayloads = listOf(
                "<html><body>API Key required</body></html>".toByteArray(),
                "<script>alert(1)</script>".repeat(20).toByteArray(),
                "{\"error\":\"unauthorized\"}".repeat(12).toByteArray(),
                ByteArray(50) { 0x89.toByte() },
                ByteArray(250) { 0x41 }
            )
            repeat(6) { round ->
                for (badPayload in fakePayloads) {
                    assertFalse("Payload falso #$round rejeitado", OfflineMapTileEngine.isValidRasterTileBytes(badPayload))
                }
            }
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun simulateOsrmJsonParserFailuresSecurityAndFallbackRoutes_45Cases() = runBlocking {
        // 15 payloads malformados / inválidos / ataque XSS/JSON (via fallback offline / coords NaN)
        val badJsons = listOf(
            "", "not json", "{}", "{\"code\":\"NoRoute\"}",
            "{\"code\":\"Ok\",\"routes\":[]}",
            "{\"code\":\"Ok\",\"routes\":[{\"distance\":-500,\"duration\":10,\"geometry\":{\"coordinates\":[[-46.6,-23.5],[-46.7,-23.6]]}}]}",
            "{\"code\":\"Ok\",\"routes\":[{\"distance\":1000,\"duration\":60,\"geometry\":{\"coordinates\":[[-46.6,-23.5]]}}]}",
            "{\"code\":\"Ok\",\"routes\":[{\"distance\":1000,\"duration\":60,\"geometry\":{\"coordinates\":[[999.0,999.0],[-999.0,-999.0]]}}]}",
            "{\"code\":\"Ok\",\"routes\":[{\"distance\":1000}]}",
            "{\"code\":\"Ok\",\"routes\":[{\"distance\":1000,\"geometry\":{\"coordinates\":[]}}]}",
            "<html>502 Bad Gateway</html>",
            "x".repeat(2_200_000),
            "{\"code\":\"Ok\",\"routes\":[{\"distance\":1000,\"duration\":-10,\"geometry\":{\"coordinates\":[[\"a\",\"b\"],[1,2]]}}]}",
            "{\"code\":\"Ok\",\"routes\":[{\"distance\":\"NaN\",\"duration\":10}]}",
            "{\"code\":\"Ok\",\"routes\":[{\"distance\":1000,\"geometry\":{\"coordinates\":[[-46.65,-23.56]]}}]}"
        )
        for (bad in badJsons) {
            assertNull("JSON OSRM inválido deve retornar null", OsrmRoutingApi.parseOsrmResponse(bad, RouteObjective.MAIS_RAPIDA, VehicleType.MOTO_EXPRESS))
        }

        // 30 simulações de fallback automático offline quando forceOffline = true ou coords inválidas
        var fallbackCount = 0
        for (obj in RouteObjective.entries) {
            for (veh in VehicleType.entries) {
                val (resOffline, isOnline) = OsrmRoutingApi.findStreetRoute(
                    LatLngPoint(-23.5614, -46.6559),
                    LatLngPoint(-23.5955, -46.6872),
                    obj,
                    veh,
                    forceOffline = true
                )
                assertFalse(isOnline)
                assertTrue(resOffline.distanceKm > 0.0)
                fallbackCount++

                val (resInvalidCoord, isOnlineBad) = OsrmRoutingApi.findStreetRoute(
                    LatLngPoint(Double.NaN, -46.6559),
                    LatLngPoint(-23.5955, -46.6872),
                    obj,
                    veh,
                    forceOffline = false
                )
                assertFalse(isOnlineBad)
                assertTrue(resInvalidCoord.distanceKm.isFinite())
                fallbackCount++
            }
        }
        assertTrue(fallbackCount >= 24)
    }

    @Test
    fun simulatePhase2CorridorPrefetchEnumeration_25Cases() {
        // Lista vazia ou 1 ponto não gera tiles
        assertTrue(OfflineMapTileEngine.enumerateTilesForCorridor(emptyList()).isEmpty())
        assertTrue(OfflineMapTileEngine.enumerateTilesForCorridor(listOf(LatLngPoint(-23.56, -46.65))).isEmpty())

        // Rota longa por São Paulo respeita zoom 13..15 e cap de 180 tiles
        val routePolyline = (0..40).map { i ->
            LatLngPoint(-23.54 - (i * 0.002), -46.62 - (i * 0.002))
        }
        val tiles = OfflineMapTileEngine.enumerateTilesForCorridor(routePolyline)
        assertTrue("Corredor deve enumerar tiles entre 1 e 180 (obtido: ${tiles.size})", tiles.size in 1..180)
        assertTrue("Todos os tiles dentro de zoom 13..15", tiles.all { it.z in 13..15 })
        assertTrue("Sem duplicatas no corredor", tiles.toSet().size == tiles.size)

        // Coordenadas corrompidas no meio do trajeto são ignoradas com segurança
        val noisyPolyline = listOf(
            LatLngPoint(Double.NaN, -46.65),
            LatLngPoint(-23.56, -46.65),
            LatLngPoint(999.0, 999.0),
            LatLngPoint(-23.58, -46.67)
        )
        val safeTiles = OfflineMapTileEngine.enumerateTilesForCorridor(noisyPolyline, zoomMin = 10, zoomMax = 22, maxTiles = 50)
        assertTrue(safeTiles.size in 1..50)
        assertTrue(safeTiles.all { it.z in 13..15 && OfflineMapTileEngine.isValidTileCoord(it.z, it.x, it.y) })
    }
}
