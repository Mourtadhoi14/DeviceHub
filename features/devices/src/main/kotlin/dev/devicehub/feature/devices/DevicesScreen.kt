package dev.devicehub.feature.devices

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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.devicehub.core.designsystem.DevIcons
import dev.devicehub.core.designsystem.components.DeviceCard
import dev.devicehub.core.designsystem.components.EmptyState
import dev.devicehub.core.designsystem.components.InlineBanner
import dev.devicehub.core.designsystem.components.SectionHeader
import dev.devicehub.core.designsystem.components.SurfaceChip
import dev.devicehub.core.util.Formatters
import dev.devicehub.domain.model.Platform
import dev.devicehub.link.LinkContract

@Composable
fun DevicesScreen(
    onOpenDevice: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DevicesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(18.dp))
        SectionHeader(
            title = "Appareils",
            subtitle = "${state.filtered.size} sur ${state.devices.size}",
            trailing = {
                Button(onClick = { showAddDialog = true }) {
                    Icon(DevIcons.plus, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ajouter")
                }
            },
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::setQuery,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Rechercher un nom, une adresse…") },
            leadingIcon = {
                Icon(DevIcons.search, contentDescription = null, modifier = Modifier.size(18.dp))
            },
        )
        Spacer(Modifier.height(10.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(DeviceFilter.entries.toList()) { filter ->
                SurfaceChip(
                    text = when (filter) {
                        DeviceFilter.ALL -> "Tous"
                        DeviceFilter.FAVORITES -> "Favoris"
                        DeviceFilter.ONLINE -> "En ligne"
                        DeviceFilter.UNPAIRED -> "Non appairés"
                    },
                    selected = state.filter == filter,
                    onClick = { viewModel.setFilter(filter) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (state.availablePlatforms.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    SurfaceChip(
                        text = "Toutes plateformes",
                        selected = state.platformFilter == null,
                        onClick = { viewModel.setPlatform(null) },
                    )
                }
                items(state.availablePlatforms) { platform ->
                    SurfaceChip(
                        text = Formatters.platformLabel(platform),
                        selected = state.platformFilter == platform,
                        onClick = {
                            viewModel.setPlatform(if (state.platformFilter == platform) null else platform)
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        state.message?.let { message ->
            InlineBanner(text = message)
            Spacer(Modifier.height(10.dp))
        }

        if (state.filtered.isEmpty()) {
            EmptyState(
                title = if (state.devices.isEmpty()) "Aucun appareil" else "Aucun résultat",
                message = if (state.devices.isEmpty()) {
                    "Scannez votre réseau depuis le tableau de bord ou ajoutez un agent par son adresse."
                } else {
                    "Aucun appareil ne correspond à ces filtres."
                },
                painter = DevIcons.search,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(state.filtered, key = { it.id }) { device ->
                    DeviceCard(
                        device = device,
                        onClick = { onOpenDevice(device.id) },
                        onToggleFavorite = { viewModel.favorite(device) },
                    )
                }
            }
        }
    }

    if (showAddDialog) {
        AddDeviceDialog(
            adding = state.adding,
            onDismiss = { showAddDialog = false },
            onConfirm = { host, port -> viewModel.addByAddress(host, port) },
        )
    }
}

@Composable
private fun AddDeviceDialog(
    adding: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, Int) -> Unit,
) {
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf(LinkContract.DEFAULT_PORT.toString()) }
    val portValue = port.toIntOrNull()
    val valid = host.isNotBlank() && portValue != null && portValue in 1..65535

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ajouter un agent DeviceHub") },
        text = {
            Column {
                Text(
                    text = "L'adresse est vérifiée via /dh/v1/info avant d'être enregistrée. " +
                        "Aucun appareil n'est ajouté sans réponse du protocole.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Adresse IP ou nom d'hôte") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter { char -> char.isDigit() } },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { portValue?.let { onConfirm(host, it) } },
                enabled = valid && !adding,
            ) {
                Text(if (adding) "Vérification…" else "Ajouter")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annuler") }
        },
    )
}

@Composable
private fun PlatformFilterRow(selected: Platform?, onSelect: (Platform?) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        SurfaceChip(text = "Toutes", selected = selected == null, onClick = { onSelect(null) })
    }
}
