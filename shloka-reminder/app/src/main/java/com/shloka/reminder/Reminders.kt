package com.shloka.reminder

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private fun Reminder.timeText(context: Context): String =
    LocalTime.of(hour, minute).format(
        DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a")
    )

private fun DayOfWeek.short() = getDisplayName(TextStyle.SHORT, Locale.getDefault())

private fun Reminder.summary(shlokas: List<Shloka>): String {
    val dayText = if (days.size == 7) "Every day" else days.sorted().joinToString { it.short() }
    val pickText = when (pick) {
        Pick.IN_ORDER -> "next in order"
        Pick.RANDOM -> "random shloka"
        Pick.FIXED -> shlokas.find { it.id == fixedShlokaId }?.reference ?: "next in order"
    }
    return "$dayText, $pickText" + if (ring) "" else ", silent"
}

@Composable
fun ReminderList(
    data: AppData, padding: PaddingValues, onOpen: (Reminder) -> Unit, onToggle: (Reminder) -> Unit,
) {
    val context = LocalContext.current
    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = listPadding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SetupCard() }
        if (data.reminders.isEmpty()) item {
            Text(
                "No reminders yet. Add a time and a shloka will open on your screen then.",
                Modifier.padding(vertical = 8.dp),
            )
        }
        items(data.reminders.sortedBy { it.hour * 60 + it.minute }, key = { it.id }) { reminder ->
            Card(
                { onOpen(reminder) }, Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surfaceContainerLow),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(reminder.timeText(context), style = MaterialTheme.typography.headlineMedium)
                        Text(
                            reminder.summary(data.shlokas), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(reminder.enabled, { onToggle(reminder.copy(enabled = it)) })
                }
            }
        }
        item {
            OutlinedButton({
                Alarms.tryOut(context)
                Toast.makeText(context, "Lock your phone. A shloka opens in 10 seconds.", Toast.LENGTH_LONG).show()
            }) { Text("Try it in 10 seconds") }
        }
    }
}

/** Asks only for what is still missing; disappears once everything is allowed. */
@SuppressLint("InlinedApi") // each settings screen is only offered on versions that have it
@Composable
private fun SetupCard() {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refresh++ }
    fun settings(action: String) = runCatching {
        context.startActivity(Intent(action, "package:${context.packageName}".toUri()))
    }
    fun notificationSettings() = context.startActivity(
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    )
    val askNotifications = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        refresh++
        // Android stops showing the dialog after two refusals.
        if (!granted) notificationSettings()
    }

    val missing = remember(refresh) {
        buildList<Triple<String, String, () -> Unit>> {
            if (!context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()) {
                add(Triple("Allow notifications", "Needed for reminders to appear at all.") {
                    if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else notificationSettings()
                })
            }
            if (!Alarms.canScheduleExact(context)) {
                add(Triple("Allow exact alarms", "Keeps reminders on time.") {
                    settings(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                })
            }
            if (!Alarms.canShowFullScreen(context)) {
                add(Triple("Allow full-screen alerts", "Opens the shloka on your lock screen.") {
                    settings(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                })
            }
            if (!Settings.canDrawOverlays(context)) {
                add(Triple("Allow display over other apps", "Opens the shloka even while you are using the phone. Without it you get a banner to tap.") {
                    settings(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
                })
            }
        }
    }
    if (missing.isEmpty()) return

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Let shlokas open on your screen", style = MaterialTheme.typography.titleMedium)
            missing.forEach { (action, why, onClick) ->
                Column {
                    Text(why, style = MaterialTheme.typography.bodyMedium)
                    Button(onClick) { Text(action) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReminderScreen(
    reminder: Reminder?, shlokas: List<Shloka>, onBack: () -> Unit,
    onSave: (Reminder) -> Unit, onDelete: (Reminder) -> Unit,
) {
    val start = remember { reminder ?: Reminder(7, 0) }
    val time = rememberTimePickerState(start.hour, start.minute, DateFormat.is24HourFormat(LocalContext.current))
    var days by rememberSaveable { mutableStateOf(start.days.map { it.value }) }
    var pick by rememberSaveable { mutableStateOf(start.pick) }
    var fixed by rememberSaveable { mutableStateOf(start.fixedShlokaId) }
    var ring by rememberSaveable { mutableStateOf(start.ring) }
    val complete = days.isNotEmpty() && (pick != Pick.FIXED || shlokas.any { it.id == fixed })

    SubScreen(
        if (reminder == null) "New reminder" else "Edit reminder", onBack,
        actions = {
            if (reminder != null) IconButton({ onDelete(reminder) }) { Icon(Icons.Default.Delete, "Delete") }
        },
        bottom = {
            SaveButton("Save reminder", complete) {
                onSave(
                    start.copy(
                        hour = time.hour, minute = time.minute,
                        days = days.map(DayOfWeek::of).toSet(), pick = pick,
                        fixedShlokaId = fixed.takeIf { pick == Pick.FIXED }, ring = ring, enabled = true,
                    )
                )
            }
        },
    ) {
        TimePicker(time, Modifier.align(Alignment.CenterHorizontally))

        Text("Days", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DayOfWeek.entries.forEach { day ->
                val on = day.value in days
                FilterChip(on, { days = if (on) days - day.value else days + day.value }, { Text(day.short()) })
            }
        }

        Row(
            Modifier.fillMaxWidth().toggleable(ring, role = Role.Switch) { ring = it }.heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Alarm sound", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Rings for up to a minute, until you touch the screen",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(ring, null)
        }

        Column {
            Text("Which shloka", style = MaterialTheme.typography.titleMedium)
            Choice("Next in order", pick == Pick.IN_ORDER) { pick = Pick.IN_ORDER }
            Choice("Random", pick == Pick.RANDOM) { pick = Pick.RANDOM }
            Choice("Always the same one", pick == Pick.FIXED) { pick = Pick.FIXED }
            if (pick == Pick.FIXED) FlowRow(
                Modifier.padding(start = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                shlokas.forEach { FilterChip(it.id == fixed, { fixed = it.id }, { Text(it.reference) }) }
            }
        }
    }
}

@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).heightIn(min = 48.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(selected, null, Modifier.padding(horizontal = 12.dp))
    Text(text)
}
