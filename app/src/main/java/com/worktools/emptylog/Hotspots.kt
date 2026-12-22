package com.worktools.emptylog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar

enum class HotPeriod(private val labelEn: String, val days: Int?) {
    WEEK("7 days", 7), MONTH("30 days", 30), ALL("All time", null);

    val label: String get() = t(labelEn)
}

data class HotBar(val label: String, val count: Int, val totalMs: Long)

data class Hotspots(
    val total: Int,
    val totalMs: Long,
    val aisles: List<HotBar>,
    val locations: List<HotBar>,
    val levels: List<HotBar>,
    val hours: List<HotBar>,
)

fun computeHotspots(logs: List<LogEntry>, period: HotPeriod, now: Long): Hotspots {
    val from = period.days?.let { now - it * 24L * 3600_000L }
    val inRange = logs.filter { it.stoppedAt != null && (from == null || it.startedAt >= from) }
    val located = inRange.filter { isValidLocation(it.location) }

    fun bars(groups: Map<String, List<LogEntry>>): List<HotBar> = groups
        .map { (k, v) -> HotBar(k, v.size, v.sumOf { it.durationMs }) }
        .sortedWith(compareByDescending<HotBar> { it.count }.thenByDescending { it.totalMs })

    // Level = the slot letters (P, PA..PD), ignoring the optional number after it.
    val levels = located.groupBy { parseLocation(it.location).slot }
    val hourOf = { e: LogEntry -> Calendar.getInstance().apply { timeInMillis = e.startedAt }.get(Calendar.HOUR_OF_DAY) }
    val byHour = inRange.groupBy(hourOf)
    val hours = if (byHour.isEmpty()) emptyList() else (byHour.keys.min()..byHour.keys.max()).map { h ->
        val v = byHour[h].orEmpty()
        HotBar("%02d:00".format(h), v.size, v.sumOf { it.durationMs })
    }

    return Hotspots(
        total = inRange.size,
        totalMs = inRange.sumOf { it.durationMs },
        aisles = bars(located.groupBy { t("Aisle ") + it.location.substringBefore("-") }).take(10),
        locations = bars(located.groupBy { it.location }).take(10),
        levels = SLOTS.map { s -> levels[s].orEmpty().let { HotBar(s, it.size, it.sumOf { e -> e.durationMs }) } },
        hours = hours,
    )
}

@Composable
private fun BarRow(bar: HotBar, max: Int, color: Color, labelWidth: Int = 92) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            bar.label,
            Modifier.width(labelWidth.dp),
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.weight(1f).height(18.dp)) {
            val f = if (max > 0) bar.count.toFloat() / max else 0f
            if (bar.count > 0) {
                Box(
                    Modifier
                        .fillMaxWidth(f.coerceIn(0.03f, 1f))
                        .height(18.dp)
                        .background(color, RoundedCornerShape(4.dp)),
                )
            }
        }
        Text(
            if (bar.count > 0) "${bar.count}× · ${formatDuration(bar.totalMs)}" else "—",
            Modifier.width(104.dp).padding(start = 8.dp),
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            color = if (bar.count > 0) Ink else Muted,
            maxLines = 1,
        )
    }
}

@Composable
private fun BarCard(title: String, subtitle: String, bars: List<HotBar>, color: Color, labelWidth: Int = 92) {
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
            Spacer(Modifier.height(8.dp))
            val max = bars.maxOfOrNull { it.count } ?: 0
            bars.forEach { BarRow(it, max, color, labelWidth) }
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
internal fun HotspotsScreen(logoSpace: Float, logs: List<LogEntry>, onBack: () -> Unit) {
    var period by rememberSaveable { mutableStateOf(HotPeriod.MONTH) }
    val data = computeHotspots(logs, period, System.currentTimeMillis())

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(logoSpace.dp))
        ScreenHeader(t("Hotspots"), onBack)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HotPeriod.values().forEach { p ->
                val selected = p == period
                IndustrialButton(
                    onClick = { period = p },
                    modifier = Modifier.weight(1f).height(48.dp),
                    base = if (selected) EtosBlue else Steel,
                    contentColor = if (selected) Color.White else Ink,
                    rivets = false,
                    depth = if (selected) 2.dp else 4.dp,
                ) {
                    IndustrialLabel(p.label, fontSize = 13.sp, shadowColor = if (selected) Color.Black else Color.White)
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        if (data.total == 0) {
            PanelCard(Modifier.fillMaxWidth()) {
                Text(t("No empty locations logged in this period."), color = Muted, modifier = Modifier.padding(16.dp))
            }
        } else {
            PanelCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(t("{0} empty locations", data.total), fontWeight = FontWeight.Bold)
                        Text(t("Bars show how often; time is the total PR wait"), style = MaterialTheme.typography.bodySmall, color = Muted)
                    }
                    Text(formatDuration(data.totalMs), fontSize = 24.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, color = RackOrange)
                }
            }
            Spacer(Modifier.height(8.dp))
            BarCard(t("By aisle"), t("Which aisles run empty most"), data.aisles, RackOrange)
            BarCard(t("Top locations"), t("Exact locations that keep running empty"), data.locations, EtosBlue, labelWidth = 104)
            BarCard(t("By level"), t("P = standalone · PA–PD = shelf levels"), data.levels, Gunmetal, labelWidth = 48)
            BarCard(t("By time of day"), t("When you find empty locations (start of the wait)"), data.hours, StopRed, labelWidth = 60)
        }
        Spacer(Modifier.height(16.dp))
    }
}
