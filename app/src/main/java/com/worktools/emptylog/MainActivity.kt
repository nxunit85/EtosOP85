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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.graphics.graphicsLayer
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
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Each tap on "+ Overtime" adds this many minutes. */
private const val OVERTIME_STEP_MIN = 30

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Never let the phone go to sleep while the app is open (only while it's on screen).
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val db = LogDb(applicationContext)
        val normSettings = NormSettings(applicationContext)
        setContent {
            MaterialTheme(colorScheme = EtosColors, typography = CelTypography) {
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
}

/** How "deep" a screen is, so transitions slide forward or back. */
private fun screenDepth(s: Screen): Int = when (s) {
    Screen.Main -> 0
    Screen.Days, Screen.Stats, Screen.Contacts -> 1
    is Screen.Day -> 2
    is Screen.NormCalc -> if (s.back is Screen.Day) 3 else 1
}

private data class Burst(val title: String, val subtitle: String?, val color: Color, val seed: Long)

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
    var screen by remember { mutableStateOf<Screen>(Screen.Main) }
    var editing by remember { mutableStateOf<LogEntry?>(null) }
    var burst by remember { mutableStateOf<Burst?>(null) }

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
            AnimatedContent(
                targetState = screen,
                transitionSpec = {
                    val dir = if (screenDepth(targetState) >= screenDepth(initialState)) 1 else -1
                    (slideInHorizontally(spring(dampingRatio = 0.72f, stiffness = 360f)) { it * dir } + fadeIn(tween(160)))
                        .togetherWith(slideOutHorizontally(tween(220)) { -it * dir / 3 } + fadeOut(tween(180)))
                },
                label = "screen",
            ) { target ->
            when (val s = target) {
                Screen.Main -> MainScreen(
                    logoSpace = logoSpace.value,
                    open = open,
                    logs = logs,
                    todayNorm = lineFor(dayKey(System.currentTimeMillis())),
                    onStart = {
                        val now = System.currentTimeMillis()
                        db.start(now)
                        reload()
                        burst = Burst("GO!", "Timer running", Lime, now)
                    },
                    onLocationChange = { loc -> open?.let { db.setLocation(it.id, loc) } },
                    onStop = {
                        val now = System.currentTimeMillis()
                        open?.let {
                            db.stop(it.id, now)
                            burst = Burst("LOGGED!", "+" + formatDuration(now - it.startedAt), HotPink, now)
                        }
                        reload()
                    },
                    onDiscard = { open?.let { db.delete(it.id) }; reload() },
                    onOpenDays = { screen = Screen.Days },
                    onOpenNorm = { screen = Screen.NormCalc(dayKey(System.currentTimeMillis()), Screen.Main) },
                    onOpenContacts = { screen = Screen.Contacts },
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
                    onEdit = { editing = it },
                )
                is Screen.NormCalc -> NormScreen(
                    logoSpace = logoSpace.value,
                    key = s.key,
                    norm = norm,
                    stats = stats[s.key],
                    lostMs = logs.filter { dayKey(it.startedAt) == s.key }.sumOf { it.durationMs },
                    onSave = { st -> db.saveDayStats(st); stats = db.allDayStats() },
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
            }
            }
        }

        burst?.let { b ->
            BurstOverlay(b.title, b.subtitle, b.color, b.seed, onDone = { if (burst === b) burst = null })
        }
    }

    editing?.let { entry ->
        EditDialog(
            entry = entry,
            onSave = { loc -> db.setLocation(entry.id, loc); editing = null; reload() },
            onDelete = { db.delete(entry.id); editing = null; reload() },
            onDismiss = { editing = null },
        )
    }
}

// ---------------------------------------------------------------- Shake joke

@Composable
private fun JokeOverlay(onDismiss: () -> Unit) {
    BackHandler(onBack = onDismiss)
    val pop = remember { Animatable(0f) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 300f)) }
        repeat(7) { i -> shake.animateTo(if (i % 2 == 0) 1f else -1f, tween(45)) }
        shake.animateTo(0f, tween(60))
    }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = shake.value * 14.dp.toPx()
                rotationZ = shake.value * 1.5f
            }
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
            modifier = Modifier.fillMaxSize().graphicsLayer {
                val v = pop.value
                scaleX = 0.3f + 0.7f * v
                scaleY = 0.3f + 0.7f * v
                rotationZ = (1f - v) * -14f
                alpha = v.coerceIn(0f, 1f)
            },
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
    onStart: () -> Unit,
    onLocationChange: (String) -> Unit,
    onStop: () -> Unit,
    onDiscard: () -> Unit,
    onOpenDays: () -> Unit,
    onOpenNorm: () -> Unit,
    onOpenContacts: () -> Unit,
    onOpenStats: () -> Unit,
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

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(logoSpace.dp))
        CelButton(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().height(128.dp).idleWobble(),
            base = Gunmetal,
            contentColor = Lime,
            loud = true,
            accent = Lime,
            depth = 8.dp,
            slant = 16.dp,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CelLabel("Start", fontSize = 56.sp)
                Text("Empty location - PR requested", fontSize = 13.sp, color = Color.White.copy(alpha = 0.9f))
            }
        }
        Spacer(Modifier.height(12.dp))
        TotalCard(title = "Today", entries = today, extra = todayNorm, onClick = onOpenDays)
        Spacer(Modifier.height(8.dp))
        PanelCard(Modifier.fillMaxWidth().weight(1f)) {
            LogList(today, onEdit, Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton("Days", onOpenDays, Modifier.weight(1f))
            PanelButton("Norm", onOpenNorm, Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PanelButton("Stats", onOpenStats, Modifier.weight(1f))
            PanelButton("Contacts", onOpenContacts, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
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
            CelText("LOCATION EMPTY FOR", fontSize = 22.sp, color = HotPink, outline = 1.5.dp, shadow = 2.dp)
            RollingText(formatDuration(now - entry.startedAt), fontSize = 66.sp, color = Lime)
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
            CelButton(
                onClick = { if (isValidLocation(parts.asString())) onStop() else confirmStop = true },
                modifier = Modifier.fillMaxWidth().height(104.dp),
                base = StopRed,
                contentColor = Color.White,
                loud = true,
                accent = HazardYellow,
                depth = 8.dp,
                slant = 16.dp,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CelLabel("Stop", fontSize = 50.sp)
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
private fun LocationInput(parts: LocationParts, autoFocus: Boolean, onChange: (LocationParts) -> Unit) {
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
                CelButton(
                    onClick = click,
                    modifier = mod,
                    base = if (selected) HotPink else Steel,
                    contentColor = if (selected) Color.White else Ink,
                    depth = if (selected) 2.dp else 5.dp,
                    slant = 5.dp,
                ) {
                    CelLabel(slot, fontSize = 24.sp)
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        val loc = parts.asString()
        Text(
            if (isValidLocation(loc)) "Location: $loc" else "Enter aisle, position and slot",
            style = MaterialTheme.typography.bodyMedium,
            color = if (isValidLocation(loc)) OkGreen else Muted,
        )
    }
}

// ---------------------------------------------------------------- Shared pieces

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
                CelText(
                    formatDuration(total),
                    fontSize = 32.sp,
                    color = if (total > 0) RackOrange else Color.White,
                    outline = 2.dp,
                    shadow = 3.dp,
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
                    Text(e.location, style = MaterialTheme.typography.titleMedium, color = EtosBlue)
                e.location.isBlank() ->
                    Text("No location", style = MaterialTheme.typography.titleMedium, color = StopRed)
                else ->
                    Text("${e.location} ?", style = MaterialTheme.typography.titleMedium, color = StopRed)
            }
            val end = e.stoppedAt?.let { formatTime(it) } ?: "…"
            Text("${formatTime(e.startedAt)} → $end", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Text(formatDuration(e.durationMs), style = MaterialTheme.typography.titleMedium)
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
    onEdit: (LogEntry) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Spacer(Modifier.height(logoSpace.dp))
        ScreenHeader(dayLabel(key), onBack)
        Spacer(Modifier.height(8.dp))
        TotalCard(title = "Shift total", entries = entries, extra = norm)
        Spacer(Modifier.height(8.dp))
        PanelButton("Norm calculator for this day", onOpenNorm, Modifier.fillMaxWidth())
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
    onSave: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var parts by remember(entry.id) { mutableStateOf(parseLocation(entry.location)) }
    var confirmDelete by remember { mutableStateOf(false) }
    val end = entry.stoppedAt?.let { formatTime(it) } ?: "…"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit log") },
        text = {
            Column {
                Text("${formatTime(entry.startedAt)} → $end   (${formatDuration(entry.durationMs)})")
                Spacer(Modifier.height(12.dp))
                LocationInput(parts = parts, autoFocus = false, onChange = { parts = it })
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(parts.asString()) }) { Text("Save") }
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

// ---------------------------------------------------------------- Norm calculator

@Composable
private fun PanelButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CelButton(onClick = onClick, modifier = modifier.height(58.dp)) {
        CelLabel(text, fontSize = 24.sp)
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
    var overtimeMin by remember(key) { mutableIntStateOf(stats?.overtimeMin ?: 0) }
    var showSettings by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val context = LocalContext.current

    val itemCount = items.toIntOrNull() ?: 0
    val dirty = itemCount != (stats?.items ?: 0) || overtimeMin != (stats?.overtimeMin ?: 0)

    fun save() {
        onSave(DayStats(key, itemCount, overtimeMin))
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
            text = { Text("You changed the items or overtime for this day but didn't save.") },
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

    val result = computeNorm(norm, itemCount, overtimeMin, lostMs)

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
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Working time", fontWeight = FontWeight.Medium)
                        Text(
                            if (overtimeMin > 0) "${formatHm(norm.netMin)} + ${formatHm(overtimeMin)} overtime"
                            else "${formatHm(norm.netMin)} (no overtime)",
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                    }
                    Text(
                        formatHm(norm.netMin + overtimeMin),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CelButton(
                        onClick = { overtimeMin += OVERTIME_STEP_MIN },
                        modifier = Modifier.weight(1f).height(56.dp),
                        base = RackOrange,
                        contentColor = Color.White,
                    ) {
                        CelLabel("+ Overtime ${formatHm(OVERTIME_STEP_MIN)}", fontSize = 22.sp)
                    }
                    if (overtimeMin > 0) {
                        CelButton(
                            onClick = { overtimeMin = (overtimeMin - OVERTIME_STEP_MIN).coerceAtLeast(0) },
                            modifier = Modifier.width(64.dp).height(56.dp),
                        ) {
                            CelLabel("−", fontSize = 32.sp)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                CelButton(
                    onClick = ::save,
                    modifier = Modifier.fillMaxWidth().height(64.dp),
                    base = if (dirty) OkGreen else Gunmetal,
                    contentColor = if (dirty) Color.White else HazardYellow,
                    depth = 6.dp,
                ) {
                    CelLabel(if (dirty) "Save" else "Saved ✓", fontSize = 32.sp)
                }
                Text(
                    when {
                        dirty -> "Not saved yet. Press SAVE (or ✓ on the keyboard)."
                        stats != null && stats.items > 0 -> "Saved: ${stats.items} items" +
                            (if (stats.overtimeMin > 0) " · +${formatHm(stats.overtimeMin)} overtime" else "")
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

        // Result
        PanelCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (result == null) {
                    Text("Shift must be longer than the breaks.", color = StopRed)
                } else {
                    Text("RATING", fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, color = RackOrange)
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
                            "100% = ${norm.items} items in ${formatHm(norm.shiftMin)} with ${formatHm(norm.breakMin)} breaks",
                            style = MaterialTheme.typography.bodySmall,
                            color = Muted,
                        )
                    }
                    Text(if (showSettings) "▲" else "▼", color = EtosBlue)
                }
                if (showSettings) {
                    var nItems by remember { mutableStateOf(norm.items.toString()) }
                    var nShift by remember { mutableIntStateOf(norm.shiftMin) }
                    var nBreak by remember { mutableIntStateOf(norm.breakMin) }
                    val draftItems = nItems.toIntOrNull() ?: 0
                    val draft = Norm(draftItems, nShift, nBreak)
                    val valid = draftItems > 0 && nShift > nBreak
                    val normDirty = draft != norm
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Items for 100%", Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        NumField(nItems, { nItems = it.take(6) }, Modifier.width(120.dp))
                    }
                    Spacer(Modifier.height(6.dp))
                    HmField("Norm shift", norm.shiftMin, "normShift") { nShift = it }
                    Spacer(Modifier.height(6.dp))
                    HmField("Norm breaks", norm.breakMin, "normBreak") { nBreak = it }
                    Text(
                        if (valid) "= ${formatOne(draft.perHour)} items per working hour"
                        else "Items must be above 0 and the shift longer than the breaks",
                        color = if (valid) EtosBlue else StopRed,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                    )
                    CelButton(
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
                        CelLabel(if (normDirty) "Save norm" else "Norm saved ✓", fontSize = 24.sp)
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
        Text("Norm ", fontSize = 13.sp, color = Muted)
        RatingText(formatPct(line.pct), line.pct, fontSize = 15.sp)
    }
    if (line.adjustedPct != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Excl. PR waits ", fontSize = 13.sp, color = Muted)
            RatingText(formatPct(line.adjustedPct), line.adjustedPct, fontSize = 15.sp)
        }
    }
    val ot = if (line.overtimeMin > 0) " · +${formatHm(line.overtimeMin)} OT" else ""
    Text("${line.items} items$ot", fontSize = 12.sp, color = Muted)
}
