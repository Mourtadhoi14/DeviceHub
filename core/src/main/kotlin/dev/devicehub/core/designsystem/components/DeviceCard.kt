package dev.devicehub.core.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.devicehub.core.designsystem.DevIcons
import dev.devicehub.core.designsystem.theme.DeviceHubTheme
import dev.devicehub.core.util.Formatters
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.PairingState
import dev.devicehub.domain.model.Reachability

@Composable
fun DeviceCard(
    device: Device,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onToggleFavorite: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val semantic = DeviceHubTheme.semantic
    val statusColor = when {
        device.reachability == Reachability.ONLINE -> semantic.success
        device.reachability == Reachability.OFFLINE -> semantic.danger
        else -> semantic.muted
    }
    DhCard(modifier = modifier, onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(
                painter = DevIcons.forPlatform(device.platform),
                tint = if (device.isOnline) MaterialTheme.colorScheme.primary else semantic.muted,
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (device.isPaired) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            painter = DevIcons.lock,
                            contentDescription = "Appairé",
                            tint = semantic.success,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
                Text(
                    text = "${device.host}:${device.port} · ${Formatters.platformLabel(device.platform)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.padding(top = 6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(
                        label = Formatters.reachabilityLabel(device.reachability),
                        color = statusColor,
                    )
                    if (device.lastLatencyMs != null && device.isOnline) {
                        StatusPill(
                            label = Formatters.latency(device.lastLatencyMs),
                            color = MaterialTheme.colorScheme.secondary,
                            showDot = false,
                        )
                    }
                    if (device.pairingState == PairingState.PAIRING) {
                        StatusPill(label = "PIN requis", color = semantic.warning, showDot = false)
                    }
                }
            }
            if (onToggleFavorite != null) {
                IconButton(onClick = onToggleFavorite) {
                    Icon(
                        painter = DevIcons.star,
                        contentDescription = if (device.isFavorite) "Retirer des favoris" else "Ajouter aux favoris",
                        tint = if (device.isFavorite) DeviceHubTheme.semantic.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            trailing?.invoke()
        }
    }
}

@Composable
fun CompactDeviceRow(
    device: Device,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val color = if (device.isOnline) DeviceHubTheme.semantic.success else MaterialTheme.colorScheme.onSurfaceVariant
    DhCard(modifier = modifier, contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(color = color)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = Formatters.relativeTime(device.lastSeenAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                painter = DevIcons.chevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

val NeutralColor = Color.Unspecified
