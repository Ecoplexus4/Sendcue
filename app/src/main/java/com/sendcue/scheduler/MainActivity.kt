package com.sendcue.scheduler

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Date
import java.util.Locale

private val SendCueColors = lightColorScheme(
    primary = Color(0xFF12694F),
    onPrimary = Color.White,
    background = Color(0xFFF6F7F6),
    surface = Color.White,
    onSurface = Color(0xFF141C18),
    surfaceVariant = Color(0xFFEBEEEC),
    onSurfaceVariant = Color(0xFF526159)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DispatchScheduler.rescheduleAll(this)
        setContent {
            MaterialTheme(colorScheme = SendCueColors) {
                SendCueScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SendCueScreen() {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var schedules by remember { mutableStateOf(ScheduleRepository.loadSchedules(context)) }
    var recipients by remember { mutableStateOf(ScheduleRepository.loadRecipients(context)) }
    var logs by remember { mutableStateOf(ScheduleRepository.loadLogs(context)) }
    var showComposer by remember { mutableStateOf(false) }

    fun persistSchedules(next: List<ScheduleSpec>) {
        schedules = next.toMutableList()
        ScheduleRepository.saveSchedules(context, next)
    }

    fun persistRecipients(next: List<RecipientSpec>) {
        recipients = next.toMutableList()
        ScheduleRepository.saveRecipients(context, next)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("SendCue", fontWeight = FontWeight.Bold) }
            )
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                FloatingActionButton(
                    onClick = { showComposer = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White
                ) {
                    Icon(Icons.Default.Add, contentDescription = "New schedule")
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val tabTitles = listOf("Queue", "Chats", "History", "Setup")
            TabRow(selectedTabIndex = selectedTab) {
                tabTitles.forEachIndexed { idx, label ->
                    Tab(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        text = { Text(label, maxLines = 1) }
                    )
                }
            }

            when (selectedTab) {
                0 -> QueueTab(
                    schedules = schedules,
                    onToggleEnabled = { target ->
                        val next = schedules.map {
                            if (it.id == target.id) {
                                val updated = it.copy(enabled = !it.enabled)
                                if (updated.enabled) DispatchScheduler.scheduleNextAlarm(context, updated)
                                else DispatchScheduler.cancelAlarm(context, updated.id)
                                updated
                            } else it
                        }
                        persistSchedules(next)
                    },
                    onRunNow = { target ->
                        DispatchReceiver.launchNow(context, target)
                        logs = ScheduleRepository.loadLogs(context)
                    },
                    onDelete = { target ->
                        DispatchScheduler.cancelAlarm(context, target.id)
                        persistSchedules(schedules.filterNot { it.id == target.id })
                    }
                )

                1 -> RecipientsTab(
                    recipients = recipients,
                    onAddRecipient = { spec ->
                        if (spec.name.isNotBlank()) {
                            persistRecipients(recipients + spec)
                        }
                    },
                    onDeleteRecipient = { target ->
                        persistRecipients(
                            recipients.filterNot { it.name == target.name && it.type == target.type }
                        )
                    }
                )

                2 -> HistoryTab(logs = logs)

                3 -> PermissionsTab(context = context)
            }
        }
    }

    if (showComposer) {
        ComposerDialog(
            recipients = recipients,
            onDismiss = { showComposer = false },
            onSave = { newSpec ->
                val updated = listOf(newSpec) + schedules
                persistSchedules(updated)
                DispatchScheduler.scheduleNextAlarm(context, newSpec)
                showComposer = false
            }
        )
    }
}

@Composable
private fun QueueTab(
    schedules: List<ScheduleSpec>,
    onToggleEnabled: (ScheduleSpec) -> Unit,
    onRunNow: (ScheduleSpec) -> Unit,
    onDelete: (ScheduleSpec) -> Unit
) {
    if (schedules.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("No scheduled messages yet", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            Text(
                "Tap + to pick groups or individual contacts, wording, attachments, and send dates.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(schedules, key = { it.id }) { spec ->
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(spec.title, fontWeight = FontWeight.Bold)
                            Text(
                                "${spec.recurrenceType.name.lowercase().replace('_', ' ')} · ${spec.startDate} at ${spec.time}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = spec.enabled,
                            onCheckedChange = { onToggleEnabled(spec) }
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        spec.message.ifBlank { "Document-only message" },
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 3
                    )

                    Spacer(Modifier.height(8.dp))
                    Text(
                        "To: ${spec.groupNames.joinToString(", ")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (spec.attachmentFiles.isNotEmpty()) {
                        Text(
                            "Attachments: ${spec.attachmentFiles.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { onRunNow(spec) }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Text(" Send now")
                        }
                        IconButton(onClick = { onDelete(spec) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete schedule")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecipientsTab(
    recipients: List<RecipientSpec>,
    onAddRecipient: (RecipientSpec) -> Unit,
    onDeleteRecipient: (RecipientSpec) -> Unit
) {
    var draftName by remember { mutableStateOf("") }
    var draftPhone by remember { mutableStateOf("") }
    var draftType by remember { mutableStateOf(RecipientType.GROUP) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "Add WhatsApp groups or individual contacts. Include country code on phone numbers for direct chats.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = draftType == RecipientType.GROUP,
                onClick = { draftType = RecipientType.GROUP },
                label = { Text("Group") }
            )
            FilterChip(
                selected = draftType == RecipientType.CONTACT,
                onClick = { draftType = RecipientType.CONTACT },
                label = { Text("Individual contact") }
            )
        }

        OutlinedTextField(
            value = draftName,
            onValueChange = { draftName = it },
            label = {
                Text(if (draftType == RecipientType.CONTACT) "Contact name" else "Exact group name")
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        if (draftType == RecipientType.CONTACT) {
            OutlinedTextField(
                value = draftPhone,
                onValueChange = { draftPhone = it },
                label = { Text("Phone number (e.g., +2348012345678)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Button(
            onClick = {
                if (draftName.isNotBlank()) {
                    onAddRecipient(
                        RecipientSpec(
                            name = draftName.trim(),
                            type = draftType,
                            phoneNumber = if (draftType == RecipientType.CONTACT) draftPhone.trim() else ""
                        )
                    )
                    draftName = ""
                    draftPhone = ""
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (draftType == RecipientType.CONTACT) "Add contact" else "Add group")
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(recipients) { rec ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rec.name, fontWeight = FontWeight.Medium)
                            Text(
                                buildString {
                                    append(if (rec.type == RecipientType.CONTACT) "Contact" else "Group")
                                    if (rec.phoneNumber.isNotBlank()) {
                                        append(" · ${rec.phoneNumber}")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { onDeleteRecipient(rec) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove recipient")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTab(logs: List<DispatchLogItem>) {
    val formatter = remember { SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.getDefault()) }
    if (logs.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("No dispatch runs yet", style = MaterialTheme.typography.titleMedium)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(logs, key = { it.id }) { log ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(log.scheduleTitle, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${formatter.format(Date(log.triggeredAtMillis))} · ${log.groupNames.size} recipients · ${log.attachmentCount} files",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(log.statusNote, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun PermissionsTab(context: Context) {
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val exactAlarmOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        alarmManager.canScheduleExactAlarms()
    } else true
    val batteryOk = powerManager.isIgnoringBatteryOptimizations(context.packageName)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Required Android Permissions", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

        PermissionCard(
            title = "Exact Alarms",
            description = if (exactAlarmOk) "Granted — SendCue can wake at the exact minute." else "Allow SendCue under Alarms & reminders so schedules fire on time.",
            actionLabel = "Open Alarm Settings"
        ) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                        data = Uri.parse("package:${context.packageName}")
                    }
                )
            }
        }

        PermissionCard(
            title = "Accessibility Service",
            description = "Required so SendCue can select your target groups or contacts and optionally tap Send automatically.",
            actionLabel = "Open Accessibility Settings"
        ) {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        PermissionCard(
            title = "Battery Optimization",
            description = if (batteryOk) "Unrestricted — background wake-ups are protected." else "Set SendCue to Unrestricted so Android does not delay scheduled runs.",
            actionLabel = "Open Battery Settings"
        ) {
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
            )
        }
    }
}

@Composable
private fun PermissionCard(
    title: String,
    description: String,
    actionLabel: String,
    onClick: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onClick) {
                Text(actionLabel)
            }
        }
    }
}

@Composable
private fun ComposerDialog(
    recipients: List<RecipientSpec>,
    onDismiss: () -> Unit,
    onSave: (ScheduleSpec) -> Unit
) {
    val context = LocalContext.current
    var title by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var startDate by remember { mutableStateOf(LocalDate.now().plusDays(1).toString()) }
    var time by remember { mutableStateOf("09:00") }
    var customDatesRaw by remember { mutableStateOf("") }
    var recurrenceType by remember { mutableStateOf(RecurrenceType.BIWEEKLY) }
    var autoSend by remember { mutableStateOf(true) }
    var useBusiness by remember { mutableStateOf(false) }
    val selectedRecipients = remember { mutableStateListOf<RecipientSpec>().apply { recipients.firstOrNull()?.let(::add) } }
    val attachedFiles = remember { mutableStateListOf<String>() }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        for (uri in uris) {
            val savedName = ScheduleRepository.copyAttachmentToInternalStorage(context, uri)
            if (savedName != null && !attachedFiles.contains(savedName)) {
                attachedFiles.add(savedName)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New scheduled dispatch") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    label = { Text("Message wording") },
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Repeat", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(RecurrenceType.entries) { type ->
                        FilterChip(
                            selected = recurrenceType == type,
                            onClick = { recurrenceType = type },
                            label = { Text(type.name.lowercase().replace('_', ' ')) }
                        )
                    }
                }

                if (recurrenceType == RecurrenceType.CUSTOM_DATES) {
                    OutlinedTextField(
                        value = customDatesRaw,
                        onValueChange = { customDatesRaw = it },
                        label = { Text("Dates (YYYY-MM-DD, comma-separated)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = startDate,
                        onValueChange = { startDate = it },
                        label = { Text("Start date (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = time,
                    onValueChange = { time = it },
                    label = { Text("Time (HH:mm 24h)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Recipients (groups & contacts)", style = MaterialTheme.typography.labelLarge)
                recipients.forEach { rec ->
                    val checked = selectedRecipients.any { it.name == rec.name && it.type == rec.type }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                if (isChecked) selectedRecipients.add(rec)
                                else selectedRecipients.removeAll { it.name == rec.name && it.type == rec.type }
                            }
                        )
                        Text(
                            if (rec.type == RecipientType.CONTACT) "${rec.name} (Contact)"
                            else rec.name
                        )
                    }
                }

                OutlinedButton(
                    onClick = { filePicker.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (attachedFiles.isEmpty()) "Attach documents"
                        else "${attachedFiles.size} document(s) attached"
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Auto-tap Send")
                    Switch(checked = autoSend, onCheckedChange = { autoSend = it })
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Use WhatsApp Business")
                    Switch(checked = useBusiness, onCheckedChange = { useBusiness = it })
                }
            }
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                onClick = {
                    val cleanCustomDates = customDatesRaw
                        .split(",")
                        .map { it.trim() }
                        .filter { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
                    if (title.isBlank() || selectedRecipients.isEmpty()) return@Button
                    onSave(
                        ScheduleSpec(
                            title = title.trim(),
                            message = message.trim(),
                            recipients = selectedRecipients.toList(),
                            attachmentFiles = attachedFiles.toList(),
                            whatsappPackage = if (useBusiness) "com.whatsapp.w4b" else "com.whatsapp",
                            autoSend = autoSend,
                            recurrenceType = recurrenceType,
                            startDate = startDate.trim(),
                            time = time.trim(),
                            customDates = cleanCustomDates
                        )
                    )
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
