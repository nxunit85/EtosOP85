package com.worktools.emptylog

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

/** Renders the main screens to PNGs (./gradlew recordPaparazziDebug) so the design can be checked without a phone. */
class ScreensTest {

    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.NEXUS_5, // 360x640 dp, a typical older phone
        theme = "android:Theme.Material.Light.NoActionBar",
    )

    private val now = System.currentTimeMillis()
    private val day = 24L * 3600_000L

    private val logs = listOf(
        LogEntry(1, now - 3 * 3600_000L, now - 3 * 3600_000L + 412_000L, "7-334-PB", ""),
        LogEntry(2, now - 2 * 3600_000L, now - 2 * 3600_000L + 655_000L, "5-226-P", ""),
        LogEntry(3, now - 3600_000L, now - 3600_000L + 298_000L, "7-334-PB", ""),
        LogEntry(4, now - day - 3600_000L, now - day - 3600_000L + 940_000L, "12-118-PD", ""),
        LogEntry(5, now - 2 * day, now - 2 * day + 510_000L, "5-226-P", ""),
    )
    private val stats = mapOf(
        dayKey(now) to DayStats(dayKey(now), 1520, 0),
        dayKey(now - day) to DayStats(dayKey(now - day), 1310, 60),
        dayKey(now - 2 * day) to DayStats(dayKey(now - 2 * day), 1180, 0),
    )
    private val norm = Norm()
    private val lostToday = logs.filter { dayKey(it.startedAt) == dayKey(now) }.sumOf { it.durationMs }

    private fun frame(content: @Composable (Float) -> Unit) = paparazzi.snapshot {
        CompositionLocalProvider(LocalInspectionMode provides true) {
        MaterialTheme(colorScheme = EtosColors, typography = CelTypography) {
            Box(Modifier.fillMaxSize()) {
                Image(
                    painterResource(R.drawable.bg_main),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                )
                BoxWithConstraints(Modifier.fillMaxSize()) { content((maxHeight * LOGO_SPACE).value) }
            }
        }
        }
    }

    @Test
    fun main_idle() = frame { ls ->
        MainScreen(
            logoSpace = ls, open = null, logs = logs,
            todayNorm = normLine(norm, stats[dayKey(now)], lostToday),
            onStart = {}, onLocationChange = {}, onStop = {}, onDiscard = {},
            onOpenDays = {}, onOpenNorm = {}, onOpenContacts = {}, onOpenStats = {}, onEdit = {},
        )
    }

    @Test
    fun main_running() = frame { ls ->
        MainScreen(
            logoSpace = ls, open = LogEntry(99, now - 754_000L, null, "7-334-P", ""), logs = logs,
            todayNorm = normLine(norm, stats[dayKey(now)], lostToday),
            onStart = {}, onLocationChange = {}, onStop = {}, onDiscard = {},
            onOpenDays = {}, onOpenNorm = {}, onOpenContacts = {}, onOpenStats = {}, onEdit = {},
        )
    }

    @Test
    fun norm() = frame { ls ->
        NormScreen(ls, dayKey(now), norm, stats[dayKey(now)], lostToday, {}, {}, {})
    }

    @Test
    fun days() = frame { ls ->
        DaysScreen(ls, logs, { k -> normLine(norm, stats[k], logs.filter { dayKey(it.startedAt) == k }.sumOf { it.durationMs }) }, {}, {})
    }

    @Test
    fun stats() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.NEXUS_5.copy(screenHeight = 4400))
        frame { ls -> StatsScreen(ls, computeStats(norm, logs, stats, now), {}) }
    }

    @Test
    fun contacts() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.NEXUS_5.copy(screenHeight = 3600))
        frame { ls -> ContactsScreen(ls, {}) }
    }

    @Test
    fun burst() = frame {
        Box(Modifier.fillMaxSize()) {
            BurstOverlay("LOGGED!", "+12:34", MidViolet, 7L, onDone = {})
        }
    }

    @Suppress("unused")
    private val keep = Color.Unspecified
}
