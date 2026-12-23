package com.sendcue.scheduler

import java.util.UUID

enum class RecipientType {
    GROUP,
    CONTACT
}

data class RecipientSpec(
    val name: String,
    val type: RecipientType = RecipientType.GROUP,
    val phoneNumber: String = ""
)

enum class RecurrenceType {
    ONCE,
    DAILY,
    WEEKLY,
    BIWEEKLY,
    MONTHLY,
    CUSTOM_INTERVAL,
    CUSTOM_DATES
}

enum class IntervalUnit {
    DAYS,
    WEEKS,
    MONTHS
}

data class ScheduleSpec(
    val id: String = "sch_${UUID.randomUUID().toString().take(8)}",
    val title: String,
    val message: String,
    val recipients: List<RecipientSpec>,
    val attachmentFiles: List<String> = emptyList(),
    val whatsappPackage: String = "com.whatsapp",
    val autoSend: Boolean = true,
    val delayBetweenGroupsSec: Int = 4,
    val recurrenceType: RecurrenceType = RecurrenceType.ONCE,
    val startDate: String, // YYYY-MM-DD
    val time: String,      // HH:mm
    val intervalValue: Int = 2,
    val intervalUnit: IntervalUnit = IntervalUnit.WEEKS,
    val customDates: List<String> = emptyList(),
    val enabled: Boolean = true
) {
    val groupNames: List<String>
        get() = recipients.map { it.name }
}

data class DispatchLogItem(
    val id: String = "log_${UUID.randomUUID().toString().take(8)}",
    val scheduleTitle: String,
    val triggeredAtMillis: Long,
    val groupNames: List<String>,
    val attachmentCount: Int,
    val statusNote: String
)
