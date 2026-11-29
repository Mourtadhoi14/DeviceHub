package dev.devicehub.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import com.composables.icons.lucide.R as LucideR
import dev.devicehub.domain.model.DeviceCategory
import dev.devicehub.domain.model.Platform

/**
 * Lucide icons, referenced through their resource ids. Keeping one semantic mapping here
 * means screens never depend on a specific icon vendor.
 */
object DevIcons {
    val dashboard: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_layout_dashboard)
    val devices: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_monitor)
    val network: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_network)
    val automations: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_workflow)
    val settings: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_settings)
    val radar: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_radar)
    val star: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_star)
    val search: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_search)
    val plus: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_plus)
    val refresh: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_refresh_cw)
    val arrowLeft: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_arrow_left)
    val chevronRight: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_chevron_right)
    val wifi: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_wifi)
    val activity: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_activity)
    val shield: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_shield_check)
    val lock: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_lock)
    val lockOpen: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_lock_open)
    val disconnected: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_unplug)
    val upload: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_upload)
    val download: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_download)
    val file: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_file_text)
    val keyboard: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_keyboard)
    val power: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_power)
    val volume: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_volume_2)
    val play: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_play)
    val back: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_arrow_left)
    val home: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_house)
    val menu: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_list)
    val history: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_history)
    val clock: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_clock)
    val gauge: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_gauge)
    val server: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_server)
    val tv: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_tv)
    val gamepad: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_gamepad_2)
    val smartphone: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_smartphone)
    val cpu: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_cpu)
    val hardDrive: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_hard_drive)
    val terminal: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_terminal)
    val link: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_link)
    val plug: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_plug)
    val trash: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_trash_2)
    val pencil: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_pencil)
    val warning: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_triangle_alert)
    val check: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_circle_check)
    val close: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_x)
    val info: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_info)
    val eye: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_eye)
    val eyeOff: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_eye_off)
    val zap: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_zap)
    val packageIcon: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_package)
    val router: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_router)
    val scan: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_scan_line)
    val sun: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_sun)
    val moon: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_moon)
    val database: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_database)
    val unplug: Painter @Composable get() = disconnected
    val workflow: Painter @Composable get() = automations
    val arrowUp: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_arrow_up)
    val arrowDown: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_arrow_down)
    val arrowRight: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_arrow_right)

    @Composable
    fun forPlatform(platform: Platform): Painter = when (platform) {
        Platform.ANDROID -> smartphone
        Platform.ANDROID_TV -> tv
        Platform.WINDOWS -> monitorWindows
        Platform.LINUX -> terminal
        Platform.PLAYSTATION -> gamepad
        Platform.UNKNOWN -> plug
    }

    private val monitorWindows: Painter @Composable get() = painterResource(LucideR.drawable.lucide_ic_monitor)

    @Composable
    fun forCategory(category: DeviceCategory): Painter = when (category) {
        DeviceCategory.COMPUTER -> cpu
        DeviceCategory.TV -> tv
        DeviceCategory.CONSOLE -> gamepad
        DeviceCategory.PHONE -> smartphone
        DeviceCategory.SERVER -> server
        DeviceCategory.OTHER -> plug
    }
}
