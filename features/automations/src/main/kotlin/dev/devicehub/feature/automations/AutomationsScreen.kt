package dev.devicehub.feature.automations

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.devicehub.core.designsystem.DevIcons
import dev.devicehub.core.designsystem.components.DhCard
import dev.devicehub.core.designsystem.components.EmptyState
import dev.devicehub.core.designsystem.components.InlineBanner
import dev.devicehub.core.designsystem.components.SectionHeader
import dev.devicehub.core.designsystem.components.SurfaceChip
import dev.devicehub.core.util.Formatters
import dev.devicehub.domain.model.Automation
import dev.devicehub.domain.model.AutomationAction
import dev.devicehub.domain.model.AutomationActionType
import dev.devicehub.domain.model.AutomationDraft
import dev.devicehub.domain.model.AutomationTrigger
import dev.devicehub.domain.model.AutomationTriggerType

@Composable
fun AutomationsScreen(
    modifier: Modifier = Modifier,
    viewModel: AutomationsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showEditor by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(18.dp))
        SectionHeader(
            title = "Automatisations",
            subtitle = "${state.automations.count { it.enabled }} active(s)",
            trailing = {
                Button(onClick = { showEditor = true }) {
                    Icon(DevIcons.plus, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Nouvelle")
                }
            },
        )
        Spacer(Modifier.height(12.dp))

        state.message?.let {
            InlineBanner(text = it)
            Spacer(Modifier.height(10.dp))
        }

        if (state.automations.isEmpty()) {
            EmptyState(
                title = "Aucune automatisation",
                message = "Les règles sont évaluées localement à chaque événement réseau. " +
                    "Un webhook, une notification ou un favori automatique, sans cloud.",
                painter = DevIcons.workflow,
                action = {
                    Button(onClick = { showEditor = true }) { Text("Créer une règle") }
                },
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.automations, key = { it.id }) { automation ->
                    AutomationCard(
                        automation = automation,
                        devices = state.devices,
                        onToggle = { viewModel.toggle(automation) },
                        onRun = { viewModel.runOnce(automation) },
                        onDelete = { viewModel.delete(automation) },
                    )
                }
            }
        }
    }

    if (showEditor) {
        AutomationEditorDialog(
            devices = state.devices,
            busy = state.busy,
            onDismiss = { showEditor = false },
            onCreate = { draft ->
                viewModel.create(draft)
                showEditor = false
            },
        )
    }
}

@Composable
private fun AutomationCard(
    automation: Automation,
    devices: List<dev.devicehub.domain.model.Device>,
    onToggle: () -> Unit,
    onRun: () -> Unit,
    onDelete: () -> Unit,
) {
    DhCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = automation.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = describeTrigger(automation.trigger, devices),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = describeAction(automation.action),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
                val lastFiredAt = automation.lastFiredAt
                if (lastFiredAt != null) {
                    Text(
                        text = "Dernière exécution ${Formatters.relativeTime(lastFiredAt)} " +
                            "· ${automation.fireCount} fois",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(checked = automation.enabled, onCheckedChange = { onToggle() })
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onRun) {
                Icon(DevIcons.zap, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Exécuter")
            }
            TextButton(onClick = onDelete) {
                Icon(DevIcons.trash, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Supprimer")
            }
        }
    }
}

@Composable
private fun AutomationEditorDialog(
    devices: List<dev.devicehub.domain.model.Device>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (AutomationDraft) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var triggerType by remember { mutableStateOf(AutomationTriggerType.DEVICE_ONLINE) }
    var triggerDeviceId by remember { mutableStateOf<String?>(null) }
    var actionType by remember { mutableStateOf(AutomationActionType.NOTIFY) }
    var webhookUrl by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var validation by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nouvelle automatisation") },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nom de la règle") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Text("Déclencheur", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AutomationTriggerType.entries.take(3).forEach { type ->
                        SurfaceChip(
                            text = triggerLabel(type),
                            selected = triggerType == type,
                            onClick = { triggerType = type },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SurfaceChip(
                        text = "Nouvel appareil",
                        selected = triggerType == AutomationTriggerType.NEW_DEVICE_DISCOVERED,
                        onClick = { triggerType = AutomationTriggerType.NEW_DEVICE_DISCOVERED },
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text("Appareil concerné", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SurfaceChip(
                        text = "Tous",
                        selected = triggerDeviceId == null,
                        onClick = { triggerDeviceId = null },
                    )
                    devices.take(3).forEach { device ->
                        SurfaceChip(
                            text = device.name.take(14),
                            selected = triggerDeviceId == device.id,
                            onClick = { triggerDeviceId = device.id },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Action", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AutomationActionType.entries.forEach { type ->
                        SurfaceChip(
                            text = actionLabel(type),
                            selected = actionType == type,
                            onClick = { actionType = type },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (actionType == AutomationActionType.WEBHOOK) {
                    OutlinedTextField(
                        value = webhookUrl,
                        onValueChange = { webhookUrl = it },
                        label = { Text("URL du webhook (http/https)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (actionType == AutomationActionType.NOTIFY) {
                    OutlinedTextField(
                        value = message,
                        onValueChange = { message = it },
                        label = { Text("Message de la notification") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                validation?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    val draft = AutomationDraft(
                        name = name,
                        trigger = AutomationTrigger(triggerType, triggerDeviceId),
                        action = AutomationAction(
                            type = actionType,
                            webhookUrl = webhookUrl.takeIf { actionType == AutomationActionType.WEBHOOK },
                            message = message.takeIf { actionType == AutomationActionType.NOTIFY && it.isNotBlank() },
                        ),
                    )
                    val errors = draft.validate()
                    if (errors.isEmpty()) {
                        onCreate(draft)
                    } else {
                        validation = errors.joinToString(" ")
                    }
                },
            ) { Text(if (busy) "Création…" else "Créer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

private fun triggerLabel(type: AutomationTriggerType): String = when (type) {
    AutomationTriggerType.DEVICE_ONLINE -> "En ligne"
    AutomationTriggerType.DEVICE_OFFLINE -> "Hors ligne"
    AutomationTriggerType.HEALTH_DEGRADED -> "Latence élevée"
    AutomationTriggerType.NEW_DEVICE_DISCOVERED -> "Nouveau"
}

private fun actionLabel(type: AutomationActionType): String = when (type) {
    AutomationActionType.NOTIFY -> "Notifier"
    AutomationActionType.WEBHOOK -> "Webhook"
    AutomationActionType.MARK_FAVORITE -> "Favori"
}
