package com.worktools.emptylog

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = LogDb(applicationContext)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    EmptyLogApp(db)
                }
            }
        }
    }
}

private sealed class Screen {
    object Main : Screen()
    object Days : Screen()
    data class Day(val key: String) : Screen()
}

private val StartGreen = Color(0xFF2E7D32)
private val StopRed = Color(0xFFC62828)

@Composable
fun EmptyLogApp(db: LogDb) {
    var open by remember { mutableStateOf(db.openEntry()) }
    var logs by remember { mutableStateOf(db.finished()) }
    var screen by remember { mutableStateOf<Screen>(Screen.Main) }
    var editing by remember { mutableStateOf<LogEntry?>(null) }

    fun reload() {
        open = db.openEntry()
        logs = db.finished()
    }

    BackHandler(enabled = screen != Screen.Main) {
        screen = if (screen is Screen.Day) Screen.Days else Screen.Main
    }

    when (val s = screen) {
        Screen.Main -> MainScreen(
            open = open,
            logs = logs,
            onStart = { db.start(System.currentTimeMillis()); reload() },
            onLocationChange = { loc -> open?.let { db.setLocation(it.id, loc) } },
            onStop = { open?.let { db.stop(it.id, System.currentTimeMillis()) }; reload() },
            onDiscard = { open?.let { db.delete(it.id) }; reload() },
            onOpenDays = { screen = Screen.Days },
            onEdit = { editing = it },
        )
        Screen.Days -> DaysScreen(
            logs = logs,
            onBack = { screen = Screen.Main },
            onOpenDay = { screen = Screen.Day(it) },
        )
        is Screen.Day -> DayScreen(
            key = s.key,
            entries = logs.filter { dayKey(it.startedAt) == s.key }.sortedBy { it.startedAt },
            onBack = { screen = Screen.Days },
            onEdit = { editing = it },
        )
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

// ---------------------------------------------------------------- Main screen

@Composable
private fun MainScreen(
    open: LogEntry?,
    logs: List<LogEntry>,
    onStart: () -> Unit,
    onLocationChange: (String) -> Unit,
    onStop: () -> Unit,
    onDiscard: () -> Unit,
    onOpenDays: () -> Unit,
    onEdit: (LogEntry) -> Unit,
) {
    val todayKey = dayKey(System.currentTimeMillis())
    val today = logs.filter { dayKey(it.startedAt) == todayKey }

    if (open != null) {
        // Timer running: scrollable so STOP stays reachable while the keyboard is open.
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            RunningPanel(open, onLocationChange, onStop, onDiscard)
            Spacer(Modifier.height(16.dp))
            TotalCard(title = "Today", entries = today, onClick = onOpenDays)
        }
        return
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Button(
            onClick = onStart,
            modifier = Modifier.fillMaxWidth().height(120.dp),
            colors = ButtonDefaults.buttonColors(containerColor = StartGreen),
        ) {
            Text("START", fontSize = 36.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(Modifier.height(16.dp))
        TotalCard(title = "Today", entries = today, onClick = onOpenDays)
        Spacer(Modifier.height(8.dp))
        LogList(today, onEdit, Modifier.weight(1f))
        TextButton(onClick = onOpenDays, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("All days")
        }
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

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Waiting since ${formatTime(entry.startedAt)}", style = MaterialTheme.typography.bodyMedium)
            Text(
                formatDuration(now - entry.startedAt),
                fontSize = 56.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
            )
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
            Button(
                onClick = { if (isValidLocation(parts.asString())) onStop() else confirmStop = true },
                modifier = Modifier.fillMaxWidth().height(96.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StopRed),
            ) {
                Text("STOP", fontSize = 36.sp, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = { confirmDiscard = true }) {
                Text("Discard (started by mistake)")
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
    val big = TextStyle(fontSize = 24.sp, fontFamily = FontFamily.Monospace)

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
            Text(" - ", fontSize = 24.sp)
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
                if (parts.slot == slot) {
                    Button(onClick = click, modifier = mod, contentPadding = PaddingValues(0.dp)) {
                        Text(slot, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                } else {
                    OutlinedButton(onClick = click, modifier = mod, contentPadding = PaddingValues(0.dp)) {
                        Text(slot, fontSize = 18.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        val loc = parts.asString()
        Text(
            if (isValidLocation(loc)) "Location: $loc" else "Enter aisle, position and slot",
            style = MaterialTheme.typography.bodyMedium,
            color = if (isValidLocation(loc)) StartGreen else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------- Shared pieces

@Composable
private fun TotalCard(title: String, entries: List<LogEntry>, onClick: (() -> Unit)? = null) {
    val total = entries.sumOf { it.durationMs }
    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Card(Modifier.fillMaxWidth().then(clickMod)) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    if (entries.size == 1) "1 empty location" else "${entries.size} empty locations",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("Time lost", style = MaterialTheme.typography.bodySmall)
                Text(
                    formatDuration(total),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
private fun LogList(entries: List<LogEntry>, onEdit: (LogEntry) -> Unit, modifier: Modifier = Modifier) {
    if (entries.isEmpty()) {
        Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text("No empty locations logged yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(modifier.fillMaxWidth()) {
        items(entries, key = { it.id }) { e ->
            LogRow(e, onEdit)
            HorizontalDivider()
        }
    }
}

@Composable
private fun LogRow(e: LogEntry, onEdit: (LogEntry) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onEdit(e) }.padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            when {
                isValidLocation(e.location) ->
                    Text(e.location, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
                e.location.isBlank() ->
                    Text("No location", style = MaterialTheme.typography.titleMedium, color = StopRed)
                else ->
                    Text("${e.location} ?", style = MaterialTheme.typography.titleMedium, color = StopRed)
            }
            val end = e.stoppedAt?.let { formatTime(it) } ?: "…"
            Text("${formatTime(e.startedAt)} → $end", style = MaterialTheme.typography.bodySmall)
        }
        Text(formatDuration(e.durationMs), style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun Header(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack) { Text("‹ Back") }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

// ---------------------------------------------------------------- Daily stack

@Composable
private fun DaysScreen(logs: List<LogEntry>, onBack: () -> Unit, onOpenDay: (String) -> Unit) {
    val days = logs.groupBy { dayKey(it.startedAt) }.entries.toList()
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Header("Daily logs", onBack)
        Spacer(Modifier.height(8.dp))
        if (days.isEmpty()) {
            Text("Nothing logged yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(days, key = { it.key }) { day ->
                TotalCard(title = dayLabel(day.key), entries = day.value, onClick = { onOpenDay(day.key) })
            }
        }
    }
}

@Composable
private fun DayScreen(key: String, entries: List<LogEntry>, onBack: () -> Unit, onEdit: (LogEntry) -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Header(dayLabel(key), onBack)
        Spacer(Modifier.height(8.dp))
        TotalCard(title = "Shift total", entries = entries)
        Spacer(Modifier.height(8.dp))
        LogList(entries, onEdit, Modifier.weight(1f))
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
