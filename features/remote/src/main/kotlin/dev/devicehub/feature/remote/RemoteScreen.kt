package dev.devicehub.feature.remote

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.devicehub.core.designsystem.DevIcons
import dev.devicehub.core.designsystem.components.BannerTone
import dev.devicehub.core.designsystem.components.DhCard
import dev.devicehub.core.designsystem.components.InlineBanner
import dev.devicehub.core.designsystem.theme.DeviceHubTheme
import dev.devicehub.core.util.Formatters
import dev.devicehub.domain.model.RemoteKey

@Composable
fun RemoteScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: RemoteViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val device = state.device
    val semantic = DeviceHubTheme.semantic
    val enabled = device?.isPaired == true && state.supportsRemote

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            IconButton(onClick = onBack) {
                Icon(DevIcons.arrowLeft, contentDescription = "Retour")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Télécommande",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = device?.let { "${it.name} · ${it.host}:${it.port}" } ?: "Appareil introuvable",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.sending) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }

        Spacer(Modifier.height(14.dp))

        state.error?.let { error ->
            InlineBanner(text = error, tone = BannerTone.DANGER)
            Spacer(Modifier.height(10.dp))
        }

        if (device == null) {
            InlineBanner(text = "Cet appareil n'existe plus dans DeviceHub.", tone = BannerTone.WARNING)
            return@Column
        }

        if (!device.isPaired) {
            InlineBanner(
                text = "Cet appareil n'est pas appairé. Revenez à sa fiche pour saisir le PIN " +
                    "affiché sur l'appareil.",
                tone = BannerTone.WARNING,
            )
            Spacer(Modifier.height(10.dp))
        }

        state.limitation?.let { limitation ->
            InlineBanner(text = limitation, tone = BannerTone.WARNING)
            Spacer(Modifier.height(10.dp))
        }

        if (device.isPaired && !state.supportsRemote) {
            InlineBanner(
                text = "Aucune télécommande opérationnelle pour ce connecteur. DeviceHub ne simule " +
                    "pas les commandes : elles ne seraient pas reçues par l'appareil.",
                tone = BannerTone.WARNING,
            )
            Spacer(Modifier.height(10.dp))
        }

        DhCard {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (state.sentCount == 0) {
                        "Commandes envoyées avec le jeton d'appairage local."
                    } else {
                        "${state.sentCount} commande(s) envoyée(s) · dernière : " +
                            (state.lastKey?.wireName ?: "—")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(14.dp))
                DPad(enabled = enabled, onKey = viewModel::send)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RemoteKeyButton(DevIcons.back, "Retour", enabled) { viewModel.send(RemoteKey.BACK) }
                    RemoteKeyButton(DevIcons.home, "Accueil", enabled) { viewModel.send(RemoteKey.HOME) }
                    RemoteKeyButton(DevIcons.menu, "Menu", enabled) { viewModel.send(RemoteKey.MENU) }
                    RemoteKeyButton(DevIcons.play, "Lecture", enabled) { viewModel.send(RemoteKey.PLAY_PAUSE) }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RemoteKeyButton(DevIcons.volume, "Vol −", enabled) { viewModel.send(RemoteKey.VOLUME_DOWN) }
                    RemoteKeyButton(DevIcons.volume, "Muet", enabled) { viewModel.send(RemoteKey.MUTE) }
                    RemoteKeyButton(DevIcons.volume, "Vol +", enabled) { viewModel.send(RemoteKey.VOLUME_UP) }
                    RemoteKeyButton(
                        DevIcons.power,
                        "Power",
                        enabled,
                        tint = semantic.danger,
                    ) { viewModel.send(RemoteKey.POWER) }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        InlineBanner(
            text = "Chaque commande est authentifiée par le jeton d'appairage. Le protocole " +
                "DeviceHub Link v1 circule en clair sur le réseau local : n'utilisez que des " +
                "réseaux de confiance (voir LIMITATIONS.md).",
            tone = BannerTone.INFO,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun DPad(enabled: Boolean, onKey: (RemoteKey) -> Unit) {
    val size = 62.dp
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        DPadButton(DevIcons.arrowUp, "Haut", enabled, size) { onKey(RemoteKey.UP) }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            DPadButton(DevIcons.arrowLeft, "Gauche", enabled, size) { onKey(RemoteKey.LEFT) }
            Box(
                modifier = Modifier
                    .size(size + 8.dp)
                    .clip(CircleShape)
                    .background(
                        if (enabled) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        },
                    )
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = if (enabled) 0.6f else 0.2f),
                        CircleShape,
                    )
                    .clickable(enabled = enabled) { onKey(RemoteKey.SELECT) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "OK",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DPadButton(DevIcons.arrowRight, "Droite", enabled, size) { onKey(RemoteKey.RIGHT) }
        }
        Spacer(Modifier.height(8.dp))
        DPadButton(DevIcons.arrowDown, "Bas", enabled, size) { onKey(RemoteKey.DOWN) }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Latence connue : ${Formatters.latency(null)}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun DPadButton(
    painter: Painter,
    description: String,
    enabled: Boolean,
    size: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painter,
            contentDescription = description,
            tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(size * 0.4f),
        )
    }
}

@Composable
private fun RemoteKeyButton(
    painter: Painter,
    label: String,
    enabled: Boolean,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painter,
                contentDescription = label,
                tint = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
