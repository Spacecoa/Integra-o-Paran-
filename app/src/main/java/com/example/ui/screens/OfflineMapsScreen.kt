package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.algorithms.RegionFormatters
import com.example.domain.model.CurrencyOption
import com.example.domain.model.DistanceUnit
import com.example.domain.model.OfflineMapRegion
import com.example.ui.LogisticsUiState
import kotlin.math.roundToInt

@Composable
fun OfflineMapsScreen(
    state: LogisticsUiState,
    onToggleOfflineMode: (Boolean) -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onSelectDistanceUnit: (DistanceUnit) -> Unit,
    onSelectCurrency: (CurrencyOption) -> Unit,
    onSelectTimeZone: (String) -> Unit,
    onSetTariffMultiplier: (Double) -> Unit,
    onDownloadRegion: (OfflineMapRegion) -> Unit,
    onDeleteRegion: (OfflineMapRegion) -> Unit,
    modifier: Modifier = Modifier
) {
    val downloadedCount = state.offlineRegions.count { it.isDownloaded }
    val totalCachedMb = state.offlineRegions.sumOf { it.cachedSizeMb }
    val regionSettings = state.regionSettings

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column {
                Text(
                    text = "Offline & Ajustes",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "$downloadedCount de ${state.offlineRegions.size} regiões em cache • ${"%.1f".format(totalCachedMb)} MB",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Clean Toggle Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Forçar Modo Offline", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                text = "Navega usando apenas tiles locais e grafo A*",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.offlineModeEnabled,
                            onCheckedChange = onToggleOfflineMode,
                            modifier = Modifier.testTag("offline_screen_switch")
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Modo Noturno", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(
                                text = "Tema escuro para operação noturna",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.darkThemeEnabled,
                            onCheckedChange = onToggleDarkTheme,
                            modifier = Modifier.testTag("dark_theme_switch")
                        )
                    }
                }
            }
        }

        // Phase 5: Regional Formatting, Distance Unit, Timezone & Tariff Card
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("regional_settings_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Configurações Regionais & Tarifas",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Distance Unit
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Unidade de Distância",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DistanceUnit.entries.forEach { unit ->
                                FilterChip(
                                    selected = regionSettings.distanceUnit == unit,
                                    onClick = { onSelectDistanceUnit(unit) },
                                    label = { Text("${unit.label} (${unit.speedLabel})", maxLines = 1, softWrap = false) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("unit_chip_${unit.name}")
                                )
                            }
                        }
                    }

                    // Currency
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Moeda de Exibição",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CurrencyOption.entries.forEach { curr ->
                                FilterChip(
                                    selected = regionSettings.currency == curr,
                                    onClick = { onSelectCurrency(curr) },
                                    label = { Text("${curr.code} (${curr.symbol})", maxLines = 1, softWrap = false) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("currency_chip_${curr.name}")
                                )
                            }
                        }
                    }

                    // Time Zone
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Fuso Horário do ETA",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RegionFormatters.supportedTimeZones.forEach { (tzId, label) ->
                                FilterChip(
                                    selected = regionSettings.timeZoneId == tzId,
                                    onClick = { onSelectTimeZone(tzId) },
                                    label = { Text(label, maxLines = 1, softWrap = false) },
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 48.dp)
                                        .testTag("tz_chip_${tzId}")
                                )
                            }
                        }
                    }

                    // Tariff Multiplier Slider
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Multiplicador Tarifário Regional",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "${"%.2f".format(regionSettings.tariffMultiplier)}x",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Slider(
                            value = regionSettings.tariffMultiplier.toFloat(),
                            onValueChange = { raw ->
                                val stepped = ((raw * 20f).roundToInt() / 20.0).coerceIn(0.7, 2.0)
                                onSetTariffMultiplier(stepped)
                            },
                            valueRange = 0.7f..2.0f,
                            modifier = Modifier.testTag("tariff_multiplier_slider")
                        )
                    }
                }
            }
        }

        if (state.proofsOfDelivery.isNotEmpty()) {
            item {
                Text(
                    text = "Comprovantes POD Recentes (${state.proofsOfDelivery.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(state.proofsOfDelivery.take(5), key = { it.id }) { pod ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${pod.orderCode} • ${pod.stopType.displayName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            val clock = RegionFormatters.formatArrivalClock(pod.timestampMs, 0, regionSettings.timeZoneId)
                            Text(
                                text = "Recebedor: ${pod.receiverName} • $clock",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val badges = buildList {
                            if (!pod.photoUri.isNullOrBlank()) add("Foto")
                            if (pod.hasSignature) add("Assinatura")
                        }.joinToString(" + ").ifBlank { "Confirmado" }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = badges,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Regiões Disponíveis",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        items(state.offlineRegions, key = { it.id }) { region ->
            OfflineRegionRowCard(
                region = region,
                onDownload = { onDownloadRegion(region) },
                onDelete = { onDeleteRegion(region) }
            )
        }
    }
}

@Composable
private fun OfflineRegionRowCard(
    region: OfflineMapRegion,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (region.isDownloaded) Icons.Default.OfflinePin else Icons.Default.Map,
                        contentDescription = null,
                        tint = if (region.isDownloaded) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Column {
                        Text(
                            text = region.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (region.isDownloaded) {
                                "${region.cachedTiles} tiles • ${"%.1f".format(region.cachedSizeMb)} MB salvos"
                            } else {
                                "${region.description} (~${"%.1f".format(region.estimatedSizeMb)} MB)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!region.isDownloading) {
                    if (region.isDownloaded) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("delete_region_${region.id}")
                        ) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "Remover pacote offline",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        FilledTonalButton(
                            onClick = onDownload,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("download_region_${region.id}")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Baixar")
                        }
                    }
                }
            }

            if (region.isDownloading) {
                LinearProgressIndicator(
                    progress = { region.downloadProgress },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
