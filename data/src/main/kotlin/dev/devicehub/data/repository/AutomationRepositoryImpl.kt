package dev.devicehub.data.repository

import dev.devicehub.core.database.AutomationDao
import dev.devicehub.core.di.IoDispatcher
import dev.devicehub.data.mapper.EntityMappers.toDomain
import dev.devicehub.data.mapper.EntityMappers.toEntity
import dev.devicehub.data.notification.DeviceHubNotifier
import dev.devicehub.domain.automation.AutomationEngine
import dev.devicehub.domain.model.Automation
import dev.devicehub.domain.model.AutomationAction
import dev.devicehub.domain.model.AutomationActionType
import dev.devicehub.domain.model.AutomationDraft
import dev.devicehub.domain.model.AutomationEvent
import dev.devicehub.domain.model.AutomationExecution
import dev.devicehub.domain.model.AutomationTriggerType
import dev.devicehub.domain.model.Device
import dev.devicehub.domain.model.DeviceEvent
import dev.devicehub.domain.model.DeviceEventType
import dev.devicehub.domain.repository.AutomationRepository
import dev.devicehub.domain.repository.DeviceRepository
import dev.devicehub.domain.repository.DiagnosticsRepository
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

@Singleton
class AutomationRepositoryImpl @Inject constructor(
    private val dao: AutomationDao,
    private val devices: DeviceRepository,
    private val diagnostics: DiagnosticsRepository,
    private val notifier: DeviceHubNotifier,
    private val http: OkHttpClient,
    private val engine: AutomationEngine,
    @IoDispatcher private val io: CoroutineDispatcher,
) : AutomationRepository {

    override fun observeAutomations(): Flow<List<Automation>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }.flowOn(io)

    override suspend fun getAutomation(id: String): Automation? = withContext(io) {
        dao.byId(id)?.toDomain()
    }

    override suspend fun create(draft: AutomationDraft): Result<Automation> = withContext(io) {
        runCatching {
            val automation = Automation(
                id = UUID.randomUUID().toString(),
                name = draft.name.trim(),
                enabled = draft.enabled,
                trigger = draft.trigger,
                action = draft.action,
            )
            dao.upsert(automation.toEntity())
            automation
        }
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) = withContext(io) {
        dao.setEnabled(id, enabled)
    }

    override suspend fun update(automation: Automation) = withContext(io) {
        dao.upsert(automation.toEntity())
    }

    override suspend fun delete(id: String) = withContext(io) {
        dao.delete(id)
    }

    override suspend fun runNow(automation: Automation): Result<Unit> = withContext(io) {
        runCatching {
            val target = automation.action.deviceId?.let { devices.getDevice(it) }
                ?: automation.trigger.deviceId?.let { devices.getDevice(it) }
            val execution = AutomationExecution(
                automation = automation,
                action = automation.action,
                targetDevice = target,
                event = AutomationEvent(
                    type = automation.trigger.type,
                    device = target,
                    detail = "Exécution manuelle",
                ),
            )
            execute(execution, manual = true)
        }
    }

    override suspend fun dispatch(event: AutomationEvent): List<AutomationExecution> = withContext(io) {
        val rules = dao.all().map { it.toDomain() }
        val allDevices = devices.observeDevices().first()
        val executions = engine.match(rules, event, allDevices)
        executions.forEach { execution ->
            dao.markFired(execution.automation.id, System.currentTimeMillis())
            runCatching { execute(execution, manual = false) }
                .onFailure { failure ->
                    devices.recordEvent(
                        DeviceEvent(
                            deviceId = execution.targetDevice?.id,
                            deviceName = execution.targetDevice?.name ?: "Réseau",
                            type = DeviceEventType.AUTOMATION_FIRED,
                            detail = "« ${execution.automation.name} » : ${failure.message}",
                        ),
                    )
                }
        }
        executions
    }

    override suspend fun sweepDeviceStates() = withContext(io) {
        val all = devices.observeDevices().first()
        all.forEach { device ->
            val health = diagnostics.healthOf(device)
            if (health.reachable && !device.isOnline) {
                devices.updateReachability(device.id, true, health.latencyMs)
                dispatch(AutomationEvent(AutomationTriggerType.DEVICE_ONLINE, device))
            } else if (!health.reachable && device.isOnline) {
                devices.updateReachability(device.id, false, null)
                dispatch(AutomationEvent(AutomationTriggerType.DEVICE_OFFLINE, device))
            } else {
                devices.updateReachability(device.id, health.reachable, health.latencyMs)
                if (!health.reachable || (health.latencyMs ?: 0) > DEGRADED_LATENCY_MS) {
                    dispatch(
                        AutomationEvent(
                            type = AutomationTriggerType.HEALTH_DEGRADED,
                            device = device,
                            detail = health.error ?: "Latence ${health.latencyMs} ms",
                        ),
                    )
                }
            }
        }
    }

    private suspend fun execute(execution: AutomationExecution, manual: Boolean) {
        val action = execution.action
        val target = execution.targetDevice
        when (action.type) {
            AutomationActionType.NOTIFY -> {
                val message = action.message?.takeIf { it.isNotBlank() }
                    ?: "${target?.name ?: "Appareil"} — ${execution.automation.name}"
                notifier.notify(title = execution.automation.name, message = message)
            }

            AutomationActionType.WEBHOOK -> {
                val url = action.webhookUrl ?: error("URL de webhook manquante.")
                val payload = buildJsonObject {
                    put("automation", execution.automation.name)
                    put("trigger", execution.event.type.name)
                    put("timestamp", execution.event.timestamp)
                    put("manual", manual)
                    put("deviceName", target?.name)
                    put("deviceId", target?.id)
                    put("detail", execution.event.detail)
                }.toString()
                val request = Request.Builder()
                    .url(url)
                    .post(payload.toRequestBody(JSON_MEDIA_TYPE))
                    .build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("Le webhook a répondu HTTP ${response.code}.")
                    }
                }
            }

            AutomationActionType.MARK_FAVORITE -> {
                val device = target ?: error("Aucun appareil cible pour cette action.")
                devices.setFavorite(device.id, true)
            }
        }
        devices.recordEvent(
            DeviceEvent(
                deviceId = target?.id,
                deviceName = target?.name ?: "Network",
                type = DeviceEventType.AUTOMATION_FIRED,
                detail = "« ${execution.automation.name} » → ${action.type.name.lowercase()}",
            ),
        )
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        const val DEGRADED_LATENCY_MS = 400L
    }
}

@Suppress("unused")
private fun Automation.deviceLabel(devices: List<Device>): String =
    devices.firstOrNull { it.id == action.deviceId }?.name ?: "réseau"
