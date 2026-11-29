package dev.devicehub.data.repository

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.devicehub.core.database.ReceivedFileDao
import dev.devicehub.core.di.IoDispatcher
import dev.devicehub.data.mapper.EntityMappers.toDomain
import dev.devicehub.domain.connector.ConnectorError
import dev.devicehub.domain.connector.DeviceConnectorRegistry
import dev.devicehub.domain.model.DeviceEvent
import dev.devicehub.domain.model.DeviceEventType
import dev.devicehub.domain.model.LinkTarget
import dev.devicehub.domain.model.PairingState
import dev.devicehub.domain.model.ReceivedFile
import dev.devicehub.domain.model.RemoteKey
import dev.devicehub.domain.model.TransferPayload
import dev.devicehub.domain.model.TransferState
import dev.devicehub.domain.repository.DeviceRepository
import dev.devicehub.domain.repository.DeviceTokenStore
import dev.devicehub.domain.repository.RemoteRepository
import dev.devicehub.domain.repository.TransferRepository
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class RemoteRepositoryImpl @Inject constructor(
    private val devices: DeviceRepository,
    private val registry: DeviceConnectorRegistry,
    private val tokenStore: DeviceTokenStore,
    @IoDispatcher private val io: CoroutineDispatcher,
) : RemoteRepository {

    override suspend fun sendKey(deviceId: String, key: RemoteKey): Result<Unit> = withContext(io) {
        runCatching {
            val device = devices.getDevice(deviceId) ?: error("Appareil inconnu.")
            require(device.isPaired) { "Appairez l'appareil avant d'envoyer des commandes." }
            val connector = registry.remoteConnector(device)
                ?: throw ConnectorError.Unsupported("Aucune télécommande disponible pour cet appareil.")
            val token = tokenStore.tokenFor(deviceId)
            if (token == null) {
                // Nothing usable locally (never paired, revoked or expired): force a re-pair.
                devices.setPairing(deviceId, PairingState.REJECTED, emptySet())
                throw ConnectorError.Unauthorized("Jeton absent ou expiré : réappairez l'appareil.")
            }
            connector.sendKey(LinkTarget(device.host, device.port), token, key)
            devices.recordEvent(
                DeviceEvent(
                    deviceId = deviceId,
                    deviceName = device.name,
                    type = DeviceEventType.COMMAND_SENT,
                    detail = key.wireName,
                ),
            )
        }.onFailure { failure ->
            if (failure is ConnectorError.Unauthorized) {
                tokenStore.remove(deviceId)
                devices.setPairing(deviceId, PairingState.REJECTED, emptySet())
            }
        }
    }
}

@Singleton
class TransferRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val devices: DeviceRepository,
    private val registry: DeviceConnectorRegistry,
    private val tokenStore: DeviceTokenStore,
    private val receivedFileDao: ReceivedFileDao,
    @IoDispatcher private val io: CoroutineDispatcher,
) : TransferRepository {

    override fun upload(deviceId: String, payload: TransferPayload): Flow<TransferState> = flow {
        emit(TransferState.InProgress(0, payload.sizeBytes))
        val device = devices.getDevice(deviceId)
        if (device == null) {
            emit(TransferState.Failed("Appareil inconnu."))
            return@flow
        }
        if (!device.isPaired) {
            emit(TransferState.Failed("Appairez l'appareil avant tout transfert."))
            return@flow
        }
        val connector = registry.transferConnector(device)
        if (connector == null) {
            emit(TransferState.Failed("Ce connecteur ne gère pas les transferts de fichiers."))
            return@flow
        }
        val token = tokenStore.tokenFor(deviceId)
        if (token == null) {
            devices.setPairing(deviceId, PairingState.REJECTED, emptySet())
            emit(TransferState.Failed("Jeton absent ou expiré : réappairez l'appareil."))
            return@flow
        }
        connector.upload(LinkTarget(device.host, device.port), token, payload).collect { state ->
            emit(state)
            if (state is TransferState.Completed) {
                devices.recordEvent(
                    DeviceEvent(
                        deviceId = deviceId,
                        deviceName = device.name,
                        type = DeviceEventType.FILE_SENT,
                        detail = "${payload.displayName} (${payload.sizeBytes} octets)",
                    ),
                )
            }
        }
    }.flowOn(io)

    override fun observeReceivedFiles(): Flow<List<ReceivedFile>> =
        receivedFileDao.observeRecent().map { rows -> rows.map { it.toDomain() } }.flowOn(io)

    override fun storageDirectory(): String = receivedDirectory().absolutePath

    private fun receivedDirectory(): File =
        File(context.filesDir, "received").apply { if (!exists()) mkdirs() }
}
