package com.ftapps.remft.ui.repeat

import com.ftapps.remft.domain.repeat.Edit
import com.ftapps.remft.domain.repeat.RepeatDays
import com.ftapps.remft.domain.repeat.RepeatEditor
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatPreset
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.repeat.SeriesRecord
import com.ftapps.remft.domain.repeat.WallClock
import com.ftapps.remft.domain.tasks.DateInput
import com.ftapps.remft.domain.tasks.DefaultTime
import com.ftapps.remft.domain.tasks.Task
import com.ftapps.remft.ui.tasks.toLocal
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class RepeatChoice(val rule: RepeatRule, val time: LocalTime, val remindMinutesBefore: Int?)

data class ScheduleChange(val rule: RepeatRule, val time: LocalTime?, val remindMinutesBefore: Edit<Int?>?)

enum class RingKind(val key: String) { At("at"), Before("before"), Keep("keep") }

data class RingOption(val kind: RingKind, val minutes: Int?)

data class RingTime(val time: LocalTime, val daysBefore: Int)

data class RepeatTiming(
    val day: LocalDate?,
    val time: LocalTime,
    val remindMinutesBefore: Int?,
    val isUrgent: Boolean,
) {
    val ringOptions: List<RingOption>
        get() = buildList {
            add(RingOption(RingKind.At, if (remindMinutesBefore == null) null else 0))
            add(RingOption(RingKind.Before, HOUR_BEFORE))
            if (remindMinutesBefore != null && remindMinutesBefore != 0 && remindMinutesBefore != HOUR_BEFORE) {
                add(RingOption(RingKind.Keep, remindMinutesBefore))
            }
        }

    fun startAt(time: LocalTime, now: LocalDateTime): LocalDateTime = DateInput.withTime(day?.atStartOfDay(), time, null, now)

    fun firstDue(rule: RepeatRule, time: LocalTime, now: LocalDateTime): LocalDateTime {
        val start = startAt(time, now)
        return RepeatEditor.firstRepeatDue(rule, start) ?: start
    }

    fun changeFrom(saved: RepeatRule, choice: RepeatChoice): ScheduleChange? {
        val untouched = day != null && choice.rule == RepeatEditor.open(day, saved).rule
        val change = ScheduleChange(
            rule = if (untouched) saved else choice.rule,
            time = choice.time.takeIf { it != time },
            remindMinutesBefore = if (choice.remindMinutesBefore == remindMinutesBefore) null else Edit(choice.remindMinutesBefore),
        )
        return change.takeIf { it.rule != saved || it.time != null || it.remindMinutesBefore != null }
    }

    companion object {
        const val HOUR_BEFORE = 60

        fun of(task: Task, now: LocalDateTime, zone: ZoneId): RepeatTiming {
            val at = (task.dueAt ?: task.remindAt)?.toLocal(zone)
            return RepeatTiming(
                day = at?.toLocalDate(),
                time = (at ?: DefaultTime.repeatStart(now)).toLocalTime().truncatedTo(ChronoUnit.MINUTES),
                remindMinutesBefore = task.remindAt?.let { Duration.between(it, task.dueAt ?: it).toMinutes().toInt() },
                isUrgent = task.isUrgent,
            )
        }

        fun of(record: SeriesRecord): RepeatTiming {
            val at = WallClock.wallClock(record.anchorAt, record.timezone)
            val template = record.template
            return RepeatTiming(
                day = at.toLocalDate(),
                time = at.toLocalTime().truncatedTo(ChronoUnit.MINUTES),
                remindMinutesBefore = template.remindMinutesBefore,
                isUrgent = template.isUrgent,
            )
        }

        fun ringTimes(time: LocalTime, remindMinutesBefore: Int?, isUrgent: Boolean): List<RingTime> {
            val due = LocalDate.of(2026, 1, 1).atTime(time)
            val remind = remindMinutesBefore?.let { due.minusMinutes(it.toLong()) }
            return listOfNotNull(remind, due.takeIf { isUrgent || remind == null })
                .distinct()
                .sorted()
                .map { RingTime(it.toLocalTime(), ChronoUnit.DAYS.between(it.toLocalDate(), due.toLocalDate()).toInt()) }
        }
    }
}

val RepeatShortcuts: List<RepeatPreset> = listOf(RepeatPreset.Weekdays, RepeatPreset.Quarterly, RepeatPreset.HalfYearly)

val RepeatEditor.shownInterval: Int get() = if (freq == RepeatFreq.Monthly && interval == 1) step else interval

val RepeatEditor.shownWeekdays: Set<String> get() = weekdays.ifEmpty { setOf(RepeatDays.weekdayCode(anchor)) }

fun RepeatEditor.withShownInterval(value: Int): RepeatEditor = when {
    freq != RepeatFreq.Monthly -> withInterval(value)
    value == 3 || value == 6 -> copy(interval = 1, step = value)
    else -> copy(step = 1).withInterval(value)
}

fun RepeatEditor.tapWeekday(day: String): RepeatEditor = copy(weekdays = shownWeekdays).toggleWeekday(day)

fun RepeatEditor.tapFreq(value: RepeatFreq): RepeatEditor =
    if (freq == value && activePreset !in RepeatShortcuts) this else withFreq(value)

fun RepeatEditor.tapShortcut(preset: RepeatPreset): RepeatEditor =
    if (activePreset == preset) withFreq(freq) else applyPreset(preset)
