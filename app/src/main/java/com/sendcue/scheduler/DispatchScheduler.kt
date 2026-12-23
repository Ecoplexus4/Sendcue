package com.sendcue.scheduler

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object DispatchScheduler {

    fun scheduleNextAlarm(context: Context, spec: ScheduleSpec): Long? {
        cancelAlarm(context, spec.id)
        if (!spec.enabled) return null

        val triggerAtMillis = computeNextTriggerMillis(spec) ?: return null
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            return null
        }

        val intent = Intent(context, DispatchReceiver::class.java).apply {
            action = "com.sendcue.ACTION_DISPATCH"
            putExtra("SCHEDULE_ID", spec.id)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            spec.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        alarmManager.setExactAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            triggerAtMillis,
            pendingIntent
        )
        return triggerAtMillis
    }

    fun cancelAlarm(context: Context, scheduleId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, DispatchReceiver::class.java).apply {
            action = "com.sendcue.ACTION_DISPATCH"
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            scheduleId.hashCode(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
        }
    }

    fun rescheduleAll(context: Context) {
        val schedules = ScheduleRepository.loadSchedules(context)
        for (spec in schedules) {
            if (spec.enabled) {
                scheduleNextAlarm(context, spec)
            }
        }
    }

    fun computeNextTriggerMillis(
        spec: ScheduleSpec,
        now: LocalDateTime = LocalDateTime.now()
    ): Long? {
        val time = runCatching { LocalTime.parse(spec.time) }.getOrDefault(LocalTime.of(9, 0))
        val start = runCatching { LocalDate.parse(spec.startDate) }
            .getOrDefault(LocalDate.now().plusDays(1))
        val zone = ZoneId.systemDefault()

        val nextDateTime: LocalDateTime? = when (spec.recurrenceType) {
            RecurrenceType.ONCE -> LocalDateTime.of(start, time).takeIf { it.isAfter(now) }
            RecurrenceType.DAILY -> {
                var candidate = LocalDateTime.of(start, time)
                while (!candidate.isAfter(now)) candidate = candidate.plusDays(1)
                candidate
            }
            RecurrenceType.WEEKLY -> {
                var candidate = LocalDateTime.of(start, time)
                while (!candidate.isAfter(now)) candidate = candidate.plusWeeks(1)
                candidate
            }
            RecurrenceType.BIWEEKLY -> {
                var candidate = LocalDateTime.of(start, time)
                while (!candidate.isAfter(now)) candidate = candidate.plusWeeks(2)
                candidate
            }
            RecurrenceType.MONTHLY -> {
                var candidate = LocalDateTime.of(start, time)
                var step = 0L
                while (!candidate.isAfter(now) && step < 240) {
                    step++
                    candidate = LocalDateTime.of(start.plusMonths(step), time)
                }
                candidate.takeIf { it.isAfter(now) }
            }
            RecurrenceType.CUSTOM_INTERVAL -> {
                var candidate = LocalDateTime.of(start, time)
                val step = spec.intervalValue.coerceAtLeast(1).toLong()
                var guard = 0
                while (!candidate.isAfter(now) && guard < 1000) {
                    guard++
                    candidate = when (spec.intervalUnit) {
                        IntervalUnit.DAYS -> candidate.plusDays(step)
                        IntervalUnit.WEEKS -> candidate.plusWeeks(step)
                        IntervalUnit.MONTHS -> LocalDateTime.of(
                            start.plusMonths(step * guard),
                            time
                        )
                    }
                }
                candidate.takeIf { it.isAfter(now) }
            }
            RecurrenceType.CUSTOM_DATES -> spec.customDates
                .mapNotNull { runCatching { LocalDateTime.of(LocalDate.parse(it), time) }.getOrNull() }
                .sorted()
                .firstOrNull { it.isAfter(now) }
        }

        return nextDateTime?.atZone(zone)?.toInstant()?.toEpochMilli()
    }
}
