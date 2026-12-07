package com.example.data.offline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import com.example.domain.algorithms.GeoUtils
import com.example.domain.algorithms.OfflineRoadRouter
import com.example.domain.model.LatLngPoint
import com.example.domain.model.OfflineMapRegion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.osmdroid.tileprovider.ExpirableBitmapDrawable
import org.osmdroid.tileprovider.MapTileProviderArray
import org.osmdroid.tileprovider.modules.MapTileModuleProviderBase
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.MapTileIndex
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.*

data class TileCoord(val z: Int, val x: Int, val y: Int)

/**
 * Hybrid Map Tile Engine powered by free zero-API-key map sources:
 * - OpenStreetMap Standard (tile.openstreetmap.org)
 * - Esri ArcGIS World Street Map / Dark Gray Canvas (server.arcgisonline.com)
 * With local disk caching and offline vector-cartography fallback.
 */
class OfflineMapTileEngine(private val context: Context) {

    private val lightTilesDir: File by lazy {
        File(context.filesDir, "tiles_osm_light_v2").apply { mkdirs() }
    }

    private val darkTilesDir: File by lazy {
        File(context.filesDir, "tiles_osm_dark_v2").apply { mkdirs() }
    }

    init {
        // Purge any legacy tile caches (e.g. Carto "API Key required" tiles)
        listOf("map_tiles_voyager", "map_tiles_dark", "offline_tiles").forEach { oldDir ->
            File(context.filesDir, oldDir).takeIf { it.exists() }?.deleteRecursively()
        }
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    var forceOfflineMode: Boolean = false

    @Volatile
    var useDarkCartography: Boolean = false

    fun enumerateTilesForRegion(region: OfflineMapRegion): List<TileCoord> =
        Companion.enumerateTilesForRegion(region)

    private fun tileFile(z: Int, x: Int, y: Int, dark: Boolean = useDarkCartography): File? {
        val root = if (dark) darkTilesDir else lightTilesDir
        return resolveConfinedTileFile(root, z, x, y)
    }

    /**
     * Downloads real raster tiles from free OpenStreetMap / Esri ArcGIS servers for offline use.
     */
    suspend fun downloadRegion(
        region: OfflineMapRegion,
        onProgress: (downloadedCount: Int, totalCount: Int, bytesTotal: Long) -> Unit
    ): Pair<Int, Double> = withContext(Dispatchers.IO) {
        val tiles = enumerateTilesForRegion(region)
        val total = tiles.size.coerceAtLeast(1)
        var bytesAccumulated = 0L

        tiles.forEachIndexed { index, tile ->
            val target = tileFile(tile.z, tile.x, tile.y, useDarkCartography) ?: return@forEachIndexed
            target.parentFile?.mkdirs()

            if (!target.exists() || target.length() == 0L) {
                val downloadedBytes = if (!forceOfflineMode) {
                    fetchRemoteTileBytes(tile.z, tile.x, tile.y, useDarkCartography)
                } else {
                    null
                }
                val finalBytes = downloadedBytes ?: renderSynthesizedTileBytes(
                    tile.z, tile.x, tile.y, useDarkCartography
                )
                target.writeBytes(finalBytes)
            }
            bytesAccumulated += target.length()
            if (index % 3 == 0 || index == tiles.lastIndex) {
                onProgress(index + 1, total, bytesAccumulated)
            }
        }

        val totalMb = bytesAccumulated / (1024.0 * 1024.0)
        tiles.size to totalMb
    }

    /**
     * Phase 2: Predictive corridor tile prefetching for zooms 13..15 before entering dead zones.
     * Respects offline mode, canonical path confinement, raster magic-byte validation, and tile caps.
     */
    suspend fun prefetchCorridorTiles(
        polyline: List<LatLngPoint>,
        maxTiles: Int = 120
    ): Int = withContext(Dispatchers.IO) {
        if (forceOfflineMode || polyline.size < 2) return@withContext 0
        val corridorTiles = enumerateTilesForCorridor(polyline = polyline, maxTiles = maxTiles)
        var readyCount = 0
        for (tile in corridorTiles) {
            val target = tileFile(tile.z, tile.x, tile.y, useDarkCartography) ?: continue
            if (target.exists() && target.length() > 0L) {
                readyCount++
                continue
            }
            val downloaded = fetchRemoteTileBytes(tile.z, tile.x, tile.y, useDarkCartography)
            if (downloaded != null) {
                runCatching {
                    target.parentFile?.mkdirs()
                    target.writeBytes(downloaded)
                    readyCount++
                }
            }
        }
        readyCount
    }

    suspend fun deleteRegionCache(region: OfflineMapRegion) = withContext(Dispatchers.IO) {
        val tiles = enumerateTilesForRegion(region)
        for (tile in tiles) {
            tileFile(tile.z, tile.x, tile.y, false)?.takeIf { it.exists() }?.delete()
            tileFile(tile.z, tile.x, tile.y, true)?.takeIf { it.exists() }?.delete()
        }
    }

    fun getOrLoadTileBitmap(z: Int, x: Int, y: Int): Bitmap {
        val dark = useDarkCartography
        val file = tileFile(z, x, y, dark)
        if (file != null && file.exists() && file.length() > 0L) {
            BitmapFactory.decodeFile(file.absolutePath)?.let { return it }
        }
        if (!forceOfflineMode && isValidTileCoord(z, x, y)) {
            val remote = fetchRemoteTileBytes(z, x, y, dark)
            if (remote != null) {
                BitmapFactory.decodeByteArray(remote, 0, remote.size)?.let { bmp ->
                    if (file != null) {
                        runCatching {
                            file.parentFile?.mkdirs()
                            file.writeBytes(remote)
                        }
                    }
                    return bmp
                }
            }
        }
        return renderOfflineVectorTileBitmap(z.coerceIn(0, 20), x, y, dark)
    }

    private fun fetchRemoteTileBytes(z: Int, x: Int, y: Int, dark: Boolean): ByteArray? {
        if (!isValidTileCoord(z, x, y)) return null

        val urls = if (dark) {
            listOf(
                "https://server.arcgisonline.com/ArcGIS/rest/services/Canvas/World_Dark_Gray_Base/MapServer/tile/$z/$y/$x",
                "https://tile.openstreetmap.org/$z/$x/$y.png"
            )
        } else {
            listOf(
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$z/$y/$x",
                "https://tile.openstreetmap.org/$z/$x/$y.png"
            )
        }

        for (url in urls) {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "RotaGridAndroid/2.0 (LogisticsApp; android)")
                .build()
            val bytes = runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    val contentType = resp.header("Content-Type").orEmpty()
                    val contentLen = resp.body?.contentLength() ?: -1L
                    if (resp.isSuccessful && contentType.startsWith("image/") && contentLen <= 2 * 1024 * 1024) {
                        resp.body?.bytes()?.takeIf { isValidRasterTileBytes(it) }
                    } else null
                }
            }.getOrNull()
            if (bytes != null) return bytes
        }
        return null
    }

    fun isValidRasterTileBytes(bytes: ByteArray): Boolean =
        Companion.isValidRasterTileBytes(bytes)

    private fun renderSynthesizedTileBytes(z: Int, x: Int, y: Int, dark: Boolean): ByteArray {
        val bmp = renderOfflineVectorTileBitmap(z, x, y, dark)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 90, out)
        bmp.recycle()
        return out.toByteArray()
    }

    fun renderOfflineVectorTileBitmap(z: Int, x: Int, y: Int, dark: Boolean): Bitmap {
        val size = 256
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgColor = if (dark) Color.parseColor("#111318") else Color.parseColor("#F1F4F8")
        val blockGridColor = if (dark) Color.parseColor("#1A1E26") else Color.parseColor("#E4E9F0")
        val streetColor = if (dark) Color.parseColor("#232934") else Color.parseColor("#D5DCE6")
        val arterialColor = if (dark) Color.parseColor("#354764") else Color.parseColor("#B8C7DC")
        val hubColor = if (dark) Color.parseColor("#5B9BFF") else Color.parseColor("#276EF1")
        val labelColor = if (dark) Color.parseColor("#9CA3AF") else Color.parseColor("#4B5563")

        canvas.drawColor(bgColor)

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = blockGridColor
            strokeWidth = 1.2f
        }
        val streetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = streetColor
            strokeWidth = 2.2f
        }
        val arterialPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = arterialColor
            strokeWidth = 4.2f
            strokeCap = Paint.Cap.ROUND
        }

        val step = 32f
        for (i in 0..8) {
            val pos = i * step
            val p = if (i % 2 == 0) streetPaint else gridPaint
            canvas.drawLine(pos, 0f, pos, size.toFloat(), p)
            canvas.drawLine(0f, pos, size.toFloat(), pos, p)
        }

        val lonWest = tileXToLon(x, z)
        val lonEast = tileXToLon(x + 1, z)
        val latNorth = tileYToLat(y, z)
        val latSouth = tileYToLat(y + 1, z)

        fun toPxX(lon: Double): Float = (((lon - lonWest) / (lonEast - lonWest)) * size).toFloat()
        fun toPxY(lat: Double): Float = (((latNorth - lat) / (latNorth - latSouth)) * size).toFloat()

        val nodesById = OfflineRoadRouter.nodes.associateBy { it.id }
        val connectedPairs = listOf(
            "se" to "republica", "se" to "paraiso", "se" to "ipiranga", "se" to "tatuape",
            "republica" to "paulista", "republica" to "barra_funda", "republica" to "santana",
            "paulista" to "paraiso", "paulista" to "pinheiros", "paulista" to "itaim",
            "paraiso" to "moema", "paraiso" to "ipiranga",
            "barra_funda" to "lapa", "barra_funda" to "santana", "barra_funda" to "pinheiros",
            "lapa" to "butanta", "lapa" to "pinheiros",
            "pinheiros" to "butanta", "pinheiros" to "itaim", "pinheiros" to "vila_olimpia",
            "itaim" to "vila_olimpia", "itaim" to "moema",
            "vila_olimpia" to "brooklin", "vila_olimpia" to "moema",
            "moema" to "brooklin", "moema" to "sacoma",
            "brooklin" to "santo_amaro", "santo_amaro" to "sao_bernardo",
            "ipiranga" to "sacoma", "ipiranga" to "tatuape", "sacoma" to "sao_bernardo",
            "tatuape" to "penha", "tatuape" to "santana",
            "penha" to "guarulhos_hub", "santana" to "guarulhos_hub"
        )

        for ((aId, bId) in connectedPairs) {
            val a = nodesById[aId] ?: continue
            val b = nodesById[bId] ?: continue
            canvas.drawLine(toPxX(a.lon), toPxY(a.lat), toPxX(b.lon), toPxY(b.lat), arterialPaint)
        }

        val hubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hubColor }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = labelColor
            textSize = 11f
            typeface = Typeface.SANS_SERIF
        }
        for (node in OfflineRoadRouter.nodes) {
            val px = toPxX(node.lon)
            val py = toPxY(node.lat)
            if (px in -20f..(size + 20f) && py in -20f..(size + 20f)) {
                canvas.drawCircle(px, py, 4f, hubPaint)
                canvas.drawText(node.name.substringBefore(" /"), px + 6f, py + 4f, textPaint)
            }
        }

        return bmp
    }

    fun createOsmdroidTileProvider(): MapTileProviderArray {
        val tileSource: ITileSource = XYTileSource(
            "RotaGridFreeMapV2",
            10,
            18,
            256,
            ".png",
            arrayOf("https://tile.openstreetmap.org/")
        )

        val moduleProvider = object : MapTileModuleProviderBase(4, 32) {
            override fun getUsesDataConnection(): Boolean = !forceOfflineMode
            override fun getName(): String = "RotaGridOsmArcGisModule"
            override fun getThreadGroupName(): String = "rotagrid_tiles_v2"
            override fun getMinimumZoomLevel(): Int = 10
            override fun getMaximumZoomLevel(): Int = 18
            override fun setTileSource(tileSource: ITileSource?) {}

            override fun getTileLoader(): TileLoader = object : TileLoader() {
                override fun loadTile(pMapTileIndex: Long): Drawable {
                    val z = MapTileIndex.getZoom(pMapTileIndex)
                    val x = MapTileIndex.getX(pMapTileIndex)
                    val y = MapTileIndex.getY(pMapTileIndex)
                    val bmp = getOrLoadTileBitmap(z, x, y)
                    return ExpirableBitmapDrawable(bmp)
                }
            }
        }

        return MapTileProviderArray(tileSource, null, arrayOf(moduleProvider))
    }

    companion object {
        fun isValidTileCoord(z: Int, x: Int, y: Int): Boolean {
            if (z !in 0..20) return false
            val maxIndex = 1 shl z
            return x in 0 until maxIndex && y in 0 until maxIndex
        }

        fun resolveConfinedTileFile(root: File, z: Int, x: Int, y: Int): File? {
            if (!isValidTileCoord(z, x, y)) return null
            val candidate = File(File(File(root, z.toString()), x.toString()), "$y.png")
            val rootCanonical = root.canonicalPath + File.separator
            if (!candidate.canonicalPath.startsWith(rootCanonical)) return null
            return candidate
        }

        fun enumerateTilesForRegion(region: OfflineMapRegion): List<TileCoord> {
            val list = mutableListOf<TileCoord>()
            val safeZoomMin = region.zoomMin.coerceIn(0, 18)
            val safeZoomMax = region.zoomMax.coerceIn(safeZoomMin, 18)
            val maxTilesPerRegion = 2500
            for (z in safeZoomMin..safeZoomMax) {
                val xMin = lonToTileX(region.minLon, z)
                val xMax = lonToTileX(region.maxLon, z)
                val yMin = latToTileY(region.maxLat, z)
                val yMax = latToTileY(region.minLat, z)
                for (x in minOf(xMin, xMax)..maxOf(xMin, xMax)) {
                    for (y in minOf(yMin, yMax)..maxOf(yMin, yMax)) {
                        list.add(TileCoord(z, x, y))
                        if (list.size >= maxTilesPerRegion) return list
                    }
                }
            }
            return list
        }

        fun enumerateTilesForCorridor(
            polyline: List<LatLngPoint>,
            zoomMin: Int = 13,
            zoomMax: Int = 15,
            bufferDegrees: Double = 0.0035,
            maxTiles: Int = 180
        ): List<TileCoord> {
            val validPoints = polyline.filter { GeoUtils.isValidCoordinate(it.lat, it.lon) }
            if (validPoints.size < 2) return emptyList()
            val safeZoomMin = zoomMin.coerceIn(13, 15)
            val safeZoomMax = zoomMax.coerceIn(safeZoomMin, 15)
            val safeCap = maxTiles.coerceIn(1, 2500)
            val unique = LinkedHashSet<TileCoord>()

            val stride = maxOf(1, validPoints.size / 18)
            val sampled = mutableListOf<LatLngPoint>()
            validPoints.forEachIndexed { idx, pt ->
                if (idx % stride == 0 || idx == validPoints.lastIndex) sampled.add(pt)
            }

            for (z in safeZoomMin..safeZoomMax) {
                for (pt in sampled) {
                    val xMin = lonToTileX(pt.lon - bufferDegrees, z)
                    val xMax = lonToTileX(pt.lon + bufferDegrees, z)
                    val yMin = latToTileY(pt.lat + bufferDegrees, z)
                    val yMax = latToTileY(pt.lat - bufferDegrees, z)
                    for (x in minOf(xMin, xMax)..maxOf(xMin, xMax)) {
                        for (y in minOf(yMin, yMax)..maxOf(yMin, yMax)) {
                            unique.add(TileCoord(z, x, y))
                            if (unique.size >= safeCap) return unique.toList()
                        }
                    }
                }
            }
            return unique.toList()
        }

        fun isValidRasterTileBytes(bytes: ByteArray): Boolean {
            if (bytes.size <= 150 || bytes.size > 2 * 1024 * 1024) return false
            val isPng = bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte()
            val isJpeg = bytes.size >= 3 &&
                bytes[0] == 0xFF.toByte() &&
                bytes[1] == 0xD8.toByte() &&
                bytes[2] == 0xFF.toByte()
            val isWebp = bytes.size >= 12 &&
                bytes[0] == 0x52.toByte() &&
                bytes[1] == 0x49.toByte() &&
                bytes[2] == 0x46.toByte() &&
                bytes[3] == 0x46.toByte() &&
                bytes[8] == 0x57.toByte() &&
                bytes[9] == 0x45.toByte() &&
                bytes[10] == 0x42.toByte() &&
                bytes[11] == 0x50.toByte()
            return isPng || isJpeg || isWebp
        }

        fun lonToTileX(lon: Double, zoom: Int): Int {
            if (!lon.isFinite()) return 0
            val safeZoom = zoom.coerceIn(0, 20)
            val n = 1 shl safeZoom
            return floor((lon.coerceIn(-180.0, 180.0) + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
        }

        fun latToTileY(lat: Double, zoom: Int): Int {
            if (!lat.isFinite()) return 0
            val safeZoom = zoom.coerceIn(0, 20)
            val n = 1 shl safeZoom
            val latRad = Math.toRadians(lat.coerceIn(-85.0511, 85.0511))
            val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n
            return floor(y).toInt().coerceIn(0, n - 1)
        }

        fun tileXToLon(x: Int, zoom: Int): Double {
            val safeZoom = zoom.coerceIn(0, 20)
            return x.toDouble() / (1 shl safeZoom).toDouble() * 360.0 - 180.0
        }

        fun tileYToLat(y: Int, zoom: Int): Double {
            val safeZoom = zoom.coerceIn(0, 20)
            val n = PI - 2.0 * PI * y.toDouble() / (1 shl safeZoom).toDouble()
            return Math.toDegrees(atan(0.5 * (exp(n) - exp(-n))))
        }
    }
}
