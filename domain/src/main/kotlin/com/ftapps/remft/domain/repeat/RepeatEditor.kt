package com.ftapps.remft.domain.repeat

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay

enum class RepeatPreset(val key: String) {
    Daily("daily"),
    Weekly("weekly"),
    Weekdays("weekdays"),
    Monthly("monthly"),
    Quarterly("quarterly"),
    HalfYearly("halfYearly"),
    Yearly("yearly"),
}

enum class MonthMode { MonthDay, NthWeekday, AfterDay }

enum class EndType(val wire: String) { Never("never"), Until("until"), Count("count") }

enum class ClampHint { ShortMonths, ShortMonthYearly, LeapDay }

val AfterCompletionUnits: List<RepeatFreq> = listOf(RepeatFreq.Daily, RepeatFreq.Weekly, RepeatFreq.Monthly)

private val WorkWeek = setOf("MO", "TU", "WE", "TH", "FR")

data class RepeatEditor(
    val anchor: LocalDate,
    val basis: RepeatBasis = RepeatBasis.Calendar,
    val freq: RepeatFreq = RepeatFreq.Monthly,
    val interval: Int = 1,
    val weekdays: Set<String> = setOf(RepeatDays.weekdayCode(anchor)),
    val monthMode: MonthMode = MonthMode.MonthDay,
    val monthDays: Set<Int> = setOf(anchor.dayOfMonth),
    val months: Set<Int> = setOf(anchor.monthValue),
    val step: Int = 1,
    val ordinal: Int = 1,
    val ordinalWeekday: String = RepeatDays.weekdayCode(anchor),
    val afterDay: Int = if (anchor.dayOfMonth > 1) anchor.dayOfMonth - 1 else 1,
    val afterWeekday: String = RepeatDays.weekdayCode(anchor),
    val endType: EndType = EndType.Never,
    val until: LocalDate? = null,
    val count: Int = 10,
    val inSeason: Boolean = false,
    val season: RepeatSeason = defaultSeason(anchor),
    val afterFreq: RepeatFreq = RepeatFreq.Daily,
    val afterInterval: Int = 1,
) {
    val isAfter: Boolean get() = basis == RepeatBasis.Completion

    val end: RepeatEnd
        get() = when {
            endType == EndType.Until && until != null -> RepeatEnd.Until(RepeatDays.key(until))
            endType == EndType.Count -> RepeatEnd.Count(count)
            else -> RepeatEnd.Never
        }

    val afterRule: RepeatRule
        get() = RepeatRule(freq = afterFreq, interval = afterInterval, end = end, basis = RepeatBasis.Completion)

    val month: Int get() = months.min()

    val canUseSeason: Boolean get() = !isAfter && (freq == RepeatFreq.Daily || freq == RepeatFreq.Weekly)

    private val activeSeason: RepeatSeason? get() = season.takeIf { inSeason && canUseSeason }

    private val cycled: Boolean get() = freq == RepeatFreq.Monthly && interval == 1 && step > 1

    private val orderedMonthDays: List<Int> get() = monthDays.sortedBy { if (it == -1) Int.MAX_VALUE else it }

    val calendarRule: RepeatRule
        get() = when (freq) {
            RepeatFreq.Daily -> RepeatRule(freq = RepeatFreq.Daily, interval = interval, end = end, season = activeSeason)
            RepeatFreq.Weekly -> RepeatRule(
                freq = RepeatFreq.Weekly,
                interval = interval,
                byWeekday = RepeatWeekdays.filter { it in weekdays }.map { WeekdayPick(it) },
                end = end,
                season = activeSeason,
            )
            RepeatFreq.Monthly, RepeatFreq.Yearly -> {
                val byMonth = when {
                    freq == RepeatFreq.Yearly -> months.sorted()
                    cycled -> Recurrence.evenMonths(month, step)
                    else -> emptyList()
                }
                when (monthMode) {
                    MonthMode.MonthDay -> RepeatRule(
                        freq = freq,
                        interval = interval,
                        byMonthDay = orderedMonthDays,
                        byMonth = byMonth,
                        end = end,
                    )
                    MonthMode.NthWeekday -> RepeatRule(
                        freq = freq,
                        interval = interval,
                        byWeekday = listOf(WeekdayPick(ordinalWeekday, ordinal)),
                        byMonth = byMonth,
                        end = end,
                    )
                    MonthMode.AfterDay -> RepeatPatterns.afterDayRule(afterDay, afterWeekday, end, interval)
                        .copy(freq = freq, byMonth = byMonth)
                }
            }
        }

    val rule: RepeatRule get() = if (isAfter) afterRule else calendarRule

    val activePreset: RepeatPreset?
        get() {
            if (freq == RepeatFreq.Monthly && interval == 1) {
                return when (step) {
                    3 -> RepeatPreset.Quarterly
                    6 -> RepeatPreset.HalfYearly
                    else -> RepeatPreset.Monthly
                }
            }
            if (interval != 1) return null
            return when (freq) {
                RepeatFreq.Daily -> RepeatPreset.Daily
                RepeatFreq.Weekly -> if (weekdays.size == 5 && weekdays.containsAll(WorkWeek)) RepeatPreset.Weekdays else RepeatPreset.Weekly
                RepeatFreq.Monthly -> RepeatPreset.Monthly
                RepeatFreq.Yearly -> RepeatPreset.Yearly
            }
        }

    fun applyPreset(preset: RepeatPreset): RepeatEditor {
        val base = copy(
            interval = 1,
            step = when (preset) {
                RepeatPreset.Quarterly -> 3
                RepeatPreset.HalfYearly -> 6
                else -> 1
            },
        )
        return when (preset) {
            RepeatPreset.Daily -> base.copy(freq = RepeatFreq.Daily)
            RepeatPreset.Weekly -> base.copy(freq = RepeatFreq.Weekly, weekdays = setOf(RepeatDays.weekdayCode(anchor)))
            RepeatPreset.Weekdays -> base.copy(freq = RepeatFreq.Weekly, weekdays = WorkWeek)
            RepeatPreset.Monthly, RepeatPreset.Quarterly, RepeatPreset.HalfYearly -> base.copy(freq = RepeatFreq.Monthly)
            RepeatPreset.Yearly -> base.copy(freq = RepeatFreq.Yearly)
        }
    }

    fun withInterval(value: Int): RepeatEditor = if (value in 1..366) copy(interval = value) else this

    fun withAfterInterval(value: Int): RepeatEditor = if (value in 1..366) copy(afterInterval = value) else this

    fun withFreq(value: RepeatFreq): RepeatEditor = applyPreset(
        when (value) {
            RepeatFreq.Daily -> RepeatPreset.Daily
            RepeatFreq.Weekly -> RepeatPreset.Weekly
            RepeatFreq.Monthly -> RepeatPreset.Monthly
            RepeatFreq.Yearly -> RepeatPreset.Yearly
        },
    )

    fun toggleWeekday(day: String): RepeatEditor = copy(weekdays = weekdays.toggled(day))

    fun toggleMonthDay(day: Int): RepeatEditor = copy(monthDays = monthDays.toggled(day))

    fun toggleMonth(month: Int): RepeatEditor = copy(months = months.toggled(month))

    fun withMonth(month: Int): RepeatEditor = copy(months = setOf(month))

    fun withMonthDay(day: Int): RepeatEditor = copy(monthDays = setOf(day))

    fun withSeasonFrom(day: MonthDay): RepeatEditor = copy(inSeason = true, season = season.copy(from = day))

    fun withSeasonTo(day: MonthDay): RepeatEditor = copy(inSeason = true, season = season.copy(to = day))

    val cycleStartChoices: List<List<Int>> get() = (1..step).map { Recurrence.evenMonths(it, step) }

    val cycleStartChoice: Int get() = (month - 1) % step + 1

    val clampHint: ClampHint?
        get() {
            if (freq != RepeatFreq.Monthly && freq != RepeatFreq.Yearly) return null
            if (monthMode != MonthMode.MonthDay) return null
            val latest = monthDays.max()
            return if (freq == RepeatFreq.Yearly) {
                when {
                    months.any { latest > RepeatDays.lastDayOfMonth(2024, it) } -> ClampHint.ShortMonthYearly
                    2 in months && 29 in monthDays -> ClampHint.LeapDay
                    else -> null
                }
            } else {
                if (latest > 28) ClampHint.ShortMonths else null
            }
        }

    fun preview(previewFrom: LocalDate? = null, max: Int = 5): List<String> = try {
        Recurrence.expand(
            rule,
            anchor = RepeatDays.key(anchor),
            from = if (previewFrom == null || previewFrom < anchor) null else RepeatDays.key(previewFrom),
            max = max,
        )
    } catch (_: IllegalArgumentException) {
        emptyList()
    }

    fun seasonPreview(previewFrom: LocalDate? = null, max: Int = 2): List<Recurrence.SeasonRun> = try {
        Recurrence.seasonRuns(
            rule,
            anchor = RepeatDays.key(anchor),
            from = if (previewFrom == null || previewFrom < anchor) null else RepeatDays.key(previewFrom),
            max = max,
        )
    } catch (_: IllegalArgumentException) {
        emptyList()
    }

    fun afterPreview(today: LocalDate): String? = try {
        Recurrence.nextAfterCompletion(afterRule, RepeatDays.key(today))
    } catch (_: IllegalArgumentException) {
        null
    }

    fun isValid(previewFrom: LocalDate? = null): Boolean =
        validateRepeatRule(rule) == null && (isAfter || preview(previewFrom).isNotEmpty())

    private fun <T> Set<T>.toggled(value: T): Set<T> = when {
        value !in this -> this + value
        size > 1 -> this - value
        else -> this
    }

    companion object {
        fun defaultSeason(anchor: LocalDate): RepeatSeason =
            RepeatSeason(MonthDay.from(anchor), MonthDay.from(anchor.plusMonths(1).minusDays(1)))

        fun open(anchor: LocalDate, initial: RepeatRule? = null): RepeatEditor {
            var editor = RepeatEditor(anchor = anchor)
            val rule = initial ?: return editor
            editor = editor.copy(
                freq = rule.freq,
                interval = rule.interval,
                weekdays = rule.byWeekday.map { it.day }.toSet(),
                months = rule.byMonth.toSet().ifEmpty { setOf(anchor.monthValue) },
                inSeason = rule.season != null,
                season = rule.season ?: editor.season,
            )
            val after = RepeatPatterns.afterDayOf(rule)
            editor = when {
                after != null -> editor.copy(monthMode = MonthMode.AfterDay, afterDay = after.day, afterWeekday = after.weekday)
                rule.byMonthDay.isNotEmpty() ->
                    editor.copy(monthMode = MonthMode.MonthDay, monthDays = rule.byMonthDay.toSet())
                rule.byWeekday.isNotEmpty() && rule.byWeekday.first().ordinal != null && rule.freq != RepeatFreq.Weekly ->
                    editor.copy(
                        monthMode = MonthMode.NthWeekday,
                        ordinal = rule.byWeekday.first().ordinal!!,
                        ordinalWeekday = rule.byWeekday.first().day,
                    )
                else -> editor
            }
            val monthStep = Recurrence.monthStep(rule)
            if (monthStep != null) {
                editor = editor.copy(step = monthStep, interval = 1, months = setOf(editor.month))
            } else if (rule.freq == RepeatFreq.Monthly && rule.interval == 1 && rule.byMonth.isNotEmpty()) {
                editor = editor.copy(freq = RepeatFreq.Yearly)
            }
            val end = rule.end
            editor = editor.copy(
                endType = when (end) {
                    is RepeatEnd.Until -> EndType.Until
                    is RepeatEnd.Count -> EndType.Count
                    RepeatEnd.Never -> EndType.Never
                },
                until = (end as? RepeatEnd.Until)?.let { runCatching { LocalDate.parse(it.until) }.getOrNull() },
                count = (end as? RepeatEnd.Count)?.count ?: 10,
            )
            if (rule.isAfterCompletion) {
                editor = editor.copy(
                    basis = RepeatBasis.Completion,
                    afterFreq = if (rule.freq in AfterCompletionUnits) rule.freq else RepeatFreq.Daily,
                    afterInterval = rule.interval,
                    freq = RepeatFreq.Monthly,
                    interval = 1,
                )
            }
            return editor
        }

        fun firstRepeatDue(rule: RepeatRule, from: LocalDateTime): LocalDateTime? {
            if (rule.isAfterCompletion) return from
            return try {
                val days = Recurrence.expand(rule, anchor = RepeatDays.key(from.toLocalDate()), max = 1)
                if (days.isEmpty()) {
                    null
                } else {
                    LocalDate.parse(days.first()).atTime(from.hour, from.minute)
                }
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}
