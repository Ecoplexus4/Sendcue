package com.sendcue.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import androidx.core.content.FileProvider
import java.io.File

class DispatchReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val scheduleId = intent.getStringExtra("SCHEDULE_ID") ?: return
        val spec = ScheduleRepository.findById(context, scheduleId) ?: return

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "SendCue:DispatchWakeLock"
        )
        wakeLock.acquire(30_000L)

        try {
            launchNow(context, spec)

            // Re-arm recurring schedules (daily, weekly, biweekly, monthly, custom dates)
            if (spec.recurrenceType != RecurrenceType.ONCE) {
                DispatchScheduler.scheduleNextAlarm(context, spec)
            }
        } finally {
            if (wakeLock.isHeld) wakeLock.release()
        }
    }

    companion object {
        fun launchNow(context: Context, spec: ScheduleSpec) {
            DispatchQueueState.enqueue(
                groupNames = spec.groupNames,
                message = spec.message,
                autoSend = spec.autoSend,
                delayMs = spec.delayBetweenGroupsSec.coerceAtLeast(2) * 1000L
            )

            val attachmentsDir = File(context.filesDir, "attachments")
            val uris = ArrayList<Uri>()
            for (fileName in spec.attachmentFiles) {
                val file = File(attachmentsDir, fileName)
                if (file.exists()) {
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file
                    )
                    uris.add(uri)
                    context.grantUriPermission(
                        spec.whatsappPackage,
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }

            // Direct phone-number launch when targeting a single individual contact with no attachments
            val singleContact = spec.recipients.singleOrNull()?.takeIf {
                it.type == RecipientType.CONTACT && it.phoneNumber.replace(Regex("\\D"), "").length >= 7
            }

            val launchIntent: Intent = if (singleContact != null && uris.isEmpty()) {
                val digits = singleContact.phoneNumber.replace(Regex("\\D"), "")
                val encodedText = Uri.encode(spec.message)
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://api.whatsapp.com/send?phone=$digits&text=$encodedText")
                ).apply {
                    setPackage(spec.whatsappPackage)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                when {
                    uris.size > 1 -> Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                        type = "*/*"
                        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    }
                    uris.size == 1 -> Intent(Intent.ACTION_SEND).apply {
                        type = "*/*"
                        putExtra(Intent.EXTRA_STREAM, uris.first())
                    }
                    else -> Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                    }
                }.apply {
                    setPackage(spec.whatsappPackage)
                    putExtra(Intent.EXTRA_TEXT, spec.message)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }

            val note = try {
                context.startActivity(launchIntent)
                if (singleContact != null && uris.isEmpty()) {
                    "Opened direct chat with ${singleContact.name}"
                } else {
                    "Launched ${spec.whatsappPackage} for ${spec.recipients.size} recipient(s)"
                }
            } catch (e: Exception) {
                "Failed to open WhatsApp: ${e.message}"
            }

            ScheduleRepository.appendLog(
                context,
                DispatchLogItem(
                    scheduleTitle = spec.title,
                    triggeredAtMillis = System.currentTimeMillis(),
                    groupNames = spec.groupNames,
                    attachmentCount = uris.size,
                    statusNote = note
                )
            )
        }
    }
}
