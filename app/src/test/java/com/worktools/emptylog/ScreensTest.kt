package com.worktools.emptylog

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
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
import org.junit.After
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
        LogEntry(1, now - 3 * 3600_000L, now - 3 * 3600_000L + 412_000L, "7-334-PB", "Reach truck busy, waited at the dock"),
        LogEntry(2, now - 2 * 3600_000L, now - 2 * 3600_000L + 655_000L, "5-547-P4", ""),
        LogEntry(3, now - 3600_000L, now - 3600_000L + 298_000L, "7-334-PB", ""),
        LogEntry(4, now - day - 3600_000L, now - day - 3600_000L + 940_000L, "12-118-PD", ""),
        LogEntry(5, now - 2 * day, now - 2 * day + 510_000L, "5-226-P", ""),
    )
    private val stats = mapOf(
        dayKey(now) to DayStats(dayKey(now), 640, 0, shiftStart = now - 4 * 3600_000L, itemsAt = now - 10 * 60_000L),
        dayKey(now - day) to DayStats(dayKey(now - day), 1310, 0, now - day - 9 * 3600_000L, now - day - 3600_000L + 30 * 60_000L),
        dayKey(now - 2 * day) to DayStats(dayKey(now - 2 * day), 1180, 0),
    )
    private val norm = Norm()
    private val lostToday = logs.filter { dayKey(it.startedAt) == dayKey(now) }.sumOf { it.durationMs }

    private fun frame(content: @Composable (Float) -> Unit) = paparazzi.snapshot {
        CompositionLocalProvider(LocalInspectionMode provides true) {
        MaterialTheme(colorScheme = EtosColors) {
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

    private val swapsByDay = mapOf(
        dayKey(now) to listOf(
            Swap(1, dayKey(now), Position.CASE, now - 4 * 3600_000L),
            Swap(2, dayKey(now), Position.UNIT, now - 2 * 3600_000L),
        ),
        dayKey(now - day) to listOf(
            Swap(3, dayKey(now - day), Position.CASE, now - day - 9 * 3600_000L),
            Swap(4, dayKey(now - day), Position.ODD, now - day - 6 * 3600_000L),
            Swap(5, dayKey(now - day), Position.UNIT, now - day - 5 * 3600_000L),
        ),
    )

    @androidx.compose.runtime.Composable
    private fun normScreen(ls: Float, key: String) = NormScreen(
        logoSpace = ls, key = key, norm = norm, stats = stats[key]?.copy(unitItems = 900),
        swaps = swapsByDay[key].orEmpty(), waits = logs.filter { dayKey(it.startedAt) == key },
        onSave = {}, onSaveNorm = {}, onAddSwap = { _, _ -> }, onUpdateSwap = {}, onDeleteSwap = {}, onClearSwaps = {}, onBack = {},
    )

    @Test
    fun main_idle() = frame { ls ->
        MainScreen(
            logoSpace = ls, open = null, logs = logs,
            todayNorm = normLine(norm, stats[dayKey(now)], swapsByDay[dayKey(now)].orEmpty(), logs.filter { dayKey(it.startedAt) == dayKey(now) }),
            shift = stats[dayKey(now)], onShiftStart = {}, onShiftEnd = {}, norm = norm,
            shiftSwaps = swapsByDay[dayKey(now)].orEmpty(),
            onStart = {}, onLocationChange = {}, onStop = {}, onDiscard = {},
            onOpenDays = {}, onOpenNorm = {}, onOpenContacts = {}, onOpenStats = {}, onEdit = {},
        )
    }

    @Test
    fun main_running() = frame { ls ->
        MainScreen(
            logoSpace = ls, open = LogEntry(99, now - 754_000L, null, "5-547-P4", ""), logs = logs,
            todayNorm = normLine(norm, stats[dayKey(now)], swapsByDay[dayKey(now)].orEmpty(), logs.filter { dayKey(it.startedAt) == dayKey(now) }),
            shift = stats[dayKey(now)], onShiftStart = {}, onShiftEnd = {}, norm = norm,
            shiftSwaps = swapsByDay[dayKey(now)].orEmpty(),
            onStart = {}, onLocationChange = {}, onStop = {}, onDiscard = {},
            onOpenDays = {}, onOpenNorm = {}, onOpenContacts = {}, onOpenStats = {}, onEdit = {},
        )
    }

    @Test
    fun norm() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.NEXUS_5.copy(screenHeight = 7600))
        frame { ls -> normScreen(ls, dayKey(now - day)) }
    }

    @Test
    fun norm_live() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.NEXUS_5.copy(screenHeight = 7600))
        frame { ls -> normScreen(ls, dayKey(now)) }
    }

    @Test
    fun hotspots() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.NEXUS_5.copy(screenHeight = 3000))
        frame { ls -> HotspotsScreen(ls, logs, {}) }
    }

    @Test
    fun qr() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.NEXUS_5.copy(screenHeight = 3900))
        frame { ls -> QrScreen(ls, listOf("5-547-P4", "7-334-PB", "5-226-P", "12-118-PD"), {}) }
    }

    @Test
    fun main_idle_tall() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.NEXUS_5.copy(screenHeight = 4300))
        frame { ls ->
            MainScreen(
                logoSpace = ls, open = null, logs = logs,
                todayNorm = normLine(norm, stats[dayKey(now)], swapsByDay[dayKey(now)].orEmpty(), logs.filter { dayKey(it.startedAt) == dayKey(now) }),
                shift = stats[dayKey(now)], onShiftStart = {}, onShiftEnd = {}, norm = norm,
            shiftSwaps = swapsByDay[dayKey(now)].orEmpty(),
                onStart = {}, onLocationChange = {}, onStop = {}, onDiscard = {},
                onOpenDays = {}, onOpenNorm = {}, onOpenContacts = {}, onOpenStats = {}, onEdit = {},
            )
        }
    }

    @Test
    fun days() = frame { ls ->
        DaysScreen(ls, logs, { k -> normLine(norm, stats[k], swapsByDay[k].orEmpty(), logs.filter { dayKey(it.startedAt) == k }) }, {}, {})
    }

    @Test
    fun stats() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.NEXUS_5.copy(screenHeight = 4400))
        frame { ls -> StatsScreen(ls, computeStats(norm, logs, stats, now, swapsByDay), {}) }
    }

    @Test
    fun contacts() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.NEXUS_5.copy(screenHeight = 3600))
        frame { ls -> ContactsScreen(ls, {}) }
    }

    @After
    fun backToEnglish() = I18n.use(Lang.EN)

    // ---- Polish and Dutch: same screens, rendered in phone-sized parts to catch texts that don't fit.
    private fun parts(l: Lang, totalDp: Int, content: @Composable (Float) -> Unit) {
        I18n.use(l)
        val logo = 640f * LOGO_SPACE
        var off = 0
        while (off < totalDp) {
            val y = off
            paparazzi.snapshot(name = "part${off / 600}") {
                CompositionLocalProvider(LocalInspectionMode provides true) {
                    MaterialTheme(colorScheme = EtosColors) {
                        Box(Modifier.fillMaxSize().clipToBounds()) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .wrapContentHeight(Alignment.Top, unbounded = true)
                                    .offset(y = (-y).dp)
                                    .requiredHeight(totalDp.dp),
                            ) {
                                Image(
                                    painterResource(R.drawable.bg_main), contentDescription = null,
                                    modifier = Modifier.fillMaxWidth().height(640.dp),
                                    contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                                )
                                content(logo)
                            }
                        }
                    }
                }
            }
            off += 600
        }
    }

    @Composable
    private fun mainIdle(ls: Float) = MainScreen(
        logoSpace = ls, open = null, logs = logs,
        todayNorm = normLine(norm, stats[dayKey(now)], swapsByDay[dayKey(now)].orEmpty(), logs.filter { dayKey(it.startedAt) == dayKey(now) }),
        shift = stats[dayKey(now)], onShiftStart = {}, onShiftEnd = {}, norm = norm,
        shiftSwaps = swapsByDay[dayKey(now)].orEmpty(),
        onStart = {}, onLocationChange = {}, onStop = {}, onDiscard = {},
        onOpenDays = {}, onOpenNorm = {}, onOpenContacts = {}, onOpenStats = {}, onEdit = {},
    )

    @Composable
    private fun mainRunning(ls: Float) = MainScreen(
        logoSpace = ls, open = LogEntry(99, now - 754_000L, null, "5-547-P4", ""), logs = logs,
        todayNorm = normLine(norm, stats[dayKey(now)], swapsByDay[dayKey(now)].orEmpty(), logs.filter { dayKey(it.startedAt) == dayKey(now) }),
        shift = stats[dayKey(now)], onShiftStart = {}, onShiftEnd = {}, norm = norm,
        shiftSwaps = swapsByDay[dayKey(now)].orEmpty(),
        onStart = {}, onLocationChange = {}, onStop = {}, onDiscard = {},
        onOpenDays = {}, onOpenNorm = {}, onOpenContacts = {}, onOpenStats = {}, onEdit = {},
    )

    @Test fun pl_main_idle() = parts(Lang.PL, 1450) { mainIdle(it) }
    @Test fun nl_main_idle() = parts(Lang.NL, 1450) { mainIdle(it) }
    @Test fun pl_main_running() = parts(Lang.PL, 1000) { mainRunning(it) }
    @Test fun nl_main_running() = parts(Lang.NL, 1000) { mainRunning(it) }
    @Test fun pl_norm_live() = parts(Lang.PL, 2550) { normScreen(it, dayKey(now)) }
    @Test fun nl_norm_live() = parts(Lang.NL, 2550) { normScreen(it, dayKey(now)) }
    @Test fun pl_stats() = parts(Lang.PL, 1500) { StatsScreen(it, computeStats(norm, logs, stats, now, swapsByDay), {}) }
    @Test fun nl_stats() = parts(Lang.NL, 1500) { StatsScreen(it, computeStats(norm, logs, stats, now, swapsByDay), {}) }
    @Test fun pl_qr() = parts(Lang.PL, 1300) { QrScreen(it, listOf("5-547-P4", "7-334-PB", "5-226-P", "12-118-PD"), {}) }
    @Test fun nl_qr() = parts(Lang.NL, 1300) { QrScreen(it, listOf("5-547-P4", "7-334-PB", "5-226-P", "12-118-PD"), {}) }
    @Test fun pl_contacts() = parts(Lang.PL, 1250) { ContactsScreen(it, {}) }
    @Test fun nl_contacts() = parts(Lang.NL, 1250) { ContactsScreen(it, {}) }
    @Test fun pl_hotspots() = parts(Lang.PL, 1000) { HotspotsScreen(it, logs, {}) }
    @Test fun nl_hotspots() = parts(Lang.NL, 1000) { HotspotsScreen(it, logs, {}) }
    @Test fun pl_days() = parts(Lang.PL, 640) { DaysScreen(it, logs, { k -> normLine(norm, stats[k], swapsByDay[k].orEmpty(), logs.filter { d -> dayKey(d.startedAt) == k }) }, {}, {}) }
    @Test fun nl_days() = parts(Lang.NL, 640) { DaysScreen(it, logs, { k -> normLine(norm, stats[k], swapsByDay[k].orEmpty(), logs.filter { d -> dayKey(d.startedAt) == k }) }, {}, {}) }

    @Suppress("unused")
    private val keep = Color.Unspecified
}
