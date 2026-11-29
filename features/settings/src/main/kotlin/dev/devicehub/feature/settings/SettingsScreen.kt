package dev.devicehub.feature.settings

import android.content.Intent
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.devicehub.core.designsystem.DevIcons
import dev.devicehub.core.designsystem.components.AccentDivider
import dev.devicehub.core.designsystem.components.BannerTone
import dev.devicehub.core.designsystem.components.DhCard
import dev.devicehub.core.designsystem.components.DhLabel
import dev.devicehub.core.designsystem.components.IconTile
import dev.devicehub.core.designsystem.components.InlineBanner
import dev.devicehub.core.designsystem.components.KeyValueRow
import dev.devicehub.core.designsystem.components.SectionHeader
import dev.devicehub.core.designsystem.components.StatusPill
import dev.devicehub.core.designsystem.components.SurfaceChip
import dev.devicehub.core.designsystem.theme.DeviceHubTheme
import dev.devicehub.core.util.Formatters
import dev.devicehub.domain.model.PluginRecord
import dev.devicehub.domain.model.ThemeMode
import dev.devicehub.domain.repository.CompanionServerStatus

@Composable
fun SettingsScreen(
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showPluginDialog by remember { mutableStateOf(false) }
    val semantic = DeviceHubTheme.semantic

    LaunchedEffect(Unit) { viewModel.refreshPairings() }

    LaunchedEffect(state.openUrl) {
        val url = state.openUrl ?: return@LaunchedEffect
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
        viewModel.consumeUrl()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { SectionHeader(title = "Paramètres", subtitle = "Confidentialité, réseau et plugins") }

        state.message?.let { message ->
            item { InlineBanner(text = message) }
        }

        item {
            DhCard {
                DhLabel("Apparence")
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        SurfaceChip(
                            text = Formatters.themeLabel(mode),
                            selected = state.settings.themeMode == mode,
                            onClick = { viewModel.setTheme(mode) },
                        )
                    }
                }
            }
        }

        item {
            DhCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Découverte automatique",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "mDNS, balises UDP et sondes SSDP sur le réseau local.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.settings.discoveryEnabled,
                        onCheckedChange = viewModel::setDiscovery,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Contrôle automatique des appareils appairés",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Vérifie la disponibilité toutes les 2 minutes pour les automatisations.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.settings.autoConnectToPairedDevices,
                        onCheckedChange = viewModel::setAutoConnect,
                    )
                }
            }
        }

        item {
            DhCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(painter = DevIcons.server, size = 40.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Serveur compagnon",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Expose cet appareil aux autres DeviceHub appairés (fichiers, santé).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.server.status == CompanionServerStatus.RUNNING ||
                            state.server.status == CompanionServerStatus.STARTING,
                        onCheckedChange = viewModel::toggleServer,
                    )
                }
                Spacer(Modifier.height(10.dp))
                AccentDivider()
                Spacer(Modifier.height(10.dp))
                KeyValueRow("État", state.server.status.name.lowercase())
                KeyValueRow(
                    "Adresse",
                    state.server.localAddress?.let { "http://$it:${state.server.port}" } ?: "—",
                )
                KeyValueRow("Appairages actifs", state.server.activePairings.toString())
                state.server.lastError?.let { error ->
                    Spacer(Modifier.height(6.dp))
                    InlineBanner(text = error, tone = BannerTone.DANGER)
                }
                state.server.pendingPairingPin?.let { pin ->
                    Spacer(Modifier.height(10.dp))
                    InlineBanner(
                        text = "Appairage demandé. Code à communiquer : $pin " +
                            "(valable ${state.server.pendingPairingExpiresInSeconds ?: 120} s).",
                        tone = BannerTone.WARNING,
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(onClick = viewModel::acknowledgePairing) { Text("J'ai noté le code") }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = viewModel::revokePairings,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(DevIcons.lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Révoquer les appairages")
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "L'appairage exige toujours le PIN affiché ici, puis un jeton stocké dans " +
                        "le Keystore. Aucun appareil n'est autorisé automatiquement. Un jeton expire au " +
                        "bout de 30 jours ; ré-appairer un appareil remplace son ancien jeton.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            DhCard {
                DhLabel("Cet appareil")
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.deviceName,
                    onValueChange = viewModel::setDeviceName,
                    label = { Text("Nom annoncé sur le réseau") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Button(onClick = viewModel::saveDeviceName) { Text("Enregistrer le nom") }
            }
        }

        item {
            DhCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Plugins déclaratifs",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${state.plugins.size} plugin(s) · manifestes JSON, sans code exécutable",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = { showPluginDialog = true }) { Text("Installer") }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = viewModel::importSample) { Text("Exemple") }
                }
                if (state.plugins.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    AccentDivider()
                }
            }
        }

        items(state.plugins, key = { it.manifest.id }) { plugin ->
            PluginCard(
                plugin = plugin,
                onToggle = { enabled -> viewModel.togglePlugin(plugin, enabled) },
                onRun = { actionId -> viewModel.runPluginAction(plugin, actionId) },
            )
        }

        item {
            DhCard {
                DhLabel("Confidentialité")
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Aucune télémétrie, aucun compte, aucun serveur distant. Les journaux " +
                        "d'événements restent dans la base Room de l'appareil.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                KeyValueRow("Rétention", "${state.settings.retainHistoryDays} jours")
                KeyValueRow("Fichiers reçus", state.receivedStorage)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            viewModel.setRetention(
                                when {
                                    state.settings.retainHistoryDays <= 7 -> 30
                                    state.settings.retainHistoryDays <= 30 -> 90
                                    else -> 7
                                },
                            )
                        },
                    ) { Text("Cycle rétention") }
                    OutlinedButton(onClick = viewModel::applyRetentionNow) { Text("Purger") }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = viewModel::clearHistory, modifier = Modifier.fillMaxWidth()) {
                    Icon(DevIcons.trash, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Effacer tout l'historique")
                }
            }
        }

        item {
            DhCard {
                DhLabel("Permissions Android")
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "DeviceHub demande uniquement : notifications (alertes), état du Wi-Fi " +
                        "(SSID/diagnostic) et, sur Android 13+, accès réseaux proches pour mDNS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onRequestPermissions) { Text("Gérer les permissions") }
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        DevIcons.shield,
                        contentDescription = null,
                        tint = semantic.success,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    StatusPill(label = "Aucune donnée envoyée hors du LAN", color = semantic.success)
                }
            }
        }

        item {
            DhCard {
                DhLabel("À propos")
                Spacer(Modifier.height(8.dp))
                KeyValueRow("Application", "DeviceHub 0.1.0 (MVP)")
                KeyValueRow("Licence", "Apache License 2.0")
                KeyValueRow("Protocole", "DeviceHub Link v1 (HTTP local)")
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Limites connues : télécommande Android TV et PS4 non implémentée, " +
                        "transport Link v1 non chiffré, plugins sans code exécutable. " +
                        "Consultez docs/LIMITATIONS.md.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showPluginDialog) {
        PluginImportDialog(
            busy = state.busy,
            onDismiss = { showPluginDialog = false },
            onInstall = { json ->
                viewModel.installPlugin(json)
                showPluginDialog = false
            },
        )
    }
}

@Composable
private fun PluginCard(
    plugin: PluginRecord,
    onToggle: (Boolean) -> Unit,
    onRun: (String) -> Unit,
) {
    DhCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(painter = DevIcons.packageIcon, size = 38.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = plugin.manifest.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "v${plugin.manifest.version} · ${plugin.manifest.author}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = plugin.enabled, onCheckedChange = onToggle)
        }
        if (plugin.manifest.description.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = plugin.manifest.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        plugin.manifest.actions.forEach { action ->
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = { onRun(action.id) }, enabled = plugin.enabled) {
                Icon(DevIcons.link, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text(action.label)
            }
        }
    }
}

@Composable
private fun PluginImportDialog(
    busy: Boolean,
    onDismiss: () -> Unit,
    onInstall: (String) -> Unit,
) {
    var json by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Installer un plugin") },
        text = {
            Column {
                Text(
                    text = "Collez un manifeste JSON valide (id, name, version, actions). " +
                        "Seuls les types webhook et open_url sont acceptés.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = json,
                    onValueChange = { json = it },
                    label = { Text("Manifeste JSON") },
                    minLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onInstall(json) }, enabled = json.isNotBlank() && !busy) {
                Text(if (busy) "Installation…" else "Installer")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
