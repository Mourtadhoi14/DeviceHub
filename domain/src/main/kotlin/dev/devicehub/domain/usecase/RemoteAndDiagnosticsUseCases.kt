package dev.devicehub.domain.usecase

import dev.devicehub.domain.model.ReceivedFile
import dev.devicehub.domain.model.RemoteKey
import dev.devicehub.domain.model.TransferPayload
import dev.devicehub.domain.model.TransferState
import dev.devicehub.domain.repository.DiagnosticsRepository
import dev.devicehub.domain.repository.RemoteRepository
import dev.devicehub.domain.repository.TransferRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class SendRemoteKeyUseCase @Inject constructor(private val repository: RemoteRepository) {
    suspend operator fun invoke(deviceId: String, key: RemoteKey): Result<Unit> =
        repository.sendKey(deviceId, key)
}

class SendFileUseCase @Inject constructor(private val repository: TransferRepository) {
    operator fun invoke(deviceId: String, payload: TransferPayload): Flow<TransferState> =
        repository.upload(deviceId, payload)
}

class ObserveReceivedFilesUseCase @Inject constructor(private val repository: TransferRepository) {
    operator fun invoke(): Flow<List<ReceivedFile>> = repository.observeReceivedFiles()
}

class GetTransferStorageUseCase @Inject constructor(private val repository: TransferRepository) {
    operator fun invoke(): String = repository.storageDirectory()
}

class GetNetworkSnapshotUseCase @Inject constructor(private val repository: DiagnosticsRepository) {
    suspend operator fun invoke() = repository.networkSnapshot()
}

class ScanSubnetUseCase @Inject constructor(private val repository: DiagnosticsRepository) {
    suspend operator fun invoke(onProbe: (dev.devicehub.domain.model.SubnetProbe) -> Unit = {}) =
        repository.scanSubnet(onProbe)
}

class CheckDeviceHealthUseCase @Inject constructor(private val repository: DiagnosticsRepository) {
    suspend operator fun invoke(device: dev.devicehub.domain.model.Device) = repository.healthOf(device)
}

class RunFullDiagnosticsUseCase @Inject constructor(private val repository: DiagnosticsRepository) {
    suspend operator fun invoke(onProbe: (dev.devicehub.domain.model.SubnetProbe) -> Unit = {}) =
        repository.runFullDiagnostics(onProbe)
}
