package dev.devicehub.core.identity

import android.content.Context
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Identity DeviceHub advertises when other devices pair with it. The id is random and persists
 * across restarts; the name defaults to the device model and can be edited in Settings.
 */
@Singleton
class DeviceIdentity @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("devicehub_identity", Context.MODE_PRIVATE)

    val id: String
        get() = prefs.getString(KEY_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit().putString(KEY_ID, it).apply()
        }

    var displayName: String
        get() = prefs.getString(KEY_NAME, null) ?: defaultName()
        set(value) {
            prefs.edit().putString(KEY_NAME, value.take(60)).apply()
        }

    val platform: String get() = "android"

    val model: String get() = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    private fun defaultName(): String = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android"

    private companion object {
        const val KEY_ID = "device_id"
        const val KEY_NAME = "display_name"
    }
}
