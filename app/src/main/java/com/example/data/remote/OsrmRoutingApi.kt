package com.example.data.remote

import com.example.domain.algorithms.OfflineRoadRouter
import com.example.domain.model.LatLngPoint
import com.example.domain.model.RouteObjective
import com.example.domain.model.VehicleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Free zero-API-key street routing client powered by the public OSRM API
 * (Open Source Routing Machine - router.project-osrm.org) with automatic
 * fallback to the local OfflineRoadRouter A* engine when offline or unreachable.
 */
object OsrmRoutingApi {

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
        if (forceOffline) {
            return OfflineRoadRouter.findRoute(from, to, objective, vehicleType) to false
        }

        val key = "${"%.4f".format(from.lat)},${"%.4f".format(from.lon)}->${"%.4f".format(to.lat)},${"%.4f".format(to.lon)}_${objective.name}_${vehicleType.name}"
        cache[key]?.let { return it to true }

        val remoteResult = withContext(Dispatchers.IO) {
            fetchOsrmRoute(from, to, objective, vehicleType)
        }

        return if (remoteResult != null) {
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
        val url = "https://router.project-osrm.org/route/v1/driving/" +
            "${from.lon},${from.lat};${to.lon},${to.lat}" +
            "?overview=full&geometries=geojson&steps=true"

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "RotaGridLogisticsAndroid/1.0")
            .build()

        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body?.string() ?: return null
                val root = JSONObject(body)
                if (root.optString("code") != "Ok") return null
                val routes = root.optJSONArray("routes") ?: return null
                if (routes.length() == 0) return null

                val route = routes.getJSONObject(0)
                val distKm = (route.optDouble("distance", 0.0) / 1000.0).coerceAtLeast(0.2)
                val rawDurationSec = route.optDouble("duration", 60.0)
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

                val geometry = route.getJSONObject("geometry")
                val coords = geometry.getJSONArray("coordinates")
                val polyline = ArrayList<LatLngPoint>(coords.length())
                for (i in 0 until coords.length()) {
                    val pair = coords.getJSONArray(i)
                    val lon = pair.getDouble(0)
                    val lat = pair.getDouble(1)
                    polyline.add(LatLngPoint(lat, lon))
                }

                // Extract primary street names from OSRM legs/steps
                val streetNames = mutableListOf<String>()
                val legs = route.optJSONArray("legs")
                if (legs != null && legs.length() > 0) {
                    val steps = legs.getJSONObject(0).optJSONArray("steps")
                    if (steps != null) {
                        for (s in 0 until steps.length()) {
                            val name = steps.getJSONObject(s).optString("name", "").trim()
                            if (name.isNotEmpty() && name !in streetNames) {
                                streetNames.add(name)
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

                if (polyline.size < 2) return null
                OfflineRoadRouter.PathResult(
                    distanceKm = distKm,
                    durationMin = adjustedMin,
                    roadSummary = summary,
                    polyline = polyline
                )
            }
        }.getOrNull()
    }
}
