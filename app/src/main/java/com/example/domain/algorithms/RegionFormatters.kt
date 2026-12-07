package com.example.domain.algorithms

import com.example.domain.model.CurrencyOption
import com.example.domain.model.DistanceUnit
import com.example.domain.model.RegionSettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Formatação regional configurável para distâncias (km/mi), velocidades, tarifas e múltiplos fusos horários.
 */
object RegionFormatters {

    val supportedTimeZones: List<Pair<String, String>> = listOf(
        "America/Sao_Paulo" to "Brasília (BRT)",
        "America/New_York" to "Nova York (EST)",
        "Europe/Lisbon" to "Lisboa (WET)",
        "UTC" to "UTC Global"
    )

    fun formatDistance(distanceKm: Double, settings: RegionSettings): String {
        val safeKm = if (distanceKm.isFinite() && distanceKm >= 0.0) distanceKm else 0.0
        val converted = safeKm * settings.distanceUnit.factorFromKm
        val raw = String.format(Locale.US, "%.1f", converted)
        val localized = if (settings.currency == CurrencyOption.BRL) raw.replace('.', ',') else raw
        return "$localized ${settings.distanceUnit.label}"
    }

    fun formatSpeed(speedKmh: Double, settings: RegionSettings): String {
        val safeSpeed = if (speedKmh.isFinite() && speedKmh >= 0.0) speedKmh else 0.0
        val converted = (safeSpeed * settings.distanceUnit.factorFromKm).toInt()
        return "$converted ${settings.distanceUnit.speedLabel}"
    }

    fun convertCostFromBrl(amountBrl: Double, settings: RegionSettings): Double {
        if (!amountBrl.isFinite() || amountBrl <= 0.0) return 0.0
        val safeMult = if (settings.tariffMultiplier.isFinite()) settings.tariffMultiplier.coerceIn(0.7, 2.0) else 1.0
        return amountBrl * safeMult * settings.currency.rateFromBrl
    }

    fun formatCost(amountBrl: Double, settings: RegionSettings, applyTariffMultiplier: Boolean = true): String {
        val safeAmount = if (!amountBrl.isFinite() || amountBrl <= 0.0) 0.0 else amountBrl
        val mult = if (applyTariffMultiplier) {
            if (settings.tariffMultiplier.isFinite()) settings.tariffMultiplier.coerceIn(0.7, 2.0) else 1.0
        } else 1.0
        val converted = safeAmount * mult * settings.currency.rateFromBrl
        val raw = String.format(Locale.US, "%.2f", converted)
        val localized = if (settings.currency == CurrencyOption.BRL) raw.replace('.', ',') else raw
        return "${settings.currency.symbol} $localized"
    }

    fun formatArrivalClock(baseTimestampMs: Long, etaMinutes: Int, timeZoneId: String): String {
        val targetMs = baseTimestampMs + (etaMinutes.coerceAtLeast(0) * 60_000L)
        val tz = runCatching { TimeZone.getTimeZone(timeZoneId) }.getOrDefault(TimeZone.getDefault())
        val formatter = SimpleDateFormat("HH:mm", Locale.getDefault()).apply {
            timeZone = tz
        }
        return formatter.format(Date(targetMs))
    }

    fun shortTimeZoneLabel(timeZoneId: String): String =
        supportedTimeZones.find { it.first == timeZoneId }?.second ?: timeZoneId
}
