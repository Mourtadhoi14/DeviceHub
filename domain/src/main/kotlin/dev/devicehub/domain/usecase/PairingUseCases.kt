package dev.devicehub.domain.usecase

import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.PairingChallenge
import dev.devicehub.domain.repository.PairingRepository
import javax.inject.Inject

class RequestPairingUseCase @Inject constructor(private val repository: PairingRepository) {
    suspend operator fun invoke(deviceId: String): Result<PairingChallenge> =
        repository.requestPairing(deviceId)
}

class ConfirmPairingUseCase @Inject constructor(private val repository: PairingRepository) {
    suspend operator fun invoke(deviceId: String, pairingId: String, pin: String): Result<Device> {
        if (!pin.matches(Regex("""\d{4,10}"""))) {
            return Result.failure(IllegalArgumentException("Le code PIN doit contenir de 4 à 10 chiffres."))
        }
        return repository.confirmPairing(deviceId, pairingId, pin)
    }
}

class UnpairDeviceUseCase @Inject constructor(private val repository: PairingRepository) {
    suspend operator fun invoke(deviceId: String): Result<Unit> = runCatching { repository.unpair(deviceId) }
}
