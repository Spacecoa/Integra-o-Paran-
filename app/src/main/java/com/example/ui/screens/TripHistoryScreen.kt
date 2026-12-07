package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.algorithms.RegionFormatters
import com.example.domain.algorithms.TripHistoryAnalytics
import com.example.domain.model.Courier
import com.example.domain.model.DeliveryOrder
import com.example.domain.model.HistoryPeriodFilter
import com.example.domain.model.ProofOfDeliveryRecord
import com.example.domain.model.RegionSettings
import com.example.domain.model.VehicleType
import com.example.ui.LogisticsUiState
import com.example.ui.components.TripDashboardSummarySection

@Composable
fun TripHistoryScreen(
    state: LogisticsUiState,
    modifier: Modifier = Modifier
) {
    var selectedPeriod by remember { mutableStateOf(HistoryPeriodFilter.ALL) }
    var filterByActiveCourier by remember { mutableStateOf(false) }

    val activeCourier = state.activeCourier
    val courierMap = remember(state.couriers) { state.couriers.associateBy { it.id } }
    val courierVehicleMap = remember(state.couriers) { state.couriers.associate { it.id to it.vehicleType } }
    val podByOrderId = remember(state.proofsOfDelivery) {
        state.proofsOfDelivery.groupBy { it.orderId }
    }

    val summary = remember(
        state.orders,
        selectedPeriod,
        filterByActiveCourier,
        state.activeCourierId,
        state.regionSettings.timeZoneId,
        courierVehicleMap
    ) {
        TripHistoryAnalytics.summarize(
            allOrders = state.orders,
            periodFilter = selectedPeriod,
            courierFilterId = if (filterByActiveCourier) state.activeCourierId else null,
            timeZoneId = state.regionSettings.timeZoneId,
            courierVehicleMap = courierVehicleMap
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("trip_history_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Histórico",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (summary.totalTrips == 0) {
                        "Acompanhe entregas concluídas, rotas e custos"
                    } else {
                        "${summary.totalTrips} viagem(ns) concluída(s) • Média ${RegionFormatters.formatCost(summary.averageCostBrl, state.regionSettings)}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Period + Active Courier Filter Chips
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HistoryPeriodFilter.entries.forEach { period ->
                    FilterChip(
                        selected = selectedPeriod == period,
                        onClick = { selectedPeriod = period },
                        label = { Text(period.label, maxLines = 1, softWrap = false) },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("history_filter_${period.name}")
                    )
                }

                if (activeCourier != null) {
                    FilterChip(
                        selected = filterByActiveCourier,
                        onClick = { filterByActiveCourier = !filterByActiveCourier },
                        label = {
                            Text(
                                text = "Só ${activeCourier.name.substringBefore(" ")}",
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("history_courier_filter_chip")
                    )
                }
            }
        }

        // Dashboard Summary Section (Delivery Success Rate + Average Delivery Time charts)
        item {
            TripDashboardSummarySection(
                summary = summary,
                regionSettings = state.regionSettings
            )
        }

        if (summary.trips.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("trip_history_empty_state")
                ) {
                    Column(
                        modifier = Modifier.padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(38.dp)
                        )
                        Text(
                            text = "Nenhuma entrega neste período",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Conclua corridas no mapa ou ajuste o filtro acima para acompanhar seu desempenho.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (selectedPeriod != HistoryPeriodFilter.ALL || filterByActiveCourier) {
                            OutlinedButton(
                                onClick = {
                                    selectedPeriod = HistoryPeriodFilter.ALL
                                    filterByActiveCourier = false
                                },
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("trip_history_clear_filters_button")
                            ) {
                                Text("Mostrar todo o histórico")
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Text(
                    text = "Entregas Concluídas (${summary.totalTrips})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            items(summary.trips, key = { it.id }) { order ->
                val courier = order.assignedCourierId?.let { courierMap[it] }
                val pods = podByOrderId[order.id].orEmpty()
                CompletedTripCard(
                    order = order,
                    courier = courier,
                    pods = pods,
                    regionSettings = state.regionSettings
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun CompletedTripCard(
    order: DeliveryOrder,
    courier: Courier?,
    pods: List<ProofOfDeliveryRecord>,
    regionSettings: RegionSettings
) {
    var expanded by remember { mutableStateOf(false) }

    val vehicleType = courier?.vehicleType ?: VehicleType.MOTO_EXPRESS
    val distKm = TripHistoryAnalytics.resolveOrderDistanceKm(order)
    val costBrl = TripHistoryAnalytics.resolveOrderTotalCostBrl(order, vehicleType)
    val durationMin = TripHistoryAnalytics.resolveOrderDurationMin(order, vehicleType)
    val isWithinSla = TripHistoryAnalytics.isOrderWithinSla(order, durationMin)
    val routeSummary = TripHistoryAnalytics.resolveOrderRouteSummary(order)
    val dateLabel = remember(order.completedAtMs, regionSettings.timeZoneId) {
        TripHistoryAnalytics.formatTripDate(order.completedAtMs, regionSettings.timeZoneId)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .testTag("trip_history_card_${order.code}")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Date + Order code + Total Cost
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Entrega concluída",
                            tint = if (isWithinSla) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "${order.code} • ${order.clientName}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "$dateLabel • $durationMin min",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = RegionFormatters.formatCost(costBrl, regionSettings),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    Text(
                        text = RegionFormatters.formatDistance(distKm, regionSettings),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Route summary
            Text(
                text = routeSummary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (expanded) 3 else 1,
                overflow = TextOverflow.Ellipsis
            )

            // Footer metadata + Expand chevron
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
                    Text(
                        text = courier?.let { "${it.name} (${it.vehicleType.displayName})" }
                            ?: "Frota RotaGrid",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (pods.isNotEmpty()) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Verified,
                                    contentDescription = "Comprovante POD registrado",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "POD",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                Icon(
                    imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "Recolher detalhes" else "Ver detalhes da entrega",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary)
                            )
                            Box(
                                modifier = Modifier
                                    .width(1.5.dp)
                                    .height(16.dp)
                                    .background(MaterialTheme.colorScheme.outline)
                            )
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(MaterialTheme.colorScheme.onSurface)
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Coleta: ${order.pickupLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Destino: ${order.dropoffLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Text(
                        text = "Peso: ${"%.1f".format(order.weightKg)} kg • SLA: ${order.urgency.displayName}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    pods.firstOrNull()?.let { latestPod ->
                        Text(
                            text = "Recebedor (POD): ${latestPod.receiverName}" +
                                (if (latestPod.hasSignature) " • Assinado" else "") +
                                (if (!latestPod.photoUri.isNullOrBlank()) " • Foto anexada" else ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
        }
    }
}
