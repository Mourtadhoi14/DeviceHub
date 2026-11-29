package dev.devicehub.feature.dashboard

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
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.devicehub.core.designsystem.DevIcons
import dev.devicehub.core.designsystem.components.CompactDeviceRow
import dev.devicehub.core.designsystem.components.DeviceCard
import dev.devicehub.core.designsystem.components.DhCard
import dev.devicehub.core.designsystem.components.EmptyState
import dev.devicehub.core.designsystem.components.InlineBanner
import dev.devicehub.core.designsystem.components.MetricTile
import dev.devicehub.core.designsystem.components.SectionHeader
import dev.devicehub.core.designsystem.components.StatusPill
import dev.devicehub.core.designsystem.theme.DeviceHubTheme
import dev.devicehub.core.util.Formatters
import dev.devicehub.domain.discovery.DiscoveryStatus
import dev.devicehub.domain.model.DeviceEventType

@Composable
fun DashboardScreen(
    onOpenDevice: (String) -> Unit,
    onOpenDevices: () -> Unit,
    onOpenNetwork: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DashboardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val semantic = DeviceHubTheme.semantic

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column {
                Text(
                    text = "DeviceHub",
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = buildString {
                        append("${state.devices.size} appareil(s) connu(s) · ${state.onlineCount} en ligne")
                        state.network?.let { snapshot ->
                            append(" · ${snapshot.wifiSsid ?: snapshot.primaryIpv4 ?: "réseau local"}")
                        }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            DhCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Découverte du réseau local",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = when {
                                !state.discoveryEnabled -> "Découverte désactivée dans les paramètres."
                                state.scanning -> "Recherche d'agents DeviceHub en cours…"
                                state.discovery.lastScanAt != null ->
                                    "Dernier scan ${Formatters.relativeTime(state.discovery.lastScanAt!!)}"

                                else -> "mDNS, balises UDP et balayage actif du sous-réseau."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusPill(
                                label = if (state.discovery.status == DiscoveryStatus.RUNNING) {
                                    "Écoute active"
                                } else {
                                    "Écoute inactive"
                                },
                                color = if (state.discovery.status == DiscoveryStatus.RUNNING) {
                                    semantic.success
                                } else {
                                    semantic.muted
                                },
                            )
                            if (state.discovery.error != null) {
                                StatusPill(label = "Erreur", color = semantic.warning, showDot = false)
                            }
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Button(
                        onClick = viewModel::scan,
                        enabled = !state.scanning && state.discoveryEnabled,
                    ) {
                        Icon(DevIcons.radar, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (state.scanning) "Scan…" else "Scanner")
                    }
                }
            }
        }

        if (state.message != null) {
            item {
                InlineBanner(
                    text = state.message!!,
                    tone = dev.devicehub.core.designsystem.components.BannerTone.INFO,
                )
            }
        }

        if (!state.discoveryEnabled) {
            item {
                InlineBanner(
                    text = "La découverte est désactivée : aucun appareil ne sera détecté tant que " +
                        "vous ne l'activez pas dans les paramètres et la confidentialité.",
                    tone = dev.devicehub.core.designsystem.components.BannerTone.WARNING,
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricTile(
                    label = "En ligne",
                    value = state.onlineCount.toString(),
                    note = "sur ${state.devices.size}",
                    painter = DevIcons.wifi,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Appairés",
                    value = state.pairedCount.toString(),
                    note = "jetons Keystore",
                    painter = DevIcons.lock,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Favoris",
                    value = state.favoriteCount.toString(),
                    note = "accès rapide",
                    painter = DevIcons.star,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        item {
            SectionHeader(
                title = "Priorité",
                subtitle = "Favoris et appareils actifs",
                trailing = {
                    OutlinedButton(onClick = onOpenDevices) {
                        Text("Tout voir")
                        Spacer(Modifier.width(4.dp))
                        Icon(DevIcons.chevronRight, contentDescription = null, modifier = Modifier.size(14.dp))
                    }
                },
            )
        }

        if (state.favorites.isEmpty() && state.devices.isEmpty()) {
            item {
                DhCard {
                    EmptyState(
                        title = "Aucun appareil pour l'instant",
                        message = "Lancez un scan, ajoutez une adresse manuellement, ou démarrez " +
                            "un agent DeviceHub sur un ordinateur du réseau.",
                        painter = DevIcons.radar,
                        action = {
                            Button(onClick = viewModel::scan) {
                                Icon(DevIcons.scan, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Détecter les appareils")
                            }
                        },
                    )
                }
            }
        }

        items(state.favorites, key = { "fav-${it.id}" }) { device ->
            DeviceCard(
                device = device,
                onClick = { onOpenDevice(device.id) },
                onToggleFavorite = { viewModel.favorite(device) },
            )
        }

        if (state.onlineDevices.isNotEmpty()) {
            item {
                SectionHeader(title = "En ligne maintenant", subtitle = "${state.onlineDevices.size} appareil(s)")
            }
            items(state.onlineDevices, key = { "online-${it.id}" }) { device ->
                CompactDeviceRow(device = device, onClick = { onOpenDevice(device.id) })
            }
        }

        item {
            SectionHeader(
                title = "Activité récente",
                subtitle = "Historique local, supprimable dans les paramètres",
            )
        }

        if (state.recentEvents.isEmpty()) {
            item {
                DhCard {
                    Text(
                        text = "Aucun événement enregistré pour le moment.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        items(state.recentEvents, key = { "event-${it.id}-${it.timestamp}" }) { event ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = when (event.type) {
                        DeviceEventType.PAIRED -> DevIcons.lock
                        DeviceEventType.FILE_SENT, DeviceEventType.FILE_RECEIVED -> DevIcons.upload
                        DeviceEventType.DISCOVERED -> DevIcons.radar
                        DeviceEventType.WENT_OFFLINE -> DevIcons.unplug
                        DeviceEventType.AUTOMATION_FIRED -> DevIcons.zap
                        else -> DevIcons.activity
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = eventLabel(event.type) + " · " + event.deviceName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (event.detail != null) {
                        Text(
                            text = event.detail!!,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    text = Formatters.relativeTime(event.timestamp),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            SectionHeader(title = "Réseau", subtitle = "Diagnostic et interfaces")
        }

        item {
            DhCard(onClick = onOpenNetwork) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = state.network?.let { "Passerelle ${it.gatewayAddress ?: "—"}" }
                                ?: "Réseau indisponible",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Latence passerelle ${Formatters.latency(state.network?.gatewayLatencyMs)} · " +
                                "IPv4 ${state.network?.primaryIpv4 ?: "—"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        DevIcons.chevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        item {
            DhCard(onClick = onOpenSettings) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        DevIcons.shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Confidentialité : les données restent sur cet appareil. " +
                            "Aucune télémétrie, aucun cloud.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

private fun eventLabel(type: DeviceEventType): String = when (type) {
    DeviceEventType.DISCOVERED -> "Découvert"
    DeviceEventType.PAIRED -> "Appairé"
    DeviceEventType.PAIRING_REJECTED -> "Appairage"
    DeviceEventType.UNPAIRED -> "Dissocié"
    DeviceEventType.CAME_ONLINE -> "En ligne"
    DeviceEventType.WENT_OFFLINE -> "Hors ligne"
    DeviceEventType.RENAMED -> "Renommé"
    DeviceEventType.FAVORITED -> "Favori ajouté"
    DeviceEventType.UNFAVORITED -> "Favori retiré"
    DeviceEventType.CATEGORY_CHANGED -> "Catégorie modifiée"
    DeviceEventType.COMMAND_SENT -> "Commande"
    DeviceEventType.FILE_SENT -> "Fichier envoyé"
    DeviceEventType.FILE_RECEIVED -> "Fichier reçu"
    DeviceEventType.AUTOMATION_FIRED -> "Automatisation"
    DeviceEventType.DIAGNOSTIC_RUN -> "Diagnostic"
    DeviceEventType.DELETED -> "Supprimé"
}
