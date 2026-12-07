package com.example.domain.algorithms

import com.example.domain.model.LatLngPoint
import kotlin.math.*

object GeoUtils {
    private const val EARTH_RADIUS_KM = 6371.0

    fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_KM * c
    }

    fun haversineKm(a: LatLngPoint, b: LatLngPoint): Double =
        haversineKm(a.lat, a.lon, b.lat, b.lon)

    fun bearingDegrees(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double): Double {
        val lat1 = Math.toRadians(fromLat)
        val lat2 = Math.toRadians(toLat)
        val dLon = Math.toRadians(toLon - fromLon)
        val y = sin(dLon) * cos(lat2)
        val x = cos(lat1) * sin(lat2) - sin(lat1) * cos(lat2) * cos(dLon)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /**
     * Computes minimum distance in meters from point [p] to a polyline.
     */
    fun minDistanceToPolylineMeters(p: LatLngPoint, polyline: List<LatLngPoint>): Double {
        if (polyline.isEmpty()) return 0.0
        if (polyline.size == 1) return haversineKm(p, polyline.first()) * 1000.0
        var bestKm = Double.MAX_VALUE
        for (i in 0 until polyline.size - 1) {
            val dKm = distancePointToSegmentKm(p, polyline[i], polyline[i + 1])
            if (dKm < bestKm) bestKm = dKm
        }
        return bestKm * 1000.0
    }

    private fun distancePointToSegmentKm(p: LatLngPoint, a: LatLngPoint, b: LatLngPoint): Double {
        val dx = b.lon - a.lon
        val dy = b.lat - a.lat
        if (dx == 0.0 && dy == 0.0) return haversineKm(p, a)
        val t = (((p.lon - a.lon) * dx + (p.lat - a.lat) * dy) / (dx * dx + dy * dy))
            .coerceIn(0.0, 1.0)
        val proj = LatLngPoint(a.lat + t * dy, a.lon + t * dx)
        return haversineKm(p, proj)
    }

    fun interpolateAlongPolyline(
        polyline: List<LatLngPoint>,
        fraction: Double
    ): Pair<LatLngPoint, Double> {
        if (polyline.isEmpty()) return LatLngPoint(-23.5614, -46.6559) to 0.0
        if (polyline.size == 1) return polyline.first() to 0.0

        val clamped = fraction.coerceIn(0.0, 1.0)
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
