package com.worktools.emptylog

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import android.media.MediaPlayer
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt


/** Part of the screen height kept free at the top so the logo on the background stays visible. */
internal const val LOGO_SPACE = 0.31f

class MainActivity : ComponentActivity() {

    private val showJoke = mutableStateOf(false)
    private val shakeDetector = ShakeDetector {
        showJoke.value = true
        playTrombone()
    }
    private var player: MediaPlayer? = null
    private var sensorManager: SensorManager? = null
    private var accelerometer: Sensor? = null
    private val askNotifications =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Reminders (PR honk, shift end) need a notification channel and the alarms re-created.
        Reminders.createChannels(applicationContext)
        Reminders.restore(applicationContext)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        // Never let the phone go to sleep while the app is open (only while it's on screen).
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val db = LogDb(applicationContext)
        val normSettings = NormSettings(applicationContext)
        setContent {
            MaterialTheme(colorScheme = EtosColors) {
                Box(Modifier.fillMaxSize()) {
                    EmptyLogApp(db, normSettings)
                    if (showJoke.value) {
                        JokeOverlay(onDismiss = {
                            showJoke.value = false
                            stopTrombone()
                        })
                    }
                }
            }
        }
    }

    // Only listen for shakes while the app is on screen (saves battery).
    override fun onResume() {
        super.onResume()
        accelerometer?.let { sensorManager?.registerListener(shakeDetector, it, SensorManager.SENSOR_DELAY_UI) }
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(shakeDetector)
        stopTrombone()
    }

    /** Sad trombone for the shake joke. Restarts from the beginning on every shake. */
    private fun playTrombone() {
        stopTrombone()
        val mp = MediaPlayer.create(this, R.raw.sad_trombone) ?: return
        mp.setOnCompletionListener {
            it.release()
            if (player === it) player = null
        }
        player = mp
        mp.start()
    }

    private fun stopTrombone() {
        player?.let {
            try {
                if (it.isPlaying) it.stop()
            } catch (e: IllegalStateException) {
                // already stopped
            }
            it.release()
        }
        player = null
    }
}

private sealed class Screen {
    object Main : Screen()
    object Days : Screen()
    data class Day(val key: String) : Screen()
    data class NormCalc(val key: String, val back: Screen) : Screen()
    object Contacts : Screen()
    object Stats : Screen()
    object Hotspots : Screen()
    object Qr : Screen()
}

@Composable
fun EmptyLogApp(db: LogDb, normSettings: NormSettings) {
    var open by remember { mutableStateOf(db.openEntry()) }
    var logs by remember { mutableStateOf(db.finished()) }
    var norm by remember { mutableStateOf(normSettings.load()) }
    var stats by remember { mutableStateOf(db.allDayStats()) }
    val lostByDay = remember(logs) {
        logs.groupBy { dayKey(it.startedAt) }.mapValues { e -> e.value.sumOf { it.durationMs } }
    }
    fun lineFor(key: String) = normLine(norm, stats[key], lostByDay[key] ?: 0L)

    /** Today's key, or the day of a shift that is still running (e.g. a night shift past midnight). */
    fun shiftDayKey(): String {
        val now = System.currentTimeMillis()
        val running = stats.values
            .filter { it.shiftStart != null && it.shiftEnd == null && now - it.shiftStart < 20L * 3600_000L }
            .maxByOrNull { it.shiftStart!! }
        return running?.day ?: dayKey(now)
    }
    var screen by remember { mutableStateOf<Screen>(Screen.Main) }
    var editing by remember { mutableStateOf<LogEntry?>(null) }
    var exporting by remember { mutableStateOf(false) }
    val context = LocalContext.current

    fun reload() {
        open = db.openEntry()
        logs = db.finished()
    }

    BackHandler(enabled = screen != Screen.Main) {
        screen = when (val s = screen) {
            is Screen.Day -> Screen.Days
            is Screen.NormCalc -> s.back
            else -> Screen.Main
        }
    }

    Box(Modifier.fillMaxSize()) {
        Image(
            painter = painterResource(R.drawable.bg_main),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
            alignment = Alignment.TopCenter,
        )

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val logoSpace = maxHeight * LOGO_SPACE
            when (val s = screen) {
                Screen.Main -> MainScreen(
                    logoSpace = logoSpace.value,
                    open = open,
                    logs = logs,
                    todayNorm = lineFor(dayKey(System.currentTimeMillis())),
                    shift = stats[shiftDayKey()],
                    onShiftStart = {
                        val now = System.currentTimeMillis()
                        val key = dayKey(now)
                        val cur = stats[key] ?: DayStats(key, 0)
                        db.saveDayStats(cur.copy(shiftStart = now, shiftEnd = null))
                        stats = db.allDayStats()
                        Reminders.scheduleShiftEnd(context, now, norm)
                    },
                    onShiftEnd = {
                        val key = shiftDayKey()
                        stats[key]?.let { cur ->
                            db.saveDayStats(cur.copy(shiftEnd = System.currentTimeMillis()))
                            stats = db.allDayStats()
                            Reminders.cancelShiftEnd(context)
                        }
                    },
                    onStart = {
                        val e = db.start(System.currentTimeMillis())
                        Reminders.schedulePrHonk(context, e.startedAt)
                        reload()
                    },
                    onLocationChange = { loc -> open?.let { db.setLocation(it.id, loc) } },
                    onStop = {
                        open?.let { db.stop(it.id, System.currentTimeMillis()) }
                        Reminders.cancelPrHonk(context)
                        reload()
                    },
                    onDiscard = {
                        open?.let { db.delete(it.id) }
                        Reminders.cancelPrHonk(context)
                        reload()
                    },
                    onOpenDays = { screen = Screen.Days },
                    onOpenNorm = { screen = Screen.NormCalc(shiftDayKey(), Screen.Main) },
                    onOpenContacts = { screen = Screen.Contacts },
                    onOpenHotspots = { screen = Screen.Hotspots },
                    onOpenQr = { screen = Screen.Qr },
                    onExport = { exporting = true },
                    norm = norm,
                    onOpenStats = { screen = Screen.Stats },
                    onEdit = { editing = it },
                )
                Screen.Days -> DaysScreen(
                    logoSpace = logoSpace.value,
                    logs = logs,
                    normFor = { key -> lineFor(key) },
                    onBack = { screen = Screen.Main },
                    onOpenDay = { screen = Screen.Day(it) },
                )
                is Screen.Day -> DayScreen(
                    logoSpace = logoSpace.value,
                    key = s.key,
                    entries = logs.filter { dayKey(it.startedAt) == s.key }.sortedBy { it.startedAt },
                    norm = lineFor(s.key),
                    onBack = { screen = Screen.Days },
                    onOpenNorm = { screen = Screen.NormCalc(s.key, s) },
                    onExport = {
                        val now = System.currentTimeMillis()
                        exportReport(context, buildReport(reportRange(ReportPeriod.DAY, now, s.key), norm, logs, stats, now))
                    },
                    onEdit = { editing = it },
                )
                is Screen.NormCalc -> NormScreen(
                    logoSpace = logoSpace.value,
                    key = s.key,
                    norm = norm,
                    stats = stats[s.key],
                    lostMs = logs.filter { dayKey(it.startedAt) == s.key }.sumOf { it.durationMs },
                    onSave = { st ->
                        db.saveDayStats(st)
                        stats = db.allDayStats()
                        Reminders.restore(context)
                    },
                    onSaveNorm = { n -> normSettings.save(n); norm = n },
                    onBack = { screen = s.back },
                )
                Screen.Stats -> StatsScreen(
                    logoSpace = logoSpace.value,
                    data = computeStats(norm, logs, stats, System.currentTimeMillis()),
                    onBack = { screen = Screen.Main },
                )
                Screen.Contacts -> ContactsScreen(
                    logoSpace = logoSpace.value,
                    onBack = { screen = Screen.Main },
                )
                Screen.Hotspots -> HotspotsScreen(
                    logoSpace = logoSpace.value,
                    logs = logs,
                    onBack = { screen = Screen.Main },
                )
                Screen.Qr -> QrScreen(
                    logoSpace = logoSpace.value,
                    recentLocations = logs.map { it.location }.filter { isValidLocation(it) }.distinct().take(6),
                    onBack = { screen = Screen.Main },
                )
            }
        }
    }

    if (exporting) {
        ExportDialog(
            onPick = { period ->
                exporting = false
                val now = System.currentTimeMillis()
                exportReport(context, buildReport(reportRange(period, now), norm, logs, stats, now))
            },
            onDismiss = { exporting = false },
        )
    }

    editing?.let { entry ->
        EditDialog(
            entry = entry,
            onSave = { loc, note -> db.updateEntry(entry.id, loc, note); editing = null; reload() },
            onDelete = { db.delete(entry.id); editing = null; reload() },
            onDismiss = { editing = null },
        )
    }
}

// ---------------------------------------------------------------- Shake joke

@Composable
private fun JokeOverlay(onDismiss: () -> Unit) {
    BackHandler(onBack = onDismiss)
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
    ) {
        Image(
            painter = painterResource(R.drawable.shake_joke),
            contentDescription = "Still chatting?",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Fit,
        )
    }
}

// ---------------------------------------------------------------- Main screen

@Composable
internal fun MainScreen(
    logoSpace: Float,
    open: LogEntry?,
    logs: List<LogEntry>,
    todayNorm: NormLine?,
    shift: DayStats?,
    onShiftStart: () -> Unit,
    onShiftEnd: () -> Unit,
    onStart: () -> Unit,
    onLocationChange: (String) -> Unit,
    onStop: () -> Unit,
    onDiscard: () -> Unit,
    onOpenDays: () -> Unit,
    onOpenNorm: () -> Unit,
    onOpenContacts: () -> Unit,
    onOpenStats: () -> Unit,
    onOpenHotspots: () -> Unit = {},
    onOpenQr: () -> Unit = {},
    onExport: () -> Unit = {},
    norm: Norm = Norm(),
    onEdit: (LogEntry) -> Unit,
) {
    val todayKey = dayKey(System.currentTimeMillis())
    val today = logs.filter { dayKey(it.startedAt) == todayKey }

    if (open != null) {
        // Timer running: scrollable so STOP stays reachable while the keyboard is open.
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(logoSpace.dp))
            RunningPanel(open, onLocationChange, onStop, onDiscard)
            Spacer(Modifier.height(12.dp))
            TotalCard(title = "Today", entries = today, extra = todayNorm, onClick = onOpenDays)
            Spacer(Modifier.height(16.dp))
        }
        return
    }

    // Scrolls when it doesn't fit (small phones), so nothing is ever cut off.
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(logoSpace.dp))
        ShiftBar(shift, norm, onShiftStart, onShiftEnd, onOpenNorm)
        Spacer(Modifier.height(10.dp))
        IndustrialButton(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().height(112.dp),
            base = Gunmetal,
            contentColor = Color.White,
            hazard = true,
            corner = 14.dp,
            depth = 7.dp,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IndustrialLabel("Start", fontSize = 40.sp)
                Text("Empty location - PR requested", fontSize = 13.sp, color = Color.White.copy(alpha = 0.9f))
            }
        }
        Spacer(Modifier.height(12.dp))
        TotalCard(title = "Today", entries = today, extra = todayNorm, onClick = onOpenDays)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton("Days", onOpenDays, Modifier.weight(1f))
            PanelButton("Norm", onOpenNorm, Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton("Stats", onOpenStats, Modifier.weight(1f))
            PanelButton("Hotspots", onOpenHotspots, Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton("Export", onExport, Modifier.weight(1f))
            PanelButton("QR code", onOpenQr, Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        PanelButton("Contacts", onOpenContacts, Modifier.fillMaxWidth())
        Spacer(Modifier.height(10.dp))
        PanelCard(Modifier.fillMaxWidth()) {
            if (today.isEmpty()) {
                Text("No empty locations logged yet", color = Muted, modifier = Modifier.padding(16.dp))
            } else {
                today.forEach { e ->
                    LogRow(e, onEdit)
                    HorizontalDivider(color = Color(0x22000000))
                }
            }
        }
        Signature()
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun RunningPanel(
    entry: LogEntry,
    onLocationChange: (String) -> Unit,
    onStop: () -> Unit,
    onDiscard: () -> Unit,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(entry.id) {
        while (true) {
            now = System.currentTimeMillis()
            delay(250)
        }
    }
    var parts by remember(entry.id) { mutableStateOf(parseLocation(entry.location)) }
    var confirmStop by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }

    PanelCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "LOCATION EMPTY FOR",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp,
                color = RackOrange,
            )
            Text(
                formatDuration(now - entry.startedAt),
                fontSize = 56.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = Ink,
            )
            Text("since ${formatTime(entry.startedAt)}", fontSize = 13.sp, color = Muted)
            Spacer(Modifier.height(12.dp))
            LocationInput(
                parts = parts,
                autoFocus = entry.location.isEmpty(),
                onChange = { p ->
                    parts = p
                    onLocationChange(p.asString())
                },
            )
            Spacer(Modifier.height(16.dp))
            IndustrialButton(
                onClick = { if (isValidLocation(parts.asString())) onStop() else confirmStop = true },
                modifier = Modifier.fillMaxWidth().height(104.dp),
                base = StopRed,
                contentColor = Color.White,
                hazard = true,
                corner = 14.dp,
                depth = 7.dp,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IndustrialLabel("Stop", fontSize = 36.sp)
                    Text("Ready to pick", fontSize = 13.sp, color = Color.White.copy(alpha = 0.9f))
                }
            }
            TextButton(onClick = { confirmDiscard = true }) {
                Text("Discard (started by mistake)", color = Muted)
            }
        }
    }

    if (confirmStop) {
        AlertDialog(
            onDismissRequest = { confirmStop = false },
            title = { Text("Location incomplete") },
            text = { Text("Stop anyway? You can fix the location later by tapping the log.") },
            confirmButton = {
                TextButton(onClick = { confirmStop = false; onStop() }) { Text("Stop anyway") }
            },
            dismissButton = {
                TextButton(onClick = { confirmStop = false }) { Text("Back") }
            },
        )
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard this timer?") },
            text = { Text("It will not be counted in the daily total.") },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; onDiscard() }) {
                    Text("Discard", color = StopRed)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("Keep") }
            },
        )
    }
}

@Composable
internal fun LocationInput(parts: LocationParts, autoFocus: Boolean, onChange: (LocationParts) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (autoFocus) {
            delay(150)
            try {
                focus.requestFocus()
            } catch (e: IllegalStateException) {
                // Field not attached yet; the user can just tap it.
            }
        }
    }
    val big = TextStyle(fontSize = 24.sp, fontFamily = FontFamily.Monospace, color = Ink)

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = parts.aisle,
                onValueChange = { v -> onChange(parts.copy(aisle = v.filter { it.isDigit() }.take(2))) },
                label = { Text("Aisle") },
                singleLine = true,
                textStyle = big,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
            Text(" - ", fontSize = 24.sp, color = Ink)
            OutlinedTextField(
                value = parts.position,
                onValueChange = { v -> onChange(parts.copy(position = v.filter { it.isDigit() }.take(4))) },
                label = { Text("Position") },
                singleLine = true,
                textStyle = big,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                modifier = Modifier.weight(1.4f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SLOTS.forEach { slot ->
                val mod = Modifier.weight(1f).height(56.dp)
                val click = { onChange(parts.copy(slot = slot)) }
                val selected = parts.slot == slot
                IndustrialButton(
                    onClick = click,
                    modifier = mod,
                    base = if (selected) EtosBlue else Steel,
                    contentColor = if (selected) Color.White else Ink,
                    rivets = false,
                    corner = 8.dp,
                    depth = if (selected) 2.dp else 5.dp,
                ) {
                    IndustrialLabel(slot, fontSize = 17.sp, shadowColor = if (selected) Color.Black else Color.White)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Number after the letter", color = Ink, style = MaterialTheme.typography.bodyMedium)
                Text("Only if the location has one, e.g. P4", color = Muted, style = MaterialTheme.typography.bodySmall)
            }
            OutlinedTextField(
                value = parts.number,
                onValueChange = { v -> onChange(parts.copy(number = v.filter { it.isDigit() }.take(2))) },
                label = { Text("Nr.") },
                singleLine = true,
                textStyle = big,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                modifier = Modifier.width(96.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        val loc = parts.asString()
        Text(
            if (isValidLocation(loc)) "Location: $loc" else "Enter aisle, position and slot (+ number if any)",
            style = MaterialTheme.typography.bodyMedium,
            color = if (isValidLocation(loc)) OkGreen else Muted,
        )
    }
}

// ---------------------------------------------------------------- Shared pieces

@Composable
internal fun PanelCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Panel, contentColor = Ink),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        content = content,
    )
}

@Composable
private fun TotalCard(
    title: String,
    entries: List<LogEntry>,
    extra: NormLine? = null,
    onClick: (() -> Unit)? = null,
) {
    val total = entries.sumOf { it.durationMs }
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    PanelCard(Modifier.fillMaxWidth()) {
        Row(
            clickMod.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    if (entries.size == 1) "1 empty location" else "${entries.size} empty locations",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Muted,
                )
                if (extra != null) {
                    NormLineView(extra)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Time lost", style = MaterialTheme.typography.bodySmall, color = Muted)
                Text(
                    formatDuration(total),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = if (total > 0) RackOrange else Ink,
                )
            }
        }
    }
}

@Composable
private fun LogList(entries: List<LogEntry>, onEdit: (LogEntry) -> Unit, modifier: Modifier = Modifier) {
    if (entries.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            Text("No empty locations logged yet", color = Muted)
        }
        return
    }
    LazyColumn(modifier.fillMaxWidth()) {
        items(entries, key = { it.id }) { e ->
            LogRow(e, onEdit)
            HorizontalDivider(color = Color(0x22000000))
        }
    }
}

@Composable
private fun LogRow(e: LogEntry, onEdit: (LogEntry) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onEdit(e) }.padding(vertical = 12.dp, horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            when {
                isValidLocation(e.location) ->
                    Text(
                        e.location,
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = EtosBlue,
                    )
                e.location.isBlank() ->
                    Text("No location", style = MaterialTheme.typography.titleMedium, color = StopRed)
                else ->
                    Text("${e.location} ?", style = MaterialTheme.typography.titleMedium, color = StopRed)
            }
            val end = e.stoppedAt?.let { formatTime(it) } ?: "…"
            Text("${formatTime(e.startedAt)} → $end", style = MaterialTheme.typography.bodySmall, color = Muted)
            if (e.note.isNotBlank()) {
                Text(
                    "“${e.note}”",
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    color = Ink,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            } else if (e.stoppedAt != null) {
                Text("Tap to add a comment", style = MaterialTheme.typography.bodySmall, color = Muted.copy(alpha = 0.7f))
            }
        }
        Text(
            formatDuration(e.durationMs),
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
internal fun ScreenHeader(title: String, onBack: () -> Unit) {
    PanelCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
            IndustrialButton(onClick = onBack, modifier = Modifier.width(92.dp).height(44.dp), rivets = false, depth = 4.dp) {
                IndustrialLabel("‹ Back", fontSize = 14.sp)
            }
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
    }
}

// ---------------------------------------------------------------- Daily stack

@Composable
internal fun DaysScreen(
    logoSpace: Float,
    logs: List<LogEntry>,
    normFor: (String) -> NormLine?,
    onBack: () -> Unit,
    onOpenDay: (String) -> Unit,
) {
    val days = logs.groupBy { dayKey(it.startedAt) }.entries.toList()
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(logoSpace.dp))
        ScreenHeader("Daily logs", onBack)
        Spacer(Modifier.height(8.dp))
        if (days.isEmpty()) {
            PanelCard(Modifier.fillMaxWidth()) {
                Text("Nothing logged yet", color = Muted, modifier = Modifier.padding(16.dp))
            }
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 12.dp),
        ) {
            items(days, key = { it.key }) { day ->
                TotalCard(
                    title = dayLabel(day.key),
                    entries = day.value,
                    extra = normFor(day.key),
                    onClick = { onOpenDay(day.key) },
                )
            }
        }
    }
}

@Composable
private fun DayScreen(
    logoSpace: Float,
    key: String,
    entries: List<LogEntry>,
    norm: NormLine?,
    onBack: () -> Unit,
    onOpenNorm: () -> Unit,
    onExport: () -> Unit,
    onEdit: (LogEntry) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(logoSpace.dp))
        ScreenHeader(dayLabel(key), onBack)
        Spacer(Modifier.height(8.dp))
        TotalCard(title = "Shift total", entries = entries, extra = norm)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton("Norm calculator", onOpenNorm, Modifier.weight(1.3f))
            PanelButton("Export day", onExport, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        PanelCard(Modifier.fillMaxWidth().weight(1f)) {
            LogList(entries, onEdit, Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(12.dp))
    }
}

// ---------------------------------------------------------------- Edit dialog

@Composable
private fun EditDialog(
    entry: LogEntry,
    onSave: (String, String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var parts by remember(entry.id) { mutableStateOf(parseLocation(entry.location)) }
    var note by remember(entry.id) { mutableStateOf(entry.note) }
    var confirmDelete by remember { mutableStateOf(false) }
    val end = entry.stoppedAt?.let { formatTime(it) } ?: "…"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit log") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("${formatTime(entry.startedAt)} → $end   (${formatDuration(entry.durationMs)})")
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(300) },
                    label = { Text("Comment") },
                    placeholder = { Text("e.g. reach truck busy, nobody answered the radio") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                LocationInput(parts = parts, autoFocus = false, onChange = { parts = it })
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(parts.asString(), note.trim()) }) { Text("Save") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { if (confirmDelete) onDelete() else confirmDelete = true }) {
                    Text(if (confirmDelete) "Tap again to delete" else "Delete", color = StopRed)
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/** Pick the period to export: today, this week, this month or everything. */
@Composable
private fun ExportDialog(onPick: (ReportPeriod) -> Unit, onDismiss: () -> Unit) {
    val now = System.currentTimeMillis()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export report") },
        text = {
            Column {
                Text(
                    "Makes a PDF report plus spreadsheet files (all waits, per day) and opens the share menu.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                )
                Spacer(Modifier.height(10.dp))
                ReportPeriod.values().forEach { p ->
                    val r = reportRange(p, now)
                    IndustrialButton(
                        onClick = { onPick(p) },
                        modifier = Modifier.fillMaxWidth().height(58.dp),
                        rivets = false,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            IndustrialLabel(p.label, fontSize = 15.sp)
                            Text(r.subtitle, fontSize = 11.sp, color = Color.White.copy(alpha = 0.8f))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ---------------------------------------------------------------- Norm calculator

@Composable
private fun PanelButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IndustrialButton(onClick = onClick, modifier = modifier.height(54.dp)) {
        IndustrialLabel(text, fontSize = 13.sp)
    }
}

@Composable
private fun NumField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    big: Boolean = false,
    onDone: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onValueChange(v.filter { it.isDigit() }) },
        singleLine = true,
        textStyle = TextStyle(
            fontSize = if (big) 28.sp else 18.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (big) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            color = Ink,
        ),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = if (onDone != null) KeyboardActions(onDone = { onDone() }) else KeyboardActions.Default,
        modifier = modifier,
    )
}

/** Hours + minutes as two number fields (phone number keyboards often have no ":" key). */
@Composable
private fun HmField(label: String, initialMin: Int, stateKey: Any, onChange: (Int) -> Unit) {
    var h by remember(stateKey) { mutableStateOf((initialMin / 60).toString()) }
    var m by remember(stateKey) { mutableStateOf((initialMin % 60).toString()) }
    fun emit() = onChange((h.toIntOrNull() ?: 0) * 60 + (m.toIntOrNull() ?: 0).coerceAtMost(59))

    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), fontWeight = FontWeight.Medium)
        NumField(h, { h = it.take(2); emit() }, Modifier.width(72.dp))
        Text(" h  ", color = Muted)
        NumField(m, { m = it.take(2); emit() }, Modifier.width(72.dp))
        Text(" min", color = Muted)
    }
}

@Composable
internal fun NormScreen(
    logoSpace: Float,
    key: String,
    norm: Norm,
    stats: DayStats?,
    lostMs: Long,
    onSave: (DayStats) -> Unit,
    onSaveNorm: (Norm) -> Unit,
    onBack: () -> Unit,
) {
    // What you type is a draft until you press SAVE.
    var items by remember(key) { mutableStateOf(stats?.items?.takeIf { it > 0 }?.toString() ?: "") }
    var shiftStart by remember(key) { mutableStateOf(stats?.shiftStart) }
    var shiftEnd by remember(key) { mutableStateOf(stats?.shiftEnd) }
    var showSettings by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current

    val itemCount = items.toIntOrNull() ?: 0
    val dirty = itemCount != (stats?.items ?: 0) ||
        shiftStart != stats?.shiftStart || shiftEnd != stats?.shiftEnd

    // The day as it would be saved: used for the live working time / rating preview.
    val draft = DayStats(key, itemCount, stats?.legacyOvertimeMin ?: 0, shiftStart, shiftEnd)
    val workMin = workMinutes(norm, draft)

    fun pickTime(current: Long?, fallbackHour: Int, onPicked: (Int, Int) -> Unit) {
        val c = java.util.Calendar.getInstance()
        if (current != null) c.timeInMillis = current
        else { c.set(java.util.Calendar.HOUR_OF_DAY, fallbackHour); c.set(java.util.Calendar.MINUTE, 0) }
        android.app.TimePickerDialog(
            context,
            { _, h, m -> onPicked(h, m) },
            c.get(java.util.Calendar.HOUR_OF_DAY),
            c.get(java.util.Calendar.MINUTE),
            true,
        ).show()
    }

    fun save() {
        // remember when the item count was entered, so live pace compares it with the right time
        val itemsAt = if (itemCount != (stats?.items ?: 0)) System.currentTimeMillis() else stats?.itemsAt
        onSave(draft.copy(itemsAt = itemsAt))
        focusManager.clearFocus()
        keyboard?.hide()
        Toast.makeText(context, "Saved: $itemCount items", Toast.LENGTH_SHORT).show()
    }

    fun leave() {
        if (dirty) confirmLeave = true else onBack()
    }

    BackHandler(enabled = dirty) { confirmLeave = true }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Save changes?") },
            text = { Text("You changed the items or shift times for this day but didn't save.") },
            confirmButton = {
                TextButton(onClick = { confirmLeave = false; save(); onBack() }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmLeave = false; onBack() }) { Text("Discard", color = StopRed) }
                    TextButton(onClick = { confirmLeave = false }) { Text("Cancel") }
                }
            },
        )
    }

    val result = computeNorm(norm, itemCount, workMin, lostMs)

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(logoSpace.dp))
        ScreenHeader("Norm · ${dayLabel(key)}", ::leave)
        Spacer(Modifier.height(8.dp))

        // Your day
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Items picked", fontWeight = FontWeight.Medium)
                NumField(items, { items = it.take(6) }, Modifier.fillMaxWidth(), big = true, onDone = ::save)
                Spacer(Modifier.height(14.dp))
                Text("Shift", fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IndustrialButton(
                        onClick = {
                            pickTime(shiftStart, 6) { h, m ->
                                val start = timeOnDay(key, h, m)
                                shiftStart = start
                                // keep the end after the start (a night shift ends the next day)
                                shiftEnd?.let { e -> if (e <= start) shiftEnd = endAfter(start, e) }
                            }
                        },
                        modifier = Modifier.weight(1f).height(64.dp),
                        base = if (shiftStart != null) EtosBlue else Steel,
                        contentColor = if (shiftStart != null) Color.White else Ink,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Start", fontSize = 12.sp)
                            IndustrialLabel(shiftStart?.let { formatClock(it) } ?: "Set", fontSize = 20.sp,
                                shadowColor = if (shiftStart != null) Color.Black else Color.White)
                        }
                    }
                    IndustrialButton(
                        onClick = {
                            val start = shiftStart
                            if (start == null) {
                                Toast.makeText(context, "Set the shift start first", Toast.LENGTH_SHORT).show()
                            } else {
                                pickTime(shiftEnd, 14) { h, m -> shiftEnd = endAfter(start, timeOnDay(key, h, m)) }
                            }
                        },
                        modifier = Modifier.weight(1f).height(64.dp),
                        base = if (shiftEnd != null) EtosBlue else Steel,
                        contentColor = if (shiftEnd != null) Color.White else Ink,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("End", fontSize = 12.sp)
                            IndustrialLabel(shiftEnd?.let { formatClock(it) } ?: "Set", fontSize = 20.sp,
                                shadowColor = if (shiftEnd != null) Color.Black else Color.White)
                        }
                    }
                }
                Text(
                    "Tap to set or correct a time.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Muted,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Working time", fontWeight = FontWeight.Medium)
                        Text(
                            when {
                                draft.shiftRecorded -> {
                                    val extra = workMin - norm.netMin
                                    "Shift ${formatHm(workMin + norm.breakMin)} − ${formatHm(norm.breakMin)} breaks" +
                                        (if (extra > 0) " · ${formatHm(extra)} over ${formatHm(norm.netMin)}" else "")
                                }
                                draft.legacyOvertimeMin > 0 ->
                                    "Standard ${formatHm(norm.netMin)} + ${formatHm(draft.legacyOvertimeMin)} old overtime"
                                shiftStart != null -> "Standard ${formatHm(norm.netMin)} until the shift end is set"
                                else -> "Standard ${formatHm(norm.netMin)} (no shift times set)"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                    }
                    Text(
                        formatHm(workMin),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                if (shiftStart != null || shiftEnd != null) {
                    TextButton(onClick = { shiftStart = null; shiftEnd = null }) {
                        Text("Clear shift times", color = StopRed)
                    }
                }
                Spacer(Modifier.height(12.dp))
                IndustrialButton(
                    onClick = ::save,
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                    base = if (dirty) OkGreen else Gunmetal,
                    contentColor = if (dirty) Color.White else HazardYellow,
                    depth = 6.dp,
                ) {
                    IndustrialLabel(if (dirty) "Save" else "Saved ✓", fontSize = 22.sp)
                }
                Text(
                    when {
                        dirty -> "Not saved yet. Press SAVE (or ✓ on the keyboard)."
                        stats != null && (stats.items > 0 || stats.shiftStart != null) -> "Saved: ${stats.items} items" +
                            (shiftText(stats)?.let { " · shift $it" } ?: "")
                        else -> "Nothing saved for this day yet."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (dirty) RackOrange else Muted,
                    fontWeight = if (dirty) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        // Live pace (only while this day's shift is running)
        val runningStart = shiftStart?.takeIf { shiftEnd == null && System.currentTimeMillis() - it < 20L * 3600_000L }
        if (runningStart != null && itemCount > 0) {
            var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
            LaunchedEffect(runningStart) {
                while (true) {
                    tick = System.currentTimeMillis()
                    delay(30_000)
                }
            }
            val itemsAt = if (itemCount != (stats?.items ?: 0)) tick else stats?.itemsAt
            val pace = livePace(norm, itemCount, itemsAt, runningStart, tick)
            if (pace != null) {
                PanelCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("LIVE PACE", fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = RackOrange)
                        RatingText(formatPct(pace.pctSoFar), pace.pctSoFar, fontSize = 44.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                        val diff = itemCount - pace.targetThen.roundToInt()
                        Text(
                            "100% pace = ${pace.targetThen.roundToInt()} items by ${formatClock(itemsAt ?: tick)} · you have $itemCount " +
                                "(${if (diff >= 0) "+$diff" else "$diff"})",
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        if (pace.itemsLeft == 0) {
                            Text("100% for the full shift reached!", fontWeight = FontWeight.Bold, color = OkGreen)
                        } else if (pace.neededPerHour != null) {
                            Text(
                                "Need ${pace.neededPerHour.roundToInt()} items/h until ${formatClock(pace.plannedEnd)} " +
                                    "for 100% (${pace.itemsLeft} left)",
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                color = if (pace.neededPerHour <= norm.perHour) OkGreen else StopRed,
                            )
                        } else {
                            Text("Planned shift end passed · ${pace.itemsLeft} short of 100%", fontWeight = FontWeight.Bold, color = StopRed)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                            Text("At this pace: ~${pace.projectedItems.roundToInt()} items → ", style = MaterialTheme.typography.bodyMedium)
                            RatingText(formatPct(pace.projectedPct), pace.projectedPct, fontSize = 15.sp)
                        }
                        Text(
                            "Breaks are spread evenly over the ${formatHm(norm.shiftMin)} shift. Update your items now and then to keep this accurate.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }

        // Result
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (result == null) {
                    Text("Shift must be longer than the breaks.", color = StopRed)
                } else {
                    Text(if (runningStart != null) "RATING · FULL SHIFT" else "RATING", fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = RackOrange)
                    if (itemCount > 0) {
                        RatingText(
                            formatPct(result.pct),
                            result.pct,
                            fontSize = 56.sp,
                            fontWeight = FontWeight.Black,
                            fontFamily = FontFamily.Monospace,
                        )
                    } else {
                        Text("—", fontSize = 56.sp, fontWeight = FontWeight.Black, color = Muted)
                    }
                    Text(
                        "100% = ${ceil(result.target).toInt()} items in ${formatHm(result.netMin)} working time",
                        textAlign = TextAlign.Center,
                    )
                    val diff = itemCount - result.target
                    Text(
                        if (diff < 0) "${ceil(-diff).toInt()} more items to reach 100%"
                        else "${floor(diff).toInt()} items above norm",
                        fontWeight = FontWeight.Bold,
                        color = if (diff < 0) StopRed else OkGreen,
                    )
                    if (itemCount > 0) {
                        Text(
                            "Your pace ${formatOne(result.pacePerHour)}/h · norm ${formatOne(norm.perHour)}/h",
                            color = Muted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        // Empty locations
        if (result != null) {
            PanelCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Text("Empty locations", fontWeight = FontWeight.Bold)
                    if (lostMs <= 0) {
                        Text("No waiting time logged for this day.", color = Muted)
                    } else {
                        Text("Waiting for PR: ${formatDuration(lostMs)}")
                        Text("≈ ${result.lostItems.roundToInt()} items you could have picked at norm pace")
                        if (itemCount > 0 && result.adjustedPct != null) {
                            Text(
                                "Rating without the waiting time: ${formatPct(result.adjustedPct)}",
                                fontWeight = FontWeight.Bold,
                                color = EtosBlue,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        // Norm settings
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable { showSettings = !showSettings },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Norm settings", fontWeight = FontWeight.Bold)
                        Text(
                            "100% = ${formatOne(norm.perHour)} items/hour · ${formatHm(norm.shiftMin)} shift with ${formatHm(norm.breakMin)} breaks",
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                    }
                    Text(if (showSettings) "▲" else "▼", color = EtosBlue)
                }
                if (showSettings) {
                    var nItems by remember { mutableStateOf(norm.perHour.roundToInt().toString()) }
                    var nShift by remember { mutableIntStateOf(norm.shiftMin) }
                    var nBreak by remember { mutableIntStateOf(norm.breakMin) }
                    val draftItems = nItems.toIntOrNull() ?: 0
                    val draft = Norm(draftItems.toDouble(), nShift, nBreak)
                    val valid = draftItems > 0 && nShift > nBreak
                    val normDirty = draft != norm
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Items per hour (100%)", Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        NumField(nItems, { nItems = it.take(6) }, Modifier.width(120.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    HmField("Norm shift", norm.shiftMin, "normShift") { nShift = it }
                    Spacer(Modifier.height(6.dp))
                    HmField("Norm breaks", norm.breakMin, "normBreak") { nBreak = it }
                    Text(
                        if (valid) "= ${formatOne(draft.shiftItems)} items for 100% in ${formatHm(draft.netMin)} working time"
                        else "Items must be above 0 and the shift longer than the breaks",
                        color = if (valid) EtosBlue else StopRed,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                    )
                    IndustrialButton(
                        onClick = {
                            if (valid) {
                                onSaveNorm(draft)
                                focusManager.clearFocus()
                                keyboard?.hide()
                                Toast.makeText(context, "Norm saved", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        base = if (normDirty && valid) OkGreen else Gunmetal,
                        contentColor = if (normDirty && valid) Color.White else HazardYellow,
                    ) {
                        IndustrialLabel(if (normDirty) "Save norm" else "Norm saved ✓", fontSize = 18.sp)
                    }
                    if (normDirty) {
                        Text(
                            "Not saved yet",
                            color = RackOrange,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun NormLineView(line: NormLine) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (line.live) "Pace so far " else "Norm ", fontSize = 13.sp, color = Muted)
        RatingText(formatPct(line.pct), line.pct, fontSize = 15.sp)
    }
    if (line.adjustedPct != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Excl. PR waits ", fontSize = 13.sp, color = Muted)
            RatingText(formatPct(line.adjustedPct), line.adjustedPct, fontSize = 15.sp)
        }
    }
    val ot = line.shiftText?.let { " · $it" } ?: ""
    Text("${line.items} items$ot", fontSize = 12.sp, color = Muted)
}

/** Shift start / end for the day, right under the logo. */
@Composable
private fun ShiftBar(shift: DayStats?, norm: Norm, onShiftStart: () -> Unit, onShiftEnd: () -> Unit, onOpenNorm: () -> Unit) {
    var confirmEnd by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val start = shift?.shiftStart
    val end = shift?.shiftEnd
    if (start != null && end == null) {
        LaunchedEffect(start) {
            while (true) {
                now = System.currentTimeMillis()
                delay(30_000)
            }
        }
    }

    PanelCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).clickable(onClick = onOpenNorm)) {
                when {
                    start == null -> {
                        Text("Shift not started", fontWeight = FontWeight.Bold)
                        Text("Press when you clock in", fontSize = 12.sp, color = Muted)
                    }
                    end == null -> {
                        Text("Shift since ${formatClock(start)}", fontWeight = FontWeight.Bold)
                        Text("${formatHm(((now - start) / 60000L).toInt())} on the clock", fontSize = 12.sp, color = Muted)
                        val items = shift.items
                        val pace = if (items > 0) livePace(norm, items, shift.itemsAt, start, now) else null
                        if (pace != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Pace ", fontSize = 12.sp, color = Muted)
                                RatingText(formatPct(pace.pctSoFar), pace.pctSoFar, fontSize = 13.sp)
                                pace.neededPerHour?.let {
                                    Text(" · need ${it.roundToInt()}/h", fontSize = 12.sp, color = Muted)
                                }
                            }
                        } else {
                            Text("Enter items under Norm for live pace", fontSize = 11.sp, color = Muted)
                        }
                    }
                    else -> {
                        Text("Shift ${formatClock(start)}–${formatClock(end)}", fontWeight = FontWeight.Bold)
                        Text("Done · tap to correct times", fontSize = 12.sp, color = Muted)
                    }
                }
            }
            when {
                start == null -> IndustrialButton(
                    onClick = onShiftStart,
                    modifier = Modifier.width(150.dp).height(50.dp),
                    base = EtosBlue,
                    contentColor = Color.White,
                    depth = 4.dp,
                ) { IndustrialLabel("Start shift", fontSize = 14.sp) }
                end == null -> IndustrialButton(
                    onClick = { confirmEnd = true },
                    modifier = Modifier.width(150.dp).height(50.dp),
                    depth = 4.dp,
                ) { IndustrialLabel("End shift", fontSize = 14.sp) }
                else -> Text("✓", fontSize = 26.sp, color = OkGreen, modifier = Modifier.padding(end = 12.dp))
            }
        }
    }

    if (confirmEnd && start != null) {
        val n = System.currentTimeMillis()
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("End shift at ${formatClock(n)}?") },
            text = { Text("Shift ${formatClock(start)}–${formatClock(n)}. You can correct the times later under Norm.") },
            confirmButton = {
                TextButton(onClick = { confirmEnd = false; onShiftEnd() }) { Text("End shift") }
            },
            dismissButton = {
                TextButton(onClick = { confirmEnd = false }) { Text("Cancel") }
            },
        )
    }
}

/** "By: Operator85" stamp. */
@Composable
internal fun Signature(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .background(Gunmetal.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) {
            Text(SIGNATURE.uppercase(), fontFamily = Stencil, fontSize = 12.sp, letterSpacing = 1.sp, color = HazardYellow)
        }
    }
}
