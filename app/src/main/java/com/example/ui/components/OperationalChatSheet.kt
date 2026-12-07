package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Login
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.remote.OperationalChatMessage
import com.example.domain.algorithms.RegionFormatters
import com.example.domain.model.RegionSettings

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OperationalChatSheet(
    messages: List<OperationalChatMessage>,
    activeCourierName: String,
    userEmail: String?,
    isGoogleSignedIn: Boolean,
    isCloudSynced: Boolean,
    cloudSyncError: String?,
    regionSettings: RegionSettings,
    onSendMessage: (senderRole: String, body: String) -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    var messageText by remember { mutableStateOf("") }
    var senderRole by remember { mutableStateOf("MOTORISTA") }

    val quickReplies = remember {
        listOf(
            "Cheguei no ponto de coleta",
            "Trânsito intenso na avenida",
            "Aguardando recebedor no local",
            "Entrega finalizada com POD"
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 8.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Central Operacional",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isCloudSynced) Icons.Default.CloudDone else Icons.Default.CloudQueue,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = if (isCloudSynced) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (isGoogleSignedIn) {
                                userEmail ?: activeCourierName
                            } else {
                                "$activeCourierName • Modo Teste Local"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (isGoogleSignedIn) {
                    TextButton(
                        onClick = onSignOut,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("cloud_sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Sair")
                    }
                } else {
                    TextButton(
                        onClick = onSignIn,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("cloud_sign_in_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Login,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Conectar Google")
                    }
                }
            }

            if (cloudSyncError != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = cloudSyncError,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // Role Selector (Driver vs Dispatch Central)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("MOTORISTA" to "Como Motorista", "CENTRAL" to "Como Central").forEach { (role, label) ->
                    FilterChip(
                        selected = senderRole == role,
                        onClick = { senderRole = role },
                        label = { Text(label) },
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 48.dp)
                    )
                }
            }

            // Messages Stream
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
            ) {
                if (messages.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isGoogleSignedIn) {
                                "Nenhuma mensagem enviada. Use os atalhos abaixo para iniciar o canal em nuvem."
                            } else {
                                "Modo de teste local ativo. Use os atalhos abaixo para testar mensagens sem login Google."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(messages, key = { it.id.ifBlank { "${it.senderName}_${it.body}" } }) { msg ->
                            val isDriver = msg.senderRole == "MOTORISTA"
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = if (isDriver) Alignment.End else Alignment.Start
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (isDriver) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    },
                                    border = if (isDriver) {
                                        null
                                    } else {
                                        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    }
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                        val timeMs = msg.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                                        val clock = RegionFormatters.formatArrivalClock(timeMs, 0, regionSettings.timeZoneId)
                                        Text(
                                            text = "${msg.senderName} • $clock",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = msg.body,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Quick Replies
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                quickReplies.forEach { preset ->
                    AssistChip(
                        onClick = { onSendMessage(senderRole, preset) },
                        label = { Text(preset, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    )
                }
            }

            // Message Input Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = messageText,
                    onValueChange = { if (it.length <= 280) messageText = it },
                    placeholder = { Text("Mensagem para a frota...") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ops_chat_input")
                )
                FilledIconButton(
                    onClick = {
                        val trimmed = messageText.trim()
                        if (trimmed.isNotEmpty()) {
                            onSendMessage(senderRole, trimmed)
                            messageText = ""
                        }
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("ops_chat_send_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar mensagem")
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}
