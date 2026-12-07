package com.example.data.remote

import com.example.domain.algorithms.GeoUtils
import com.example.domain.algorithms.OfflineRoadRouter
import com.example.domain.model.LatLngPoint
import com.example.domain.model.RouteObjective
import com.example.domain.model.VehicleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Free zero-API-key street routing client powered by the public OSRM API
 * (Open Source Routing Machine - router.project-osrm.org) with automatic
 * fallback to the local OfflineRoadRouter A* engine when offline or unreachable.
 */
object OsrmRoutingApi {

    private const val MAX_CACHE_ENTRIES = 256
    private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val cache = ConcurrentHashMap<String, OfflineRoadRouter.PathResult>()

    suspend fun findStreetRoute(
        from: LatLngPoint,
        to: LatLngPoint,
        objective: RouteObjective,
        vehicleType: VehicleType,
        forceOffline: Boolean
    ): Pair<OfflineRoadRouter.PathResult, Boolean> {
        if (!GeoUtils.isValidCoordinate(from.lat, from.lon) || !GeoUtils.isValidCoordinate(to.lat, to.lon)) {
            return OfflineRoadRouter.findRoute(from, to, objective, vehicleType) to false
        }
        if (forceOffline) {
            return OfflineRoadRouter.findRoute(from, to, objective, vehicleType) to false
        }

        val key = String.format(
            Locale.US,
            "%.4f,%.4f->%.4f,%.4f_%s_%s",
            from.lat, from.lon, to.lat, to.lon, objective.name, vehicleType.name
        )
        cache[key]?.let { return it to true }

        val remoteResult = withContext(Dispatchers.IO) {
            fetchOsrmRoute(from, to, objective, vehicleType)
        }

        return if (remoteResult != null) {
            if (cache.size >= MAX_CACHE_ENTRIES) {
                cache.clear()
            }
            cache[key] = remoteResult
            remoteResult to true
        } else {
            OfflineRoadRouter.findRoute(from, to, objective, vehicleType) to false
        }
    }

    private fun fetchOsrmRoute(
        from: LatLngPoint,
        to: LatLngPoint,
        objective: RouteObjective,
        vehicleType: VehicleType
    ): OfflineRoadRouter.PathResult? {
        if (!GeoUtils.isValidCoordinate(from.lat, from.lon) || !GeoUtils.isValidCoordinate(to.lat, to.lon)) {
            return null
        }
        val url = String.format(
            Locale.US,
            "https://router.project-osrm.org/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true",
            from.lon, from.lat, to.lon, to.lat
        )

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "RotaGridLogisticsAndroid/1.0")
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val contentLength = response.body?.contentLength() ?: -1L
                if (contentLength > MAX_RESPONSE_BYTES) return null
                val body = response.body?.string() ?: return null
                if (body.length > MAX_RESPONSE_BYTES) return null
                parseOsrmResponse(body, objective, vehicleType)
            }
        }.getOrNull()
    }

    fun parseOsrmResponse(
        body: String,
        objective: RouteObjective,
        vehicleType: VehicleType
    ): OfflineRoadRouter.PathResult? {
        if (body.isBlank() || body.length > MAX_RESPONSE_BYTES) return null
        return runCatching {
            val root = JSONObject(body)
            if (root.optString("code") != "Ok") return null
            val routes = root.optJSONArray("routes") ?: return null
            if (routes.length() == 0) return null

            val route = routes.getJSONObject(0)
            val rawDistMeters = route.optDouble("distance", 0.0)
            if (!rawDistMeters.isFinite() || rawDistMeters < 0.0) return null
            val distKm = (rawDistMeters / 1000.0).coerceAtLeast(0.2)

            val rawDurationSec = route.optDouble("duration", 60.0)
                .let { if (it.isFinite() && it >= 0.0) it else 60.0 }
            val adjustedMin = ((rawDurationSec / 60.0) / vehicleType.speedMultiplier)
                .let { mins ->
                    when (objective) {
                        RouteObjective.MAIS_RAPIDA -> mins
                        RouteObjective.MAIS_CURTA -> mins * 1.05
                        RouteObjective.ECONOMICA -> mins * 1.08
                    }
                }
                .roundToInt()
                .coerceAtLeast(2)

            val geometry = route.optJSONObject("geometry") ?: return null
            val coords = geometry.optJSONArray("coordinates") ?: return null
            val polyline = ArrayList<LatLngPoint>(coords.length().coerceAtMost(5000))
            for (i in 0 until coords.length()) {
                val pair = coords.optJSONArray(i) ?: continue
                if (pair.length() < 2) continue
                val lon = pair.optDouble(0, Double.NaN)
                val lat = pair.optDouble(1, Double.NaN)
                if (GeoUtils.isValidCoordinate(lat, lon)) {
                    polyline.add(LatLngPoint(lat, lon))
                }
            }

            if (polyline.size < 2) return null

            val streetNames = mutableListOf<String>()
            val legs = route.optJSONArray("legs")
            if (legs != null && legs.length() > 0) {
                val steps = legs.optJSONObject(0)?.optJSONArray("steps")
                if (steps != null) {
                    for (s in 0 until steps.length()) {
                        val name = steps.optJSONObject(s)?.optString("name", "").orEmpty().trim()
                        if (name.isNotEmpty() && name !in streetNames) {
                            streetNames.add(name.take(48))
                        }
                        if (streetNames.size >= 3) break
                    }
                }
            }
            val summary = if (streetNames.isNotEmpty()) {
                streetNames.joinToString(" → ")
            } else {
                "Via OSRM"
            }

            OfflineRoadRouter.PathResult(
                distanceKm = distKm,
                durationMin = adjustedMin,
                roadSummary = summary,
                polyline = polyline
            )
        }.getOrNull()
    }
}
