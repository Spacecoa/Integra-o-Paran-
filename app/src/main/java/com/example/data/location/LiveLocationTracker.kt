package com.example.data.location

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import com.example.domain.algorithms.GeoUtils
import com.example.domain.model.LatLngPoint
import com.google.android.gms.location.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

sealed interface LocationFilterOutcome {
    data class Accepted(
        val point: LatLngPoint,
        val speedKmh: Double,
        val bearingDeg: Double,
        val accuracyMeters: Float,
        val timestampMs: Long
    ) : LocationFilterOutcome

    data class Rejected(
        val reason: String,
        val estimatedJumpKmh: Double
    ) : LocationFilterOutcome
}

class LiveLocationTracker(private val context: Context) {
    private val fusedClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    @SuppressLint("MissingPermission")
    fun observeLocationUpdates(): Flow<Location> = callbackFlow {
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000L)
            .setMinUpdateIntervalMillis(1000L)
            .setMinUpdateDistanceMeters(3f)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { trySend(it) }
            }
        }

        try {
            fusedClient.lastLocation.addOnSuccessListener { last ->
                if (last != null) trySend(last)
            }
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
        } catch (e: SecurityException) {
            close(e)
        } catch (e: Exception) {
            close(e)
        }

        awaitClose {
            fusedClient.removeLocationUpdates(callback)
        }
    }

    companion object {
        const val MAX_PLAUSIBLE_COURIER_SPEED_KMH = 180.0
        const val MAX_ACCEPTABLE_ACCURACY_METERS = 150.0f

        fun evaluateGpsReading(
            prevPoint: LatLngPoint?,
            prevTimestampMs: Long?,
            lat: Double,
            lon: Double,
            reportedSpeedMs: Float,
            bearingDeg: Float,
            accuracyMeters: Float,
            nowTimestampMs: Long,
            maxSpeedKmh: Double = MAX_PLAUSIBLE_COURIER_SPEED_KMH
        ): LocationFilterOutcome {
            if (!GeoUtils.isValidCoordinate(lat, lon)) {
                return LocationFilterOutcome.Rejected("Coordenada GPS inválida", 0.0)
            }
            if (accuracyMeters.isFinite() && accuracyMeters > MAX_ACCEPTABLE_ACCURACY_METERS) {
                return LocationFilterOutcome.Rejected("Precisão insuficiente (${accuracyMeters.toInt()} m)", 0.0)
            }
            val nextPoint = LatLngPoint(lat, lon)
            if (prevPoint != null && prevTimestampMs != null && GeoUtils.isValidCoordinate(prevPoint.lat, prevPoint.lon)) {
                val elapsedSec = ((nowTimestampMs - prevTimestampMs).coerceAtLeast(1000L)) / 1000.0
                val distKm = GeoUtils.haversineKm(prevPoint, nextPoint)
                val jumpSpeedKmh = distKm / (elapsedSec / 3600.0)
                if (jumpSpeedKmh > maxSpeedKmh) {
                    return LocationFilterOutcome.Rejected(
                        reason = "Salto GPS anômalo bloqueado (${jumpSpeedKmh.toInt()} km/h)",
                        estimatedJumpKmh = jumpSpeedKmh
                    )
                }
            }
            val safeSpeedKmh = if (reportedSpeedMs.isFinite()) (reportedSpeedMs * 3.6).coerceIn(0.0, maxSpeedKmh) else 0.0
            val safeBearing = if (bearingDeg.isFinite()) ((bearingDeg.toDouble() % 360.0) + 360.0) % 360.0 else 0.0
            val safeAccuracy = if (accuracyMeters.isFinite() && accuracyMeters >= 0f) accuracyMeters else 12f
            return LocationFilterOutcome.Accepted(
                point = nextPoint,
                speedKmh = safeSpeedKmh,
                bearingDeg = safeBearing,
                accuracyMeters = safeAccuracy,
                timestampMs = nowTimestampMs
            )
        }
    }
}

