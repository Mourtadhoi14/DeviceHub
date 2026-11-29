package dev.devicehub.domain.model

enum class AutomationTriggerType {
    DEVICE_ONLINE,
    DEVICE_OFFLINE,
    HEALTH_DEGRADED,
    NEW_DEVICE_DISCOVERED,
}

enum class AutomationActionType {
    NOTIFY,
    WEBHOOK,
    MARK_FAVORITE,
}

data class AutomationTrigger(
    val type: AutomationTriggerType,
    /** Null means "any device". */
    val deviceId: String? = null,
)

data class AutomationAction(
    val type: AutomationActionType,
    /** Device the action targets; null means the device that fired the trigger. */
    val deviceId: String? = null,
    /** Webhook URL for [AutomationActionType.WEBHOOK]. */
    val webhookUrl: String? = null,
    /** Notification text for [AutomationActionType.NOTIFY]. */
    val message: String? = null,
)

data class Automation(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val trigger: AutomationTrigger,
    val action: AutomationAction,
    val lastFiredAt: Long? = null,
    val fireCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

data class AutomationDraft(
    val name: String,
    val trigger: AutomationTrigger,
    val action: AutomationAction,
    val enabled: Boolean = true,
) {
    fun validate(): List<String> = buildList {
        if (name.isBlank()) add("Le nom de l'automatisation est obligatoire.")
        if (action.type == AutomationActionType.WEBHOOK) {
            val url = action.webhookUrl.orEmpty()
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                add("L'URL du webhook doit commencer par http:// ou https://.")
            }
        }
        if (action.type == AutomationActionType.NOTIFY && action.message.isNullOrBlank()) {
            add("Le message de notification est obligatoire.")
        }
    }
}

/** A trigger event fed into the rule engine. */
data class AutomationEvent(
    val type: AutomationTriggerType,
    val device: Device?,
    val detail: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
)

/** One matched rule and the action to execute. */
data class AutomationExecution(
    val automation: Automation,
    val action: AutomationAction,
    val targetDevice: Device?,
    val event: AutomationEvent,
)
