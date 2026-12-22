package com.worktools.emptylog

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Colour per position, used in the timeline and buttons. */
internal fun positionColor(p: Position): Color = when (p) {
    Position.CASE -> EtosBlue
    Position.UNIT -> RackOrange
    Position.ODD -> Gunmetal
}

private fun hm(min: Double) = formatHm(min.roundToInt())

/** Opens Android's clock picker (24 h). */
internal fun pickTime(context: android.content.Context, current: Long?, fallbackHour: Int, onPicked: (Int, Int) -> Unit) {
    val c = java.util.Calendar.getInstance()
    if (current != null) c.timeInMillis = current
    else {
        c.set(java.util.Calendar.HOUR_OF_DAY, fallbackHour)
        c.set(java.util.Calendar.MINUTE, 0)
    }
    android.app.TimePickerDialog(
        context,
        { _, h, m -> onPicked(h, m) },
        c.get(java.util.Calendar.HOUR_OF_DAY),
        c.get(java.util.Calendar.MINUTE),
        true,
    ).show()
}

/** Three big position buttons; the selected one is lit. */
@Composable
internal fun PositionPicker(selected: Position?, onPick: (Position) -> Unit, height: Int = 50) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Position.values().forEach { p ->
            val on = p == selected
            IndustrialButton(
                onClick = { onPick(p) },
                modifier = Modifier.weight(1f).height(height.dp),
                base = if (on) positionColor(p) else Steel,
                contentColor = if (on) (if (p == Position.ODD) HazardYellow else Color.White) else Ink,
                rivets = false,
                depth = if (on) 2.dp else 4.dp,
            ) { IndustrialLabel(p.short, fontSize = 13.sp, shadowColor = if (on) Color.Black else Color.White) }
        }
    }
}

@Composable
internal fun NormScreen(
    logoSpace: Float,
    key: String,
    norm: Norm,
    stats: DayStats?,
    swaps: List<Swap>,
    waits: List<LogEntry>,
    onSave: (DayStats) -> Unit,
    onSaveNorm: (Norm) -> Unit,
    onAddSwap: (Position, Long) -> Unit,
    onUpdateSwap: (Swap) -> Unit,
    onDeleteSwap: (Swap) -> Unit,
    onClearSwaps: () -> Unit,
    onBack: () -> Unit,
) {
    // Items and shift times are a draft until you press SAVE. Position changes save right away.
    var caseItems by remember(key) { mutableStateOf(stats?.items?.takeIf { it > 0 }?.toString() ?: "") }
    var unitItems by remember(key) { mutableStateOf(stats?.unitItems?.takeIf { it > 0 }?.toString() ?: "") }
    var shiftStart by remember(key) { mutableStateOf(stats?.shiftStart) }
    var shiftEnd by remember(key) { mutableStateOf(stats?.shiftEnd) }
    var showSettings by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Segment?>(null) }
    var addingSwap by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current

    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(key) {
        while (true) {
            tick = System.currentTimeMillis()
            delay(30_000)
        }
    }

    val caseCount = caseItems.toIntOrNull() ?: 0
    val unitCount = unitItems.toIntOrNull() ?: 0
    val itemsChanged = caseCount != (stats?.items ?: 0) || unitCount != (stats?.unitItems ?: 0)
    val dirty = itemsChanged || shiftStart != stats?.shiftStart || shiftEnd != stats?.shiftEnd

    // The day as it would be saved: used for every number on this screen.
    val draft = DayStats(
        day = key,
        items = caseCount,
        legacyOvertimeMin = stats?.legacyOvertimeMin ?: 0,
        shiftStart = shiftStart,
        shiftEnd = shiftEnd,
        itemsAt = if (itemsChanged) tick else stats?.itemsAt,
        unitItems = unitCount,
    )
    val running = draft.inProgress(tick)
    val eval = evalDay(norm, draft, swaps, waits, tick)

    fun save() {
        onSave(draft.copy(itemsAt = if (itemsChanged) System.currentTimeMillis() else stats?.itemsAt))
        focusManager.clearFocus()
        keyboard?.hide()
        Toast.makeText(context, t("Saved: {0} case · {1} unit items", caseCount, unitCount), Toast.LENGTH_SHORT).show()
    }

    fun leave() {
        if (dirty) confirmLeave = true else onBack()
    }

    BackHandler(enabled = dirty) { confirmLeave = true }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(t("Save changes?")) },
            text = { Text(t("You changed the items or shift times for this day but didn't save.")) },
            confirmButton = { TextButton(onClick = { confirmLeave = false; save(); onBack() }) { Text(t("Save")) } },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmLeave = false; onBack() }) { Text(t("Discard"), color = StopRed) }
                    TextButton(onClick = { confirmLeave = false }) { Text(t("Cancel")) }
                }
            },
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(logoSpace.dp))
        ScreenHeader(t("Norm · {0}", dayLabel(key)), ::leave)
        Spacer(Modifier.height(8.dp))

        // ------------------------------------------------ items + shift
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text(t("Case items"), fontWeight = FontWeight.Medium, color = EtosBlue)
                        NumField(caseItems, { caseItems = it.take(6) }, Modifier.fillMaxWidth(), big = true, onDone = ::save)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(t("Unit items"), fontWeight = FontWeight.Medium, color = RackOrange)
                        NumField(unitItems, { unitItems = it.take(6) }, Modifier.fillMaxWidth(), big = true, onDone = ::save)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(t("Shift"), fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TimeButton(t("Start"), shiftStart, Modifier.weight(1f)) {
                        pickTime(context, shiftStart, 6) { h, m ->
                            val start = timeOnDay(key, h, m)
                            shiftStart = start
                            shiftEnd?.let { e -> if (e <= start) shiftEnd = endAfter(start, e) }
                        }
                    }
                    TimeButton(t("End"), shiftEnd, Modifier.weight(1f)) {
                        val start = shiftStart
                        if (start == null) Toast.makeText(context, t("Set the shift start first"), Toast.LENGTH_SHORT).show()
                        else pickTime(context, shiftEnd, 15) { h, m -> shiftEnd = endAfter(start, timeOnDay(key, h, m)) }
                    }
                }
                if (shiftStart != null || shiftEnd != null) {
                    TextButton(onClick = { shiftStart = null; shiftEnd = null }) { Text(t("Clear shift times"), color = StopRed) }
                }
                Spacer(Modifier.height(8.dp))
                IndustrialButton(
                    onClick = ::save,
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                    base = if (dirty) OkGreen else Gunmetal,
                    contentColor = if (dirty) Color.White else HazardYellow,
                    depth = 6.dp,
                ) { IndustrialLabel(if (dirty) t("Save") else t("Saved ✓"), fontSize = 22.sp) }
                Text(
                    if (dirty) t("Not saved yet. Press SAVE (or ✓ on the keyboard).")
                    else if (stats != null) t("Saved: {0} case · {1} unit", stats.items, stats.unitItems) + (shiftText(stats)?.let { t(" · shift {0}", it) } ?: "")
                    else t("Nothing saved for this day yet."),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (dirty) RackOrange else Muted,
                    fontWeight = if (dirty) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        // ------------------------------------------------ positions timeline
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(t("Positions"), fontWeight = FontWeight.Bold)
                val start = shiftStart
                if (start == null) {
                    Text(
                        t("Set the shift start to track positions. Without it the day counts as {0} case picking.", formatHm(norm.netMin)),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                } else {
                    val end = shiftEnd ?: if (running) tick else start + norm.shiftMin * 60_000L
                    Text(
                        t("Tap a block to change it. Saved right away."),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                    Spacer(Modifier.height(6.dp))
                    segments(swaps, start, end).forEach { sg ->
                        Row(
                            Modifier.fillMaxWidth().clickable { editing = sg }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(14.dp).background(positionColor(sg.position), RoundedCornerShape(3.dp)))
                            Spacer(Modifier.width(8.dp))
                            Text(sg.position.label, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                            Text(
                                formatClock(sg.start) + "–" + (if (shiftEnd == null && running && sg.end >= end) "…" else formatClock(sg.end)),
                                fontFamily = FontFamily.Monospace,
                                fontSize = 13.sp,
                                color = Muted,
                            )
                            Text(
                                hm((sg.end - sg.start) / 60000.0),
                                Modifier.width(52.dp),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.End,
                            )
                        }
                        HorizontalDivider(color = Color(0x22000000))
                    }
                    Spacer(Modifier.height(8.dp))
                    IndustrialButton(
                        onClick = { addingSwap = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        rivets = false,
                        depth = 4.dp,
                    ) { IndustrialLabel(t("+ Add a swap I forgot"), fontSize = 13.sp) }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    t("Working time (breaks spread evenly): case {0} · unit {1} · odd job {2} = {3}", hm(eval.caseWorkMin), hm(eval.unitWorkMin), hm(eval.oddWorkMin), hm(eval.totalWorkMin)),
                    style = MaterialTheme.typography.bodySmall,
                    color = Ink,
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        // ------------------------------------------------ live pace (shift running)
        if (running) {
            val pace = livePace(norm, draft, swaps, tick)
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(t("LIVE PACE"), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = RackOrange)
                    if (pace == null) {
                        Text(t("Enter your case and/or unit items so far and press SAVE."), color = Muted, textAlign = TextAlign.Center)
                    } else {
                        RatingText(formatPct(pace.pctSoFar), pace.pctSoFar, fontSize = 44.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                        Text(
                            if (pace.aheadMin >= 0) t("{0} norm time ahead at {1}", formatAhead(pace.aheadMin), formatClock(draft.itemsAt ?: tick))
                            else t("{0} norm time behind at {1}", formatAhead(pace.aheadMin), formatClock(draft.itemsAt ?: tick)),
                            fontWeight = FontWeight.Bold,
                            color = if (pace.aheadMin >= 0) OkGreen else StopRed,
                        )
                        Spacer(Modifier.height(4.dp))
                        val needed = pace.neededPerHour
                        when {
                            !pace.current.hasNorm -> Text(t("Now on odd job: no norm, this time doesn't count."), color = Muted, textAlign = TextAlign.Center)
                            needed == null -> Text(t("Planned shift end passed."), color = Muted)
                            pace.itemsLeft == 0 -> Text(t("100% for the shift reached!"), fontWeight = FontWeight.Bold, color = OkGreen)
                            else -> Text(
                                t("Need {0} {1} items/h until {2} for 100% ({3} left)", needed.roundToInt(), pace.current.short.lowercase(), formatClock(pace.plannedEnd), pace.itemsLeft),
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                color = if (needed <= norm.rate(pace.current)) OkGreen else StopRed,
                            )
                        }
                        pace.projectedPct?.let {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                                Text(t("At this pace: "), style = MaterialTheme.typography.bodyMedium)
                                RatingText(formatPct(it), it, fontSize = 15.sp)
                            }
                        }
                        Text(
                            t("Assumes you stay on {0} until the planned end. Update your items now and then.", pace.current.label.lowercase()),
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // ------------------------------------------------ result
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (running) t("RATING SO FAR (COUNTS AFTER END SHIFT)") else t("RATING"),
                    fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = RackOrange,
                    textAlign = TextAlign.Center,
                )
                val pct = eval.pct
                if (pct != null) {
                    RatingText(formatPct(pct), pct, fontSize = 52.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                } else {
                    Text("—", fontSize = 52.sp, fontWeight = FontWeight.Black, color = Muted)
                }
                Text(
                    t("Norm time earned {0} in {1} of case + unit work", hm(eval.earnedMin), hm(eval.normWorkMin)),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (eval.hasItems && eval.normWorkMin >= 1.0) {
                    val ahead = eval.aheadMin
                    Text(
                        if (ahead >= 0) t("{0} ahead of 100%", formatAhead(ahead))
                        else t("{0} behind = {1} case or {2} unit items", formatAhead(ahead), (-ahead / 60.0 * norm.perHour).roundToInt(), (-ahead / 60.0 * norm.unitPerHour).roundToInt()),
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        color = if (ahead >= 0) OkGreen else StopRed,
                    )
                }
                Spacer(Modifier.height(10.dp))
                PositionResultRow(Position.CASE, eval.caseItems, eval.caseWorkMin, eval.casePct, norm.perHour)
                PositionResultRow(Position.UNIT, eval.unitItems, eval.unitWorkMin, eval.unitPct, norm.unitPerHour)
                PositionResultRow(Position.ODD, null, eval.oddWorkMin, null, null)
            }
        }
        Spacer(Modifier.height(8.dp))

        // ------------------------------------------------ PR waits
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(t("Empty locations"), fontWeight = FontWeight.Bold)
                if (eval.lostMin < 0.05) {
                    Text(t("No PR waiting time during case/unit work."), color = Muted)
                } else {
                    Text(t("Waiting for PR: {0}", formatDuration((eval.lostMin * 60000).toLong())))
                    val adj = eval.adjustedPct
                    if (adj != null && eval.hasItems) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(t("Rating excl. PR waits: "), fontWeight = FontWeight.Bold, color = EtosBlue)
                            RatingText(formatPct(adj), adj, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        // ------------------------------------------------ norm settings
        NormSettingsCard(norm, showSettings, { showSettings = !showSettings }, onSaveNorm)
        Spacer(Modifier.height(16.dp))
    }

    // ---- edit one timeline block
    editing?.let { sg ->
        // The first block always starts at the shift start; only its position can change.
        val first = shiftStart == null || sg.start <= shiftStart!!
        var pos by remember(sg) { mutableStateOf(sg.position) }
        var at by remember(sg) { mutableLongStateOf(sg.start) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(t("Change position")) },
            text = {
                Column {
                    PositionPicker(pos, { pos = it })
                    Spacer(Modifier.height(10.dp))
                    if (!first && sg.swapId != null) {
                        TextButton(onClick = { pickTime(context, at, 10) { h, m -> at = timeOnDay(key, h, m) } }) {
                            Text(t("From {0} (tap to change)", formatClock(at)))
                        }
                    } else {
                        Text(t("From the shift start ({0})", formatClock(sg.start)), color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val id = sg.swapId
                    val original = swaps.firstOrNull { it.id == id }
                    if (original != null) onUpdateSwap(original.copy(position = pos, at = if (first) original.at else at))
                    else onAddSwap(pos, shiftStart ?: sg.start) // old day without swaps
                    editing = null
                }) { Text(t("Save")) }
            },
            dismissButton = {
                Row {
                    val original = swaps.firstOrNull { it.id == sg.swapId }
                    if (!first && original != null) {
                        TextButton(onClick = { onDeleteSwap(original); editing = null }) { Text(t("Remove"), color = StopRed) }
                    }
                    TextButton(onClick = { editing = null }) { Text(t("Cancel")) }
                }
            },
        )
    }

    // ---- add a forgotten swap
    if (addingSwap) {
        var pos by remember { mutableStateOf(Position.UNIT) }
        var at by remember { mutableStateOf<Long?>(null) }
        AlertDialog(
            onDismissRequest = { addingSwap = false },
            title = { Text(t("Add a swap")) },
            text = {
                Column {
                    Text(t("Swapped to:"), style = MaterialTheme.typography.bodySmall, color = Muted)
                    Spacer(Modifier.height(4.dp))
                    PositionPicker(pos, { pos = it })
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = { pickTime(context, at, 10) { h, m -> at = timeOnDay(key, h, m) } }) {
                        Text(at?.let { t("At {0} (tap to change)", formatClock(it)) } ?: t("Pick the time…"))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val t = at
                    val start = shiftStart
                    if (t != null && start != null) {
                        // a time before the shift start belongs to the next day (night shift)
                        onAddSwap(pos, if (t < start) t + 24L * 3600_000L else t)
                        addingSwap = false
                    } else {
                        Toast.makeText(context, t("Pick the time first"), Toast.LENGTH_SHORT).show()
                    }
                }) { Text(t("Add")) }
            },
            dismissButton = { TextButton(onClick = { addingSwap = false }) { Text(t("Cancel")) } },
        )
    }
}

@Composable
private fun TimeButton(label: String, value: Long?, modifier: Modifier, onClick: () -> Unit) {
    IndustrialButton(
        onClick = onClick,
        modifier = modifier.height(64.dp),
        base = if (value != null) EtosBlue else Steel,
        contentColor = if (value != null) Color.White else Ink,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, fontSize = 12.sp)
            IndustrialLabel(value?.let { formatClock(it) } ?: t("Set"), fontSize = 20.sp,
                shadowColor = if (value != null) Color.Black else Color.White)
        }
    }
}

@Composable
private fun PositionResultRow(p: Position, items: Int?, workMin: Double, pct: Double?, rate: Double?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(positionColor(p), RoundedCornerShape(3.dp)))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(p.label, fontWeight = FontWeight.Medium)
            Text(
                (if (items != null) t("{0} items · ", items) else "") + hm(workMin) +
                    (if (rate != null) t(" · norm {0}/h", rate.roundToInt()) else t(" · no norm")),
                fontSize = 12.sp,
                color = Muted,
            )
        }
        if (pct != null) RatingText(formatPct(pct), pct, fontSize = 15.sp)
        else Text("—", color = Muted)
    }
}

@Composable
private fun NormSettingsCard(norm: Norm, open: Boolean, onToggle: () -> Unit, onSaveNorm: (Norm) -> Unit) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth().clickable(onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(t("Norm settings"), fontWeight = FontWeight.Bold)
                    Text(
                        t("Case {0}/h · unit {1}/h · {2} shift, {3} breaks", norm.perHour.roundToInt(), norm.unitPerHour.roundToInt(), formatHm(norm.shiftMin), formatHm(norm.breakMin)),
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
                    )
                }
                Text(if (open) "▲" else "▼", color = EtosBlue)
            }
            if (open) {
                var nCase by remember { mutableStateOf(norm.perHour.roundToInt().toString()) }
                var nUnit by remember { mutableStateOf(norm.unitPerHour.roundToInt().toString()) }
                var nShift by remember { mutableIntStateOf(norm.shiftMin) }
                var nBreak by remember { mutableIntStateOf(norm.breakMin) }
                val draft = Norm((nCase.toIntOrNull() ?: 0).toDouble(), nShift, nBreak, (nUnit.toIntOrNull() ?: 0).toDouble())
                val valid = draft.perHour > 0 && draft.unitPerHour > 0 && nShift > nBreak
                val changed = draft != norm
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Case items per hour"), Modifier.weight(1f), fontWeight = FontWeight.Medium)
                    NumField(nCase, { nCase = it.take(4) }, Modifier.width(110.dp))
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(t("Unit items per hour"), Modifier.weight(1f), fontWeight = FontWeight.Medium)
                    NumField(nUnit, { nUnit = it.take(4) }, Modifier.width(110.dp))
                }
                Spacer(Modifier.height(6.dp))
                HmField(t("Shift"), norm.shiftMin, "normShift") { nShift = it }
                Spacer(Modifier.height(6.dp))
                HmField(t("Breaks"), norm.breakMin, "normBreak") { nBreak = it }
                Text(
                    if (valid) t("Odd job has no norm and isn't part of the rating.")
                    else t("Both norms must be above 0 and the shift longer than the breaks"),
                    color = if (valid) Muted else StopRed,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                IndustrialButton(
                    onClick = {
                        if (valid) {
                            onSaveNorm(draft)
                            focusManager.clearFocus()
                            Toast.makeText(context, t("Norm saved"), Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    base = if (changed && valid) OkGreen else Gunmetal,
                    contentColor = if (changed && valid) Color.White else HazardYellow,
                ) { IndustrialLabel(if (changed) t("Save norm") else t("Norm saved ✓"), fontSize = 18.sp) }
            }
        }
    }
}
