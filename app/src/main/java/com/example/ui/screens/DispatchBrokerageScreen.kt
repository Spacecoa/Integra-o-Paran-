package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.algorithms.OfflineRoadRouter
import com.example.domain.algorithms.RegionFormatters
import com.example.domain.model.DeliveryOrder
import com.example.domain.model.DispatchMatchCandidate
import com.example.domain.model.OrderUrgency
import com.example.domain.model.RegionSettings
import com.example.ui.LogisticsUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DispatchBrokerageScreen(
    state: LogisticsUiState,
    onAssignOrder: (DeliveryOrder, String) -> Unit,
    onAutoDispatchAll: () -> Unit,
    onCreateOrder: (clientName: String, pickupId: String, dropoffId: String, weightKg: Double, urgency: OrderUrgency) -> Unit,
    modifier: Modifier = Modifier
) {
    var showCreateSheet by remember { mutableStateOf(false) }

    val groupedMatches = remember(state.dispatchCandidates) {
        state.dispatchCandidates.groupBy { it.order.id }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreateSheet = true },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("create_order_fab"),
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text("Novo Pedido") }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Clean Header + Single Auto-Dispatch Action
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Pedidos",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${state.pendingOrders.size} aguardando • ${state.couriers.size} ativos",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    OutlinedButton(
                        onClick = onAutoDispatchAll,
                        enabled = state.pendingOrders.isNotEmpty(),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("auto_dispatch_button")
                    ) {
                        Icon(
                            Icons.Default.Bolt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Auto-Despacho")
                    }
                }
            }

            if (state.pendingOrders.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(40.dp)
                            )
                            Text(
                                text = "Tudo despachado",
                                style = MaterialTheme.typography.titleLarge
                            )
                            Text(
                                text = "Crie um novo pedido no botão + para testar o matching inteligente.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(state.pendingOrders, key = { it.id }) { order ->
                    val candidates = groupedMatches[order.id].orEmpty()
                    UberStyleOfferCard(
                        order = order,
                        candidates = candidates,
                        regionSettings = state.regionSettings,
                        onAssign = { courierId -> onAssignOrder(order, courierId) }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(76.dp)) }
        }
    }

    if (showCreateSheet) {
        CreateOrderBottomSheet(
            onDismiss = { showCreateSheet = false },
            onConfirm = { name, pickupId, dropoffId, weight, urgency ->
                onCreateOrder(name, pickupId, dropoffId, weight, urgency)
                showCreateSheet = false
            }
        )
    }
}

@Composable
private fun UberStyleOfferCard(
    order: DeliveryOrder,
    candidates: List<DispatchMatchCandidate>,
    regionSettings: RegionSettings,
    onAssign: (String) -> Unit
) {
    var expandedDetails by remember { mutableStateOf(false) }
    val best = candidates.firstOrNull()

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
            // Level 1: Hero Payout + Urgency + Match Score
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = RegionFormatters.formatCost(order.payoutBrl, regionSettings),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (order.urgency != OrderUrgency.NORMAL) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (order.urgency == OrderUrgency.CRITICO) {
                                MaterialTheme.colorScheme.errorContainer
                            } else {
                                MaterialTheme.colorScheme.tertiaryContainer
                            }
                        ) {
                            Text(
                                text = order.urgency.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (order.urgency == OrderUrgency.CRITICO) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (best != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "${best.breakdown.totalScore}% match",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            // Level 2: Uber/99 Vertical Pickup -> Dropoff Connector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondary)
                    )
                    Box(
                        modifier = Modifier
                            .width(2.dp)
                            .height(22.dp)
                            .background(MaterialTheme.colorScheme.outline)
                    )
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(MaterialTheme.colorScheme.onSurface)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = order.pickupLabel,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = order.dropoffLabel,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Text(
                    text = "${"%.1f".format(order.weightKg)} kg",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Level 3: Recommended Courier + 1-Tap Dispatch CTA
            if (best != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = best.courier.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${best.courier.vehicleType.displayName} • ${best.breakdown.estimatedPickupEtaMin} min",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        onClick = { onAssign(best.courier.id) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("assign_${order.id}_${best.courier.id}")
                    ) {
                        Text("Despachar")
                    }
                }

                // Level 4: Progressive Disclosure for Algorithm Transparency
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { expandedDetails = !expandedDetails }
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (expandedDetails) "Ocultar critérios do algoritmo" else "Ver score do algoritmo e opções",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Icon(
                        imageVector = if (expandedDetails) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = "Ver detalhes",
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                AnimatedVisibility(visible = expandedDetails) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        val bd = best.breakdown
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FactorChip("Proxim.", "${bd.proximityScore}/35", Modifier.weight(1f))
                            FactorChip("Lote", "${bd.poolingSynergyScore}/25", Modifier.weight(1f))
                            FactorChip("Carga", "${bd.capacityFitScore}/15", Modifier.weight(1f))
                            FactorChip("Offline", "${bd.offlineReadinessScore}/10", Modifier.weight(1f))
                        }
                        Text(
                            text = bd.rationale,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        // Alternative runner-up courier
                        candidates.drop(1).forEach { alt ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${alt.courier.name} (${alt.breakdown.totalScore}% • ${alt.breakdown.estimatedPickupEtaMin} min)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(
                                    onClick = { onAssign(alt.courier.id) },
                                    modifier = Modifier.testTag("assign_${order.id}_${alt.courier.id}")
                                ) {
                                    Text("Escolher")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FactorChip(label: String, score: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(score, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreateOrderBottomSheet(
    onDismiss: () -> Unit,
    onConfirm: (String, String, String, Double, OrderUrgency) -> Unit
) {
    val hubs = remember { OfflineRoadRouter.nodes }
    var clientName by remember { mutableStateOf("Mercado Central") }
    var pickupIndex by remember { mutableIntStateOf(0) }
    var dropoffIndex by remember { mutableIntStateOf(6) }
    var weightKgText by remember { mutableStateOf("6.0") }
    var urgency by remember { mutableStateOf(OrderUrgency.EXPRESSO) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Novo Pedido",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            OutlinedTextField(
                value = clientName,
                onValueChange = { clientName = it },
                label = { Text("Cliente") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            val parsedWeight = weightKgText.replace(",", ".").toDoubleOrNull()
            val weightInvalid = parsedWeight == null || parsedWeight !in 0.5..1200.0

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        var next = (pickupIndex + 1) % hubs.size
                        if (next == dropoffIndex) next = (next + 1) % hubs.size
                        pickupIndex = next
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = "Coleta: ${hubs[pickupIndex].name.substringBefore(" /")}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = {
                        var next = (dropoffIndex + 1) % hubs.size
                        if (next == pickupIndex) next = (next + 1) % hubs.size
                        dropoffIndex = next
                    },
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                ) {
                    Text(
                        text = "Destino: ${hubs[dropoffIndex].name.substringBefore(" /")}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            OutlinedTextField(
                value = weightKgText,
                onValueChange = { weightKgText = it },
                label = { Text("Peso (kg)") },
                isError = weightInvalid,
                supportingText = if (weightInvalid) {
                    { Text("Informe um peso entre 0,5 e 1200 kg") }
                } else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OrderUrgency.entries.forEach { level ->
                    FilterChip(
                        selected = urgency == level,
                        onClick = { urgency = level },
                        label = { Text(level.displayName, maxLines = 1, softWrap = false) },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                    )
                }
            }

            Button(
                onClick = {
                    val weight = parsedWeight ?: 5.0
                    onConfirm(
                        clientName,
                        hubs[pickupIndex].id,
                        hubs[dropoffIndex].id,
                        weight.coerceIn(0.5, 1200.0),
                        urgency
                    )
                },
                enabled = !weightInvalid && clientName.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("confirm_new_order_button")
            ) {
                Text("Publicar Pedido", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
