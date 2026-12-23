package com.sendcue.scheduler

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object ScheduleRepository {
    private const val PREFS_NAME = "sendcue_store"
    private const val KEY_SCHEDULES = "schedules_json_v2"
    private const val KEY_RECIPIENTS = "recipients_json_v2"
    private const val KEY_LOGS = "logs_json"

    fun loadSchedules(context: Context): MutableList<ScheduleSpec> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SCHEDULES, null) ?: run {
            val imported = loadAssetSchedules(context)
            if (imported.isNotEmpty()) {
                saveSchedules(context, imported)
                return imported.toMutableList()
            }
            return mutableListOf()
        }
        return parseSchedulesJson(raw).toMutableList()
    }

    fun saveSchedules(context: Context, schedules: List<ScheduleSpec>) {
        val arr = JSONArray()
        for (s in schedules) {
            val recArr = JSONArray()
            for (r in s.recipients) {
                recArr.put(
                    JSONObject().apply {
                        put("name", r.name)
                        put("type", r.type.name)
                        put("phoneNumber", r.phoneNumber)
                    }
                )
            }
            val obj = JSONObject().apply {
                put("id", s.id)
                put("title", s.title)
                put("message", s.message)
                put("recipients", recArr)
                put("attachmentFiles", JSONArray(s.attachmentFiles))
                put("whatsappPackage", s.whatsappPackage)
                put("autoSend", s.autoSend)
                put("delayBetweenGroupsSec", s.delayBetweenGroupsSec)
                put("recurrenceType", s.recurrenceType.name)
                put("startDate", s.startDate)
                put("time", s.time)
                put("intervalValue", s.intervalValue)
                put("intervalUnit", s.intervalUnit.name)
                put("customDates", JSONArray(s.customDates))
                put("enabled", s.enabled)
            }
            arr.put(obj)
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SCHEDULES, arr.toString())
            .apply()
    }

    fun findById(context: Context, id: String): ScheduleSpec? {
        return loadSchedules(context).firstOrNull { it.id == id }
    }

    fun loadRecipients(context: Context): MutableList<RecipientSpec> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RECIPIENTS, null)
        if (raw.isNullOrBlank()) {
            val fromSchedules = loadSchedules(context)
                .flatMap { it.recipients }
                .distinctBy { "${it.type}:${it.name.lowercase()}" }
            val defaults = if (fromSchedules.isNotEmpty()) {
                fromSchedules
            } else {
                listOf(
                    RecipientSpec("Operations Leads", RecipientType.GROUP),
                    RecipientSpec("Finance Committee", RecipientType.GROUP),
                    RecipientSpec("Field Engineering Updates", RecipientType.GROUP)
                )
            }
            saveRecipients(context, defaults)
            return defaults.toMutableList()
        }
        val arr = JSONArray(raw)
        return MutableList(arr.length()) { idx ->
            val o = arr.getJSONObject(idx)
            RecipientSpec(
                name = o.optString("name"),
                type = runCatching {
                    RecipientType.valueOf(o.optString("type", "GROUP"))
                }.getOrDefault(RecipientType.GROUP),
                phoneNumber = o.optString("phoneNumber", "")
            )
        }
    }

    fun saveRecipients(context: Context, recipients: List<RecipientSpec>) {
        val arr = JSONArray()
        for (r in recipients.distinctBy { "${it.type}:${it.name.lowercase()}" }) {
            arr.put(
                JSONObject().apply {
                    put("name", r.name)
                    put("type", r.type.name)
                    put("phoneNumber", r.phoneNumber)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RECIPIENTS, arr.toString())
            .apply()
    }

    fun appendLog(context: Context, item: DispatchLogItem) {
        val current = loadLogs(context)
        current.add(0, item)
        val trimmed = current.take(100)
        val arr = JSONArray()
        for (l in trimmed) {
            arr.put(
                JSONObject().apply {
                    put("id", l.id)
                    put("scheduleTitle", l.scheduleTitle)
                    put("triggeredAtMillis", l.triggeredAtMillis)
                    put("groupNames", JSONArray(l.groupNames))
                    put("attachmentCount", l.attachmentCount)
                    put("statusNote", l.statusNote)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LOGS, arr.toString())
            .apply()
    }

    fun loadLogs(context: Context): MutableList<DispatchLogItem> {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LOGS, null) ?: return mutableListOf()
        val arr = JSONArray(raw)
        val result = mutableListOf<DispatchLogItem>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val groupsArr = o.optJSONArray("groupNames") ?: JSONArray()
            result.add(
                DispatchLogItem(
                    id = o.optString("id"),
                    scheduleTitle = o.optString("scheduleTitle"),
                    triggeredAtMillis = o.optLong("triggeredAtMillis"),
                    groupNames = List(groupsArr.length()) { groupsArr.getString(it) },
                    attachmentCount = o.optInt("attachmentCount"),
                    statusNote = o.optString("statusNote")
                )
            )
        }
        return result
    }

    /** Copies a picked document into internal filesDir/attachments/ for FileProvider sharing. */
    fun copyAttachmentToInternalStorage(context: Context, uri: Uri): String? {
        val resolver = context.contentResolver
        var displayName = "attachment_${System.currentTimeMillis()}"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val found = cursor.getString(idx)
                    if (!found.isNullOrBlank()) displayName = found
                }
            }
        }
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dir = File(context.filesDir, "attachments").apply { mkdirs() }
        val target = File(dir, safeName)
        return try {
            resolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            safeName
        } catch (_: Exception) {
            null
        }
    }

    private fun parseSchedulesJson(raw: String): List<ScheduleSpec> {
        val arr = JSONArray(raw)
        val list = mutableListOf<ScheduleSpec>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val recArr = o.optJSONArray("recipients")
            val parsedRecipients = if (recArr != null) {
                List(recArr.length()) { idx ->
                    val r = recArr.getJSONObject(idx)
                    RecipientSpec(
                        name = r.optString("name"),
                        type = runCatching {
                            RecipientType.valueOf(r.optString("type", "GROUP"))
                        }.getOrDefault(RecipientType.GROUP),
                        phoneNumber = r.optString("phoneNumber", "")
                    )
                }.filter { it.name.isNotBlank() }
            } else {
                val gArr = o.optJSONArray("groupNames") ?: JSONArray()
                List(gArr.length()) { RecipientSpec(gArr.getString(it), RecipientType.GROUP) }
            }
            val fArr = o.optJSONArray("attachmentFiles") ?: JSONArray()
            val cArr = o.optJSONArray("customDates") ?: JSONArray()
            list.add(
                ScheduleSpec(
                    id = o.optString("id"),
                    title = o.optString("title"),
                    message = o.optString("message"),
                    recipients = parsedRecipients,
                    attachmentFiles = List(fArr.length()) { fArr.getString(it) },
                    whatsappPackage = o.optString("whatsappPackage", "com.whatsapp"),
                    autoSend = o.optBoolean("autoSend", true),
                    delayBetweenGroupsSec = o.optInt("delayBetweenGroupsSec", 4),
                    recurrenceType = runCatching {
                        RecurrenceType.valueOf(o.optString("recurrenceType", "ONCE"))
                    }.getOrDefault(RecurrenceType.ONCE),
                    startDate = o.optString("startDate", "2026-12-22"),
                    time = o.optString("time", "09:00"),
                    intervalValue = o.optInt("intervalValue", 2),
                    intervalUnit = runCatching {
                        IntervalUnit.valueOf(o.optString("intervalUnit", "WEEKS"))
                    }.getOrDefault(IntervalUnit.WEEKS),
                    customDates = List(cArr.length()) { cArr.getString(it) },
                    enabled = o.optBoolean("enabled", true)
                )
            )
        }
        return list
    }

    private fun loadAssetSchedules(context: Context): List<ScheduleSpec> {
        return try {
            val json = context.assets.open("schedules.json").bufferedReader().use { it.readText() }
            val root = JSONObject(json)
            val arr = root.optJSONArray("schedules") ?: return emptyList()
            val list = mutableListOf<ScheduleSpec>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val itemsArr = o.optJSONArray("recipients") ?: o.optJSONArray("groups") ?: JSONArray()
                val recipients = List(itemsArr.length()) { idx ->
                    val r = itemsArr.getJSONObject(idx)
                    val typeVal = if (r.optString("type", "group").equals("contact", ignoreCase = true)) {
                        RecipientType.CONTACT
                    } else RecipientType.GROUP
                    RecipientSpec(
                        name = r.optString("displayName"),
                        type = typeVal,
                        phoneNumber = r.optString("phoneNumber", "")
                    )
                }.filter { it.name.isNotBlank() }

                val rec = o.optJSONObject("recurrence") ?: JSONObject()
                val customArr = rec.optJSONArray("customDates") ?: JSONArray()
                val typeStr = rec.optString("type", "once").uppercase()
                val mappedType = when (typeStr) {
                    "DAILY" -> RecurrenceType.DAILY
                    "WEEKLY" -> RecurrenceType.WEEKLY
                    "BIWEEKLY" -> RecurrenceType.BIWEEKLY
                    "MONTHLY" -> RecurrenceType.MONTHLY
                    "CUSTOM_INTERVAL" -> RecurrenceType.CUSTOM_INTERVAL
                    "CUSTOM_DATES" -> RecurrenceType.CUSTOM_DATES
                    else -> RecurrenceType.ONCE
                }
                val unitStr = rec.optString("intervalUnit", "weeks").uppercase()
                val mappedUnit = runCatching { IntervalUnit.valueOf(unitStr) }
                    .getOrDefault(IntervalUnit.WEEKS)
                list.add(
                    ScheduleSpec(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        message = o.optString("message"),
                        recipients = recipients,
                        attachmentFiles = emptyList(),
                        whatsappPackage = o.optString("whatsappPackage", "com.whatsapp"),
                        autoSend = o.optBoolean("autoSend", true),
                        delayBetweenGroupsSec = o.optInt("delayBetweenGroupsSec", 4),
                        recurrenceType = mappedType,
                        startDate = rec.optString("startDate", "2026-12-22"),
                        time = rec.optString("time", "09:00"),
                        intervalValue = rec.optInt("intervalValue", 2),
                        intervalUnit = mappedUnit,
                        customDates = List(customArr.length()) { customArr.getString(it) },
                        enabled = o.optString("status", "active") == "active"
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }
}
