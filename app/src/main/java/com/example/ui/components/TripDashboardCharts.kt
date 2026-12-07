package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.algorithms.DailyTripBucket
import com.example.domain.algorithms.RegionFormatters
import com.example.domain.algorithms.TripHistorySummary
import com.example.domain.model.RegionSettings
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Dashboard Summary section for Trip History visualizing:
 * 1) Delivery Success Rate (Recharts-style Donut / PieChart with SLA compliance breakdown).
 * 2) Average Delivery Time (Recharts-style Cartesian Area + Line Chart with dashed grid,
 *    SLA reference threshold line, and tap-to-inspect Tooltip).
 */
@Composable
fun TripDashboardSummarySection(
    summary: TripHistorySummary,
    regionSettings: RegionSettings,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
            .fillMaxWidth()
            .testTag("trip_history_dashboard_summary")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top KPI Totals Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                DashboardKpiColumn(
                    label = "Entregas",
                    value = "${summary.totalTrips}",
                    modifier = Modifier.weight(0.85f)
                )
                DashboardKpiColumn(
                    label = "Distância",
                    value = RegionFormatters.formatDistance(summary.totalDistanceKm, regionSettings),
                    modifier = Modifier.weight(1.05f)
                )
                DashboardKpiColumn(
                    label = "Custo Total",
                    value = RegionFormatters.formatCost(summary.totalCostBrl, regionSettings),
                    accentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1.1f)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Adaptive Dual Chart Dashboard Layout (side-by-side on tablets, stacked on phones)
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val wideLayout = maxWidth >= 560.dp
                if (wideLayout) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        DeliverySuccessRatePanel(
                            totalTrips = summary.totalTrips,
                            onTimeCount = summary.onTimeTripsCount,
                            delayedCount = summary.delayedTripsCount,
                            successRatePercent = summary.deliverySuccessRatePercent,
                            modifier = Modifier.weight(0.92f)
                        )
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(210.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant)
                        )
                        AverageDeliveryTimePanel(
                            buckets = summary.dailyTrend,
                            averageDeliveryTimeMin = summary.averageDeliveryTimeMin,
                            targetSlaMinutes = summary.targetSlaMinutes,
                            regionSettings = regionSettings,
                            modifier = Modifier.weight(1.28f)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        DeliverySuccessRatePanel(
                            totalTrips = summary.totalTrips,
                            onTimeCount = summary.onTimeTripsCount,
                            delayedCount = summary.delayedTripsCount,
                            successRatePercent = summary.deliverySuccessRatePercent,
                            modifier = Modifier.fillMaxWidth()
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        AverageDeliveryTimePanel(
                            buckets = summary.dailyTrend,
                            averageDeliveryTimeMin = summary.averageDeliveryTimeMin,
                            targetSlaMinutes = summary.targetSlaMinutes,
                            regionSettings = regionSettings,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DashboardKpiColumn(
    label: String,
    value: String,
    accentColor: Color? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = accentColor ?: MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DeliverySuccessRatePanel(
    totalTrips: Int,
    onTimeCount: Int,
    delayedCount: Int,
    successRatePercent: Double,
    modifier: Modifier = Modifier
) {
    val targetFraction = if (totalTrips > 0) (successRatePercent / 100.0).toFloat().coerceIn(0f, 1f) else 0f
    val animatedSuccessFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "success_rate_donut_sweep"
    )
    val roundedPct = successRatePercent.roundToInt().coerceIn(0, 100)

    val successColor = MaterialTheme.colorScheme.secondary
    val delayedColor = MaterialTheme.colorScheme.error
    val trackColor = MaterialTheme.colorScheme.surfaceContainer

    Column(
        modifier = modifier
            .semantics {
                contentDescription = if (totalTrips == 0) {
                    "Gráfico da taxa de sucesso sem entregas registradas"
                } else {
                    "Taxa de sucesso de entregas: $roundedPct por cento, com $onTimeCount no prazo e $delayedCount acima do SLA"
                }
            }
            .testTag("success_rate_rechart"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Taxa de Sucesso",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Cumprimento de SLA",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Surface(
                shape = CircleShape,
                color = if (totalTrips == 0) {
                    MaterialTheme.colorScheme.surfaceContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                }
            ) {
                Text(
                    text = if (totalTrips == 0) "0/0" else "$onTimeCount/$totalTrips no prazo",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (totalTrips == 0) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.secondary
                    },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier.size(104.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokePx = 13.dp.toPx()
                    val inset = strokePx / 2f
                    val arcSize = Size(size.width - strokePx, size.height - strokePx)
                    val topLeft = Offset(inset, inset)
                    val ringStroke = Stroke(width = strokePx, cap = StrokeCap.Butt)

                    // Base track
                    drawArc(
                        color = trackColor,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = ringStroke
                    )

                    if (totalTrips > 0) {
                        val gapDeg = if (animatedSuccessFraction in 0.02f..0.98f) 4f else 0f
                        val successSweep = (360f * animatedSuccessFraction - gapDeg).coerceAtLeast(0f)
                        val delayedSweep = (360f * (1f - animatedSuccessFraction) - gapDeg).coerceAtLeast(0f)

                        if (successSweep > 0.5f) {
                            drawArc(
                                color = successColor,
                                startAngle = -90f + gapDeg / 2f,
                                sweepAngle = successSweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = ringStroke
                            )
                        }
                        if (delayedSweep > 0.5f) {
                            drawArc(
                                color = delayedColor,
                                startAngle = -90f + 360f * animatedSuccessFraction + gapDeg / 2f,
                                sweepAngle = delayedSweep,
                                useCenter = false,
                                topLeft = topLeft,
                                size = arcSize,
                                style = ringStroke
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (totalTrips == 0) "--%" else "$roundedPct%",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Sucesso",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LegendMetricRow(
                    dotColor = successColor,
                    label = "No prazo (SLA)",
                    count = onTimeCount,
                    total = totalTrips
                )
                LegendMetricRow(
                    dotColor = delayedColor,
                    label = "Acima do SLA",
                    count = delayedCount,
                    total = totalTrips
                )
            }
        }
    }
}

@Composable
private fun LegendMetricRow(
    dotColor: Color,
    label: String,
    count: Int,
    total: Int
) {
    val pct = if (total > 0) ((count * 100.0) / total).roundToInt() else 0
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = if (total > 0) "$count ($pct%)" else "0",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun AverageDeliveryTimePanel(
    buckets: List<DailyTripBucket>,
    averageDeliveryTimeMin: Double,
    targetSlaMinutes: Double,
    regionSettings: RegionSettings,
    modifier: Modifier = Modifier
) {
    var selectedIndex by remember(buckets) {
        mutableStateOf(buckets.lastIndex.takeIf { it >= 0 })
    }

    val lineColor = MaterialTheme.colorScheme.tertiary
    val slaColor = MaterialTheme.colorScheme.secondary
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val nodeSurface = MaterialTheme.colorScheme.surface

    val maxDataMin = remember(buckets, targetSlaMinutes) {
        val peakData = buckets.maxOfOrNull { it.avgDurationMin } ?: 0.0
        val ref = maxOf(peakData, targetSlaMinutes, 20.0)
        ceil((ref * 1.18) / 10.0) * 10.0
    }

    val revealProgress by animateFloatAsState(
        targetValue = if (buckets.isNotEmpty()) 1f else 0f,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "avg_time_line_reveal"
    )

    Column(
        modifier = modifier
            .semantics {
                contentDescription = if (buckets.isEmpty()) {
                    "Gráfico de tempo médio de entrega sem dados no período"
                } else {
                    "Tempo médio de entrega: ${averageDeliveryTimeMin.roundToInt()} minutos em ${buckets.size} períodos"
                }
            }
            .testTag("avg_delivery_time_rechart"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Tempo Médio de Entrega",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Meta média SLA: ${targetSlaMinutes.roundToInt()} min",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = if (buckets.isEmpty()) "-- min" else "${"%.1f".format(averageDeliveryTimeMin)} min",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = lineColor
            )
        }

        if (buckets.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(106.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "Conclua ou ajuste o filtro para visualizar a curva de tempo médio.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            // Recharts-style interactive Tooltip banner for the active/selected day point
            val activeBucket = selectedIndex?.let { buckets.getOrNull(it) } ?: buckets.last()
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("avg_delivery_time_tooltip")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${activeBucket.label} • ${activeBucket.tripCount} entrega(s)",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${activeBucket.avgDurationMin.roundToInt()} min • ${RegionFormatters.formatCost(activeBucket.totalCostBrl, regionSettings)}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = lineColor
                    )
                }
            }

            // Cartesian Grid + Y-axis labels + Recharts-style Area & Line Canvas
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Y-axis ticks column
                Column(
                    modifier = Modifier
                        .width(34.dp)
                        .fillMaxHeight()
                        .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = "${maxDataMin.roundToInt()}m",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${(maxDataMin / 2.0).roundToInt()}m",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "0m",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pointerInput(buckets) {
                            detectTapGestures { offset ->
                                if (buckets.size == 1) {
                                    selectedIndex = 0
                                } else {
                                    val padX = 12.dp.toPx()
                                    val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
                                    val normalized = ((offset.x - padX) / usableW).coerceIn(0f, 1f)
                                    selectedIndex = (normalized * (buckets.size - 1)).roundToInt()
                                        .coerceIn(0, buckets.lastIndex)
                                }
                            }
                        }
                ) {
                    val padX = 12.dp.toPx()
                    val padY = 8.dp.toPx()
                    val chartW = (size.width - padX * 2f).coerceAtLeast(1f)
                    val chartH = (size.height - padY * 2f).coerceAtLeast(1f)
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)

                    // CartesianGrid horizontal dashed guidelines (0%, 50%, 100%)
                    listOf(0f, 0.5f, 1f).forEach { frac ->
                        val y = padY + chartH * frac
                        drawLine(
                            color = gridColor,
                            start = Offset(padX, y),
                            end = Offset(padX + chartW, y),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = if (frac < 1f) dashEffect else null
                        )
                    }

                    // Reference SLA threshold line
                    val slaRatio = (targetSlaMinutes / maxDataMin).toFloat().coerceIn(0f, 1f)
                    val slaY = padY + chartH * (1f - slaRatio)
                    drawLine(
                        color = slaColor.copy(alpha = 0.65f),
                        start = Offset(padX, slaY),
                        end = Offset(padX + chartW, slaY),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = dashEffect
                    )

                    val points = buckets.mapIndexed { idx, bucket ->
                        val x = if (buckets.size == 1) {
                            padX + chartW / 2f
                        } else {
                            padX + chartW * (idx.toFloat() / buckets.lastIndex.toFloat())
                        }
                        val valRatio = (bucket.avgDurationMin / maxDataMin).toFloat().coerceIn(0f, 1f)
                        val y = padY + chartH * (1f - valRatio * revealProgress)
                        Offset(x, y)
                    }

                    if (points.size >= 2) {
                        val linePath = Path().apply {
                            moveTo(points.first().x, points.first().y)
                            for (i in 0 until points.lastIndex) {
                                val p0 = points[i]
                                val p1 = points[i + 1]
                                val midX = (p0.x + p1.x) / 2f
                                cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                            }
                        }

                        val areaPath = Path().apply {
                            addPath(linePath)
                            lineTo(points.last().x, padY + chartH)
                            lineTo(points.first().x, padY + chartH)
                            close()
                        }

                        drawPath(
                            path = areaPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    lineColor.copy(alpha = 0.24f),
                                    lineColor.copy(alpha = 0.02f)
                                ),
                                startY = padY,
                                endY = padY + chartH
                            )
                        )

                        drawPath(
                            path = linePath,
                            color = lineColor,
                            style = Stroke(
                                width = 2.6.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    } else if (points.size == 1) {
                        val pt = points.first()
                        drawLine(
                            color = lineColor.copy(alpha = 0.4f),
                            start = Offset(pt.x, padY + chartH),
                            end = pt,
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // Active dot nodes
                    points.forEachIndexed { idx, pt ->
                        val isSelected = idx == (selectedIndex ?: points.lastIndex)
                        if (isSelected) {
                            drawCircle(
                                color = lineColor.copy(alpha = 0.22f),
                                radius = 7.5.dp.toPx(),
                                center = pt
                            )
                        }
                        drawCircle(
                            color = nodeSurface,
                            radius = if (isSelected) 4.8.dp.toPx() else 3.8.dp.toPx(),
                            center = pt
                        )
                        drawCircle(
                            color = lineColor,
                            radius = if (isSelected) 3.4.dp.toPx() else 2.5.dp.toPx(),
                            center = pt
                        )
                    }
                }
            }

            // X-axis date labels + Legend
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 40.dp),
                horizontalArrangement = if (buckets.size == 1) Arrangement.Center else Arrangement.SpaceBetween
            ) {
                buckets.forEachIndexed { idx, bucket ->
                    val isSelected = idx == (selectedIndex ?: buckets.lastIndex)
                    Text(
                        text = bucket.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) lineColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
