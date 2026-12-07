package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.algorithms.RegionFormatters
import com.example.domain.model.RouteObjective
import com.example.domain.model.StopType
import com.example.ui.LogisticsUiState

@Composable
fun RouteOptimizerScreen(
    state: LogisticsUiState,
    onSelectObjective: (RouteObjective) -> Unit,
    onToggle2Opt: (Boolean) -> Unit,
    onApplyToMap: () -> Unit,
    modifier: Modifier = Modifier
) {
    val plan = state.routePlan

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Rotas",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Otimização A* + 2-Opt para ${state.activeCourier?.name ?: "unidade ativa"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Hero Savings Card (Clear Focal Point)
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "${RegionFormatters.formatDistance(plan.totalDistanceKm, state.regionSettings)} • ${plan.totalDurationMin} min",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (plan.distanceSavedKm > 0.1) {
                                    "Economia de ${RegionFormatters.formatDistance(plan.distanceSavedKm, state.regionSettings)} vs ordem simples"
                                } else {
                                    "Sequência já no menor percurso"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (plan.efficiencyGainPercent > 0) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    text = "-${plan.efficiencyGainPercent}%",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    // Clean Objective Selector Pills
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        RouteObjective.entries.forEach { obj ->
                            val selected = obj == state.routeObjective
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectObjective(obj) },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("objective_${obj.name}"),
                                label = {
                                    Text(
                                        text = obj.displayName,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Otimização 2-Opt", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Reordena paradas respeitando Coleta → Entrega",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.use2OptOptimization,
                            onCheckedChange = onToggle2Opt,
                            modifier = Modifier.testTag("toggle_2opt_switch")
                        )
                    }

                    Button(
                        onClick = onApplyToMap,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("apply_route_to_map_button")
                    ) {
                        Text("Ver Rota no Mapa", style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }

        // Clean Uber-style Vertical Stop Timeline
        item {
            Text(
                text = "Itinerário (${plan.stops.size} paradas)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (plan.stops.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Nenhuma parada pendente para este entregador.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }
        } else {
            itemsIndexed(plan.stops, key = { _, s -> s.id }) { index, stop ->
                val segment = plan.segments.getOrNull(index)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Left ETA column
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(46.dp)
                        ) {
                            Text(
                                text = "${stop.etaMinutes}m",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "#${stop.sequenceIndex}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        // Uber/99 Pickup circle or Dropoff square
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .then(
                                    if (stop.stopType == StopType.COLETA) {
                                        Modifier
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.secondary)
                                    } else {
                                        Modifier.background(MaterialTheme.colorScheme.onSurface)
                                    }
                                )
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stop.addressLabel,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "${stop.stopType.displayName} • ${stop.clientName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (segment != null) {
                                Text(
                                    text = "${segment.roadSummary} • ${RegionFormatters.formatDistance(segment.distanceKm, state.regionSettings)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (stop.isOfflineCovered) {
                            Icon(
                                imageVector = Icons.Default.OfflinePin,
                                contentDescription = "Coberto offline",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
