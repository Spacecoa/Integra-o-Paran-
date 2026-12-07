package com.example.domain.algorithms

import com.example.domain.model.LatLngPoint
import kotlin.math.*

object GeoUtils {
    private const val EARTH_RADIUS_KM = 6371.0

    fun isValidCoordinate(lat: Double, lon: Double): Boolean =
        lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        if (!lat1.isFinite() || !lon1.isFinite() || !lat2.isFinite() || !lon2.isFinite()) {
            return 0.0
        }
        val safeLat1 = lat1.coerceIn(-90.0, 90.0)
        val safeLat2 = lat2.coerceIn(-90.0, 90.0)
        val dLat = Math.toRadians(safeLat2 - safeLat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rawA = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(safeLat1)) * cos(Math.toRadians(safeLat2)) * sin(dLon / 2).pow(2)
        val a = rawA.coerceIn(0.0, 1.0)
        val c = 2 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_KM * c
    }

    fun haversineKm(a: LatLngPoint, b: LatLngPoint): Double =
        haversineKm(a.lat, a.lon, b.lat, b.lon)

    fun bearingDegrees(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): Double {
        if (!fromLat.isFinite() || !fromLon.isFinite() || !toLat.isFinite() || !toLon.isFinite()) {
            return 0.0
        }
        val lat1 = Math.toRadians(fromLat.coerceIn(-90.0, 90.0))
        val lat2 = Math.toRadians(toLat.coerceIn(-90.0, 90.0))
        val dLon = Math.toRadians(toLon - fromLon)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        val raw = (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
        return if (raw.isFinite()) raw else 0.0
    }

    /**
     * Computes minimum distance in meters from point [p] to a polyline.
     */
    fun minDistanceToPolylineMeters(p: LatLngPoint, polyline: List<LatLngPoint>): Double {
        if (polyline.isEmpty() || !isValidCoordinate(p.lat, p.lon)) return 0.0
        if (polyline.size == 1) return haversineKm(p, polyline.first()) * 1000.0
        var bestKm = Double.MAX_VALUE
        for (i in 0 until polyline.size - 1) {
            val a = polyline[i]
            val b = polyline[i + 1]
            if (!isValidCoordinate(a.lat, a.lon) || !isValidCoordinate(b.lat, b.lon)) continue
            val dKm = distancePointToSegmentKm(p, a, b)
            if (dKm < bestKm) bestKm = dKm
        }
        return if (bestKm == Double.MAX_VALUE) 0.0 else bestKm * 1000.0
    }

    private fun distancePointToSegmentKm(p: LatLngPoint, a: LatLngPoint, b: LatLngPoint): Double {
        val dx = b.lon - a.lon
        val dy = b.lat - a.lat
        val denom = dx * dx + dy * dy
        if (denom <= 1e-18 || !denom.isFinite()) return haversineKm(p, a)
        val t = (((p.lon - a.lon) * dx + (p.lat - a.lat) * dy) / denom)
            .let { if (it.isFinite()) it.coerceIn(0.0, 1.0) else 0.0 }
        val proj = LatLngPoint(a.lat + t * dy, a.lon + t * dx)
        return haversineKm(p, proj)
    }

    fun interpolateAlongPolyline(
        polyline: List<LatLngPoint>,
        fraction: Double
    ): Pair<LatLngPoint, Double> {
        if (polyline.isEmpty()) return LatLngPoint(-23.5614, -46.6559) to 0.0
        if (polyline.size == 1) return polyline.first() to 0.0

        val clamped = if (fraction.isFinite()) fraction.coerceIn(0.0, 1.0) else 0.0
        val segmentLengths = DoubleArray(polyline.size - 1)
        var total = 0.0
        for (i in 0 until polyline.size - 1) {
            val len = haversineKm(polyline[i], polyline[i + 1])
            segmentLengths[i] = len
            total += len
        }
        if (total <= 1e-6) return polyline.first() to 0.0

        var target = clamped * total
        for (i in segmentLengths.indices) {
            val segLen = segmentLengths[i]
            if (target <= segLen || i == segmentLengths.lastIndex) {
                val localT = if (segLen > 1e-6) (target / segLen).coerceIn(0.0, 1.0) else 0.0
                val a = polyline[i]
                val b = polyline[i + 1]
                val lat = a.lat + (b.lat - a.lat) * localT
                val lon = a.lon + (b.lon - a.lon) * localT
                val bearing = bearingDegrees(a.lat, a.lon, b.lat, b.lon)
                return LatLngPoint(lat, lon) to bearing
            }
            target -= segLen
        }
        val last = polyline.last()
        val prev = polyline[polyline.size - 2]
        return last to bearingDegrees(prev.lat, prev.lon, last.lat, last.lon)
    }
}
