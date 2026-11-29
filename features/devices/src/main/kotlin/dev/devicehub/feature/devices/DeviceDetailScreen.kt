package dev.devicehub.feature.devices

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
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
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.DeviceCategory
import dev.devicehub.domain.model.PairingState
import dev.devicehub.domain.model.TransferPayload
import dev.devicehub.domain.model.TransferState

@Composable
fun DeviceDetailScreen(
    onBack: () -> Unit,
    onOpenRemote: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DeviceDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val device = state.device
    val context = LocalContext.current
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    val semantic = DeviceHubTheme.semantic

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { selected ->
            val payload = runCatching { selected.toTransferPayload(context) }.getOrNull()
            payload?.let(viewModel::sendFile)
        }
    }

    LaunchedEffect(state.deleted) {
        if (state.deleted) onBack()
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(DevIcons.arrowLeft, contentDescription = "Retour")
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Appareil",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = viewModel::toggleFavorite) {
                    Icon(
                        DevIcons.star,
                        contentDescription = "Favori",
                        tint = if (device?.isFavorite == true) semantic.warning else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (device == null) {
            item {
                InlineBanner(text = "Appareil introuvable. Il a peut-être été supprimé.", tone = BannerTone.WARNING)
            }
            return@LazyColumn
        }

        item { DeviceHeader(device) }

        state.message?.let { note ->
            item { InlineBanner(text = note) }
        }

        state.limitation?.let { limitation ->
            item {
                InlineBanner(
                    text = limitation,
                    tone = if (state.supportsRemote) BannerTone.INFO else BannerTone.WARNING,
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                when {
                    device.isPaired -> OutlinedButton(
                        onClick = viewModel::unpair,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(DevIcons.lockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Dissocier")
                    }

                    else -> Button(
                        onClick = viewModel::requestPairing,
                        enabled = state.supportsPairing && !state.busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(DevIcons.lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.busy) "Demande…" else "Appairer")
                    }
                }
                Button(
                    onClick = { onOpenRemote(device.id) },
                    enabled = device.isPaired && state.supportsRemote,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(DevIcons.keyboard, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Télécommande")
                }
            }
        }

        if (!state.supportsPairing) {
            item {
                InlineBanner(
                    text = "Ce connecteur ne gère pas l'appairage DeviceHub. Les informations " +
                        "affichées proviennent de la détection réseau uniquement.",
                    tone = BannerTone.INFO,
                )
            }
        }

        item {
            DhCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        DevIcons.upload,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Transfert de fichiers",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = when {
                                !state.supportsTransfer -> "Non pris en charge par ce connecteur."
                                !device.isPaired -> "Appairez l'appareil pour envoyer des fichiers."
                                else -> "Envoi direct vers l'agent, sans passer par un cloud."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        enabled = state.supportsTransfer && device.isPaired &&
                            state.transfer !is TransferState.InProgress,
                    ) { Text("Choisir") }
                }
                val transfer = state.transfer
                if (transfer != null) {
                    Spacer(Modifier.height(12.dp))
                    AccentDivider()
                    Spacer(Modifier.height(10.dp))
                    when (transfer) {
                        is TransferState.InProgress -> {
                            Text(
                                text = "${transfer.bytesSent} / ${transfer.totalBytes} octets",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { transfer.fraction },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        is TransferState.Completed -> InlineBanner(
                            text = "Transfert terminé (${Formatters.bytes(transfer.bytesSent)}).",
                            tone = BannerTone.SUCCESS,
                        )

                        is TransferState.Failed -> InlineBanner(
                            text = transfer.reason,
                            tone = BannerTone.DANGER,
                        )
                    }
                }
            }
        }

        item {
            DhCard {
                DhLabel("Identité")
                Spacer(Modifier.height(8.dp))
                KeyValueRow("Plateforme", Formatters.platformLabel(device.platform))
                KeyValueRow("Catégorie", Formatters.categoryLabel(device.category))
                KeyValueRow("Adresse", "${device.host}:${device.port}")
                KeyValueRow("Modèle", device.model ?: "—")
                KeyValueRow("Firmware", device.firmware ?: "—")
                KeyValueRow("Connecteur", device.connectorId)
                KeyValueRow("Appairage", Formatters.pairingLabel(device.pairingState))
                KeyValueRow("Latence", Formatters.latency(device.lastLatencyMs))
                KeyValueRow("Vu", Formatters.relativeTime(device.lastSeenAt))
            }
        }

        item {
            DhCard {
                DhLabel("Capacités annoncées")
                Spacer(Modifier.height(8.dp))
                if (device.capabilities.isEmpty()) {
                    Text(
                        text = "Aucune capacité annoncée par cet appareil.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        device.capabilities.forEach { capability ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StatusPill(
                                    label = Formatters.capabilityLabel(capability),
                                    color = if (device.isPaired) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    showDot = false,
                                )
                                if (!device.isPaired) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "verrouillé jusqu'à l'appairage",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            DhCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Catégorie",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { showRename = true }) {
                        Icon(DevIcons.pencil, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Renommer")
                    }
                }
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DeviceCategory.entries.toList()) { category ->
                        SurfaceChip(
                            text = Formatters.categoryLabel(category),
                            selected = device.category == category,
                            onClick = { viewModel.setCategory(category) },
                        )
                    }
                }
            }
        }

        item {
            SectionHeader(title = "Historique", subtitle = "Événements locaux pour cet appareil")
        }

        if (state.history.isEmpty()) {
            item {
                Text(
                    text = "Aucun événement enregistré.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(state.history, key = { "${it.id}-${it.timestamp}" }) { event ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        DevIcons.activity,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = event.type.name.lowercase().replace('_', ' '),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        event.detail?.let {
                            Text(
                                text = it,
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
        }

        item {
            OutlinedButton(
                onClick = { showDelete = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(DevIcons.trash, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Supprimer l'appareil")
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    state.challenge?.let { challenge ->
        PairingPinDialog(
            pinLength = challenge.pinLength,
            busy = state.busy,
            onDismiss = viewModel::cancelPairing,
            onConfirm = viewModel::confirmPairing,
        )
    }

    if (showRename) {
        RenameDialog(
            current = device?.name.orEmpty(),
            onDismiss = { showRename = false },
            onConfirm = { name ->
                viewModel.rename(name)
                showRename = false
            },
        )
    }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Supprimer cet appareil ?") },
            text = {
                Text(
                    "L'appareil et son jeton local seront supprimés. Vous pourrez le redécouvrir " +
                        "mais il faudra l'appairer à nouveau.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDelete = false
                    viewModel.delete()
                }) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun DeviceHeader(device: Device) {
    val semantic = DeviceHubTheme.semantic
    DhCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(painter = DevIcons.forPlatform(device.platform), size = 54.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = device.name,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${device.host}:${device.port}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(
                        label = Formatters.reachabilityLabel(device.reachability),
                        color = if (device.isOnline) semantic.success else semantic.muted,
                    )
                    StatusPill(
                        label = Formatters.pairingLabel(device.pairingState),
                        color = if (device.pairingState == PairingState.PAIRED) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            semantic.warning
                        },
                        showDot = false,
                    )
                }
            }
        }
    }
}

@Composable
fun PairingPinDialog(
    pinLength: Int,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Code d'appairage") },
        text = {
            Column {
                Text(
                    text = "Saisissez le code à $pinLength chiffres affiché sur l'appareil. " +
                        "Ce code prouve que vous avez un accès physique à l'appareil.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { value -> pin = value.filter { it.isDigit() }.take(pinLength) },
                    singleLine = true,
                    label = { Text("PIN") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(pin) },
                enabled = pin.length == pinLength && !busy,
            ) { Text(if (busy) "Vérification…" else "Appairer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Renommer l'appareil") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(60) },
                singleLine = true,
                label = { Text("Nom local") },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

private fun Uri.toTransferPayload(context: Context): TransferPayload {
    val resolver = context.contentResolver
    var displayName = "fichier"
    var size = -1L
    runCatching {
        resolver.query(this, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) displayName = cursor.getString(nameIndex) ?: displayName
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
    }
    val contentType = resolver.getType(this) ?: "application/octet-stream"
    return TransferPayload(
        displayName = displayName,
        sizeBytes = size,
        contentType = contentType,
        streamFactory = {
            resolver.openInputStream(this) ?: error("Impossible d'ouvrir le fichier sélectionné.")
        },
    )
}
