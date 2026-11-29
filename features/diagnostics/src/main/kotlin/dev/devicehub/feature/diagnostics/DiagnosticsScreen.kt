package dev.devicehub.feature.diagnostics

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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.devicehub.core.designsystem.DevIcons
import dev.devicehub.core.designsystem.components.BannerTone
import dev.devicehub.core.designsystem.components.DhCard
import dev.devicehub.core.designsystem.components.DhLabel
import dev.devicehub.core.designsystem.components.InlineBanner
import dev.devicehub.core.designsystem.components.KeyValueRow
import dev.devicehub.core.designsystem.components.MetricTile
import dev.devicehub.core.designsystem.components.SectionHeader
import dev.devicehub.core.designsystem.components.StatusPill
import dev.devicehub.core.designsystem.theme.DeviceHubTheme
import dev.devicehub.core.util.Formatters
import dev.devicehub.domain.model.NetworkType

@Composable
fun DiagnosticsScreen(
    modifier: Modifier = Modifier,
    viewModel: DiagnosticsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val semantic = DeviceHubTheme.semantic

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            SectionHeader(
                title = "Réseau",
                subtitle = "Diagnostic local, sans serveur externe",
                trailing = {
                    Button(onClick = viewModel::runDiagnostics, enabled = !state.running) {
                        Icon(DevIcons.scan, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.running) "Analyse…" else "Diagnostiquer")
                    }
                },
            )
        }

        state.error?.let { error ->
            item { InlineBanner(text = error, tone = BannerTone.DANGER) }
        }

        item {
            val snapshot = state.snapshot
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MetricTile(
                    label = "IPv4",
                    value = snapshot?.primaryIpv4 ?: "—",
                    note = snapshot?.subnetPrefixLength?.let { "/$it" } ?: "",
                    painter = DevIcons.wifi,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Passerelle",
                    value = Formatters.latency(snapshot?.gatewayLatencyMs),
                    note = snapshot?.gatewayAddress ?: "—",
                    painter = DevIcons.router,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Hôtes",
                    value = state.probes.size.toString(),
                    note = "répondants",
                    painter = DevIcons.network,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (state.running) {
            item {
                Column {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Balayage du /24 en cours · ${state.scannedHosts} hôtes découverts",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            DhCard {
                DhLabel("Réseau actif")
                Spacer(Modifier.height(8.dp))
                val snapshot = state.snapshot
                if (snapshot == null) {
                    Text(
                        text = "Aucun réseau IPv4 actif détecté.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    KeyValueRow("SSID", snapshot.wifiSsid ?: "non disponible (permission localisation)")
                    KeyValueRow("Sous-réseau", snapshot.scannedSubnet ?: "—")
                    KeyValueRow("Passerelle", snapshot.gatewayAddress ?: "—")
                    KeyValueRow("Latence", Formatters.latency(snapshot.gatewayLatencyMs))
                    Spacer(Modifier.height(6.dp))
                    snapshot.interfaces.forEach { nic ->
                        KeyValueRow(
                            label = "${nic.name} (${typeLabel(nic.type)})",
                            value = nic.ipv4Addresses.joinToString(", ").ifBlank { "—" },
                        )
                    }
                }
            }
        }

        if (state.probes.isNotEmpty()) {
            item {
                SectionHeader(
                    title = "Hôtes actifs",
                    subtitle = "${state.probes.size} répondants sur le sous-réseau",
                )
            }
            items(state.probes, key = { it.address }) { probe ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(
                        label = if (probe.deviceHubAgent) "Agent" else "Hôte",
                        color = if (probe.deviceHubAgent) semantic.success else MaterialTheme.colorScheme.onSurfaceVariant,
                        showDot = probe.deviceHubAgent,
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = probe.address,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Ports : ${probe.openPorts.joinToString(", ").ifBlank { "—" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = Formatters.latency(probe.latencyMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            SectionHeader(title = "Appareils", subtitle = "Derniers contrôles de disponibilité")
        }

        if (state.devices.isEmpty()) {
            item {
                Text(
                    text = "Aucun appareil enregistré.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(state.devices, key = { it.id }) { device ->
            DhCard(contentPadding = PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        DevIcons.forPlatform(device.platform),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = device.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "${device.host}:${device.port}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = Formatters.latency(device.lastLatencyMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            InlineBanner(
                text = "Le diagnostic n'ouvre que des connexions TCP courtes vers des ports connus. " +
                    "Aucun paquet n'est envoyé hors du réseau local. Certains réseaux d'entreprise " +
                    "bloquent la diffusion multicast, ce qui limite la découverte mDNS.",
                tone = BannerTone.INFO,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun typeLabel(type: NetworkType): String = when (type) {
    NetworkType.WIFI -> "Wi-Fi"
    NetworkType.ETHERNET -> "Ethernet"
    NetworkType.CELLULAR -> "Cellulaire"
    NetworkType.VPN -> "VPN"
    NetworkType.OTHER -> "Autre"
}
