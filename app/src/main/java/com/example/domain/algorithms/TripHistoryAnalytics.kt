package com.example.domain.algorithms

import com.example.domain.model.DeliveryOrder
import com.example.domain.model.HistoryPeriodFilter
import com.example.domain.model.OrderStatus
import com.example.domain.model.VehicleType
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt

data class DailyTripBucket(
    val dayKey: String,
    val label: String,
    val tripCount: Int,
    val totalCostBrl: Double,
    val totalDistanceKm: Double,
    val avgDurationMin: Double = 0.0,
    val onTimeCount: Int = 0
) {
    val successRatePercent: Double
        get() = if (tripCount > 0) (onTimeCount.toDouble() / tripCount.toDouble()) * 100.0 else 0.0
}

data class TripHistorySummary(
    val trips: List<DeliveryOrder>,
    val totalTrips: Int,
    val totalDistanceKm: Double,
    val totalCostBrl: Double,
    val averageCostBrl: Double,
    val averageDeliveryTimeMin: Double,
    val onTimeTripsCount: Int,
    val delayedTripsCount: Int,
    val deliverySuccessRatePercent: Double,
    val targetSlaMinutes: Double,
    val dailyTrend: List<DailyTripBucket>
)

/**
 * Deterministic analytics engine for the Trip History view, aggregating completed deliveries,
 * route distances, total costs, delivery success rate (SLA compliance), average delivery time,
 * and daily performance trends in the configured timezone.
 */
object TripHistoryAnalytics {

    private const val DAY_MS = 86_400_000L

    fun resolveOrderDistanceKm(order: DeliveryOrder): Double {
        if (order.routeDistanceKm.isFinite() && order.routeDistanceKm > 0.0) {
            return order.routeDistanceKm
        }
        return GeoUtils.haversineKm(
            order.pickupLat,
            order.pickupLon,
            order.dropoffLat,
            order.dropoffLon
        ) * 1.18
    }

    fun resolveOrderTotalCostBrl(
        order: DeliveryOrder,
        vehicleType: VehicleType = VehicleType.MOTO_EXPRESS
    ): Double {
        if (order.finalCostBrl.isFinite() && order.finalCostBrl > 0.0) {
            return order.finalCostBrl
        }
        if (order.payoutBrl.isFinite() && order.payoutBrl > 0.0) {
            return order.payoutBrl
        }
        return RouteOptimizer.estimateDeliveryCostBrl(resolveOrderDistanceKm(order), vehicleType)
    }

    fun resolveOrderDurationMin(
        order: DeliveryOrder,
        vehicleType: VehicleType = VehicleType.MOTO_EXPRESS
    ): Int {
        if (order.deliveryDurationMin > 0) {
            return order.deliveryDurationMin
        }
        val distKm = resolveOrderDistanceKm(order)
        val urbanSpeedKmh = (32.0 * vehicleType.speedMultiplier).coerceAtLeast(16.0)
        return ((distKm / urbanSpeedKmh) * 60.0 + 4.0).roundToInt().coerceAtLeast(5)
    }

    fun isOrderWithinSla(
        order: DeliveryOrder,
        durationMin: Int
    ): Boolean = durationMin <= order.urgency.slaMinutes

    fun resolveOrderRouteSummary(order: DeliveryOrder): String {
        if (order.routeSummary.isNotBlank()) return order.routeSummary
        return "${order.pickupLabel.substringBefore(" /")} → ${order.dropoffLabel.substringBefore(" /")}"
    }

    fun summarize(
        allOrders: List<DeliveryOrder>,
        periodFilter: HistoryPeriodFilter,
        courierFilterId: String? = null,
        timeZoneId: String = "America/Sao_Paulo",
        nowMs: Long = System.currentTimeMillis(),
        courierVehicleMap: Map<String, VehicleType> = emptyMap()
    ): TripHistorySummary {
        val tz = runCatching { TimeZone.getTimeZone(timeZoneId) }.getOrDefault(TimeZone.getDefault())

        val cutoffMs: Long? = when (periodFilter) {
            HistoryPeriodFilter.ALL -> null
            HistoryPeriodFilter.TODAY -> {
                val cal = Calendar.getInstance(tz).apply {
                    timeInMillis = nowMs
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                cal.timeInMillis
            }
            HistoryPeriodFilter.WEEK -> nowMs - (7L * DAY_MS)
            HistoryPeriodFilter.MONTH -> nowMs - (30L * DAY_MS)
        }

        val completed = allOrders
            .asSequence()
            .filter { it.status == OrderStatus.ENTREGUE && it.dropoffCompleted }
            .filter { courierFilterId == null || it.assignedCourierId == courierFilterId }
            .filter { order ->
                if (cutoffMs == null) true
                else (order.completedAtMs ?: 0L) >= cutoffMs
            }
            .sortedByDescending { it.completedAtMs ?: 0L }
            .toList()

        fun vehicleFor(order: DeliveryOrder): VehicleType =
            order.assignedCourierId?.let { courierVehicleMap[it] } ?: VehicleType.MOTO_EXPRESS

        val resolvedMetrics = completed.map { order ->
            val vType = vehicleFor(order)
            val dist = resolveOrderDistanceKm(order)
            val cost = resolveOrderTotalCostBrl(order, vType)
            val duration = resolveOrderDurationMin(order, vType)
            val onTime = isOrderWithinSla(order, duration)
            Triple(dist, cost, duration to onTime)
        }

        val totalDist = resolvedMetrics.sumOf { it.first }
        val totalCost = resolvedMetrics.sumOf { it.second }
        val avgCost = if (completed.isNotEmpty()) totalCost / completed.size else 0.0
        val avgDuration = if (completed.isNotEmpty()) {
            resolvedMetrics.sumOf { it.third.first }.toDouble() / completed.size
        } else {
            0.0
        }
        val onTimeCount = resolvedMetrics.count { it.third.second }
        val delayedCount = (completed.size - onTimeCount).coerceAtLeast(0)
        val successRate = if (completed.isNotEmpty()) {
            (onTimeCount.toDouble() / completed.size.toDouble()) * 100.0
        } else {
            0.0
        }
        val targetSla = if (completed.isNotEmpty()) {
            completed.map { it.urgency.slaMinutes }.average()
        } else {
            45.0
        }

        val dayKeyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        val dayLabelFmt = SimpleDateFormat("dd/MM", Locale.getDefault()).apply { timeZone = tz }

        val grouped = completed
            .groupBy { order ->
                val ts = order.completedAtMs ?: nowMs
                dayKeyFmt.format(Date(ts))
            }
            .entries
            .sortedBy { it.key }
            .takeLast(7)
            .map { (key, dayOrders) ->
                val sampleTs = dayOrders.firstOrNull()?.completedAtMs ?: nowMs
                val dayDurations = dayOrders.map { order ->
                    val dur = resolveOrderDurationMin(order, vehicleFor(order))
                    dur to isOrderWithinSla(order, dur)
                }
                DailyTripBucket(
                    dayKey = key,
                    label = dayLabelFmt.format(Date(sampleTs)),
                    tripCount = dayOrders.size,
                    totalCostBrl = dayOrders.sumOf { resolveOrderTotalCostBrl(it, vehicleFor(it)) },
                    totalDistanceKm = dayOrders.sumOf { resolveOrderDistanceKm(it) },
                    avgDurationMin = if (dayDurations.isNotEmpty()) {
                        dayDurations.sumOf { it.first }.toDouble() / dayDurations.size
                    } else 0.0,
                    onTimeCount = dayDurations.count { it.second }
                )
            }

        return TripHistorySummary(
            trips = completed,
            totalTrips = completed.size,
            totalDistanceKm = totalDist,
            totalCostBrl = totalCost,
            averageCostBrl = avgCost,
            averageDeliveryTimeMin = avgDuration,
            onTimeTripsCount = onTimeCount,
            delayedTripsCount = delayedCount,
            deliverySuccessRatePercent = successRate,
            targetSlaMinutes = targetSla,
            dailyTrend = grouped
        )
    }

    fun formatTripDate(timestampMs: Long?, timeZoneId: String): String {
        if (timestampMs == null || timestampMs <= 0L) return "Data não registrada"
        val tz = runCatching { TimeZone.getTimeZone(timeZoneId) }.getOrDefault(TimeZone.getDefault())
        val fmt = SimpleDateFormat("dd/MM/yyyy • HH:mm", Locale.getDefault()).apply {
            timeZone = tz
        }
        return fmt.format(Date(timestampMs))
    }
}
