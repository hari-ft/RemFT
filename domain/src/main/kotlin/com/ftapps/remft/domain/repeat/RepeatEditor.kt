package com.ftapps.remft.domain.repeat

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay

enum class MonthMode { MonthDay, NthWeekday, AfterDay }

enum class EndType(val wire: String) { Never("never"), Until("until"), Count("count") }

enum class ClampHint { ShortMonths, ShortMonthYearly, LeapDay }

val AfterCompletionUnits: List<RepeatFreq> = listOf(RepeatFreq.Daily, RepeatFreq.Weekly, RepeatFreq.Monthly)

private val WorkWeek = setOf("MO", "TU", "WE", "TH", "FR")

private val CycleSteps = setOf(3, 6)

private val Intervals = 1..366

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
        get() = RepeatRule(freq = afterFreq, interval = afterInterval, end = end, basis = RepeatBasis.Completion, season = activeSeason)

    val unit: RepeatFreq get() = if (isAfter) afterFreq else freq

    val units: List<RepeatFreq> get() = if (isAfter) AfterCompletionUnits else RepeatFreq.entries

    val every: Int get() = if (isAfter) afterInterval else calendarEvery

    val picksWeekdays: Boolean get() = !isAfter && freq == RepeatFreq.Weekly

    val picksMonthDays: Boolean get() = !isAfter && (freq == RepeatFreq.Monthly || freq == RepeatFreq.Yearly)

    val picksCycle: Boolean get() = !isAfter && cycled && !inSeason

    val shownWeekdays: Set<String> get() = weekdays.ifEmpty { setOf(RepeatDays.weekdayCode(anchor)) }

    val isWorkWeek: Boolean get() = weekdays == WorkWeek

    val month: Int get() = months.min()

    private val activeSeason: RepeatSeason? get() = season.takeIf { inSeason }

    private val cycled: Boolean get() = freq == RepeatFreq.Monthly && interval == 1 && step > 1

    private val calendarEvery: Int get() = if (cycled) step else interval

    private val paceAfterCompletion: Pair<RepeatFreq, Int>
        get() = if (freq == RepeatFreq.Yearly) RepeatFreq.Monthly to minOf(calendarEvery * 12, Intervals.last) else freq to calendarEvery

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
                    cycled && !inSeason -> Recurrence.evenMonths(month, step)
                    else -> emptyList()
                }
                val monthInterval = if (cycled && inSeason) step else interval
                when (monthMode) {
                    MonthMode.MonthDay -> RepeatRule(
                        freq = freq,
                        interval = monthInterval,
                        byMonthDay = orderedMonthDays,
                        byMonth = byMonth,
                        end = end,
                        season = activeSeason,
                    )
                    MonthMode.NthWeekday -> RepeatRule(
                        freq = freq,
                        interval = monthInterval,
                        byWeekday = listOf(WeekdayPick(ordinalWeekday, ordinal)),
                        byMonth = byMonth,
                        end = end,
                        season = activeSeason,
                    )
                    MonthMode.AfterDay -> RepeatPatterns.afterDayRule(afterDay, afterWeekday, end, monthInterval)
                        .copy(freq = freq, byMonth = byMonth, season = activeSeason)
                }
            }
        }

    val rule: RepeatRule get() = if (isAfter) afterRule else calendarRule

    fun withEvery(value: Int): RepeatEditor = when {
        value !in Intervals -> this
        isAfter -> copy(afterInterval = value)
        freq == RepeatFreq.Monthly && value in CycleSteps -> copy(interval = 1, step = value)
        else -> copy(interval = value, step = 1)
    }

    fun withUnit(value: RepeatFreq): RepeatEditor = when {
        value == unit || value !in units -> this
        isAfter -> copy(afterFreq = value)
        else -> copy(freq = value).withEvery(every)
    }

    fun withBasis(value: RepeatBasis): RepeatEditor {
        if (value == basis) return this
        val switched = copy(basis = value)
        val pace = paceAfterCompletion
        return when {
            value == RepeatBasis.Completion -> switched.copy(afterFreq = pace.first, afterInterval = pace.second)
            pace == afterFreq to afterInterval -> switched
            else -> switched.withUnit(afterFreq).withEvery(afterInterval)
        }
    }

    fun toggleWorkWeek(): RepeatEditor = copy(weekdays = if (isWorkWeek) setOf(RepeatDays.weekdayCode(anchor)) else WorkWeek)

    fun toggleWeekday(day: String): RepeatEditor = copy(weekdays = shownWeekdays.toggled(day))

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

    fun countedFrom(today: LocalDate): RepeatEditor {
        if (isAfter || endType != EndType.Count) return this
        return try {
            copy(anchor = RepeatDays.parseKey(Recurrence.countStart(rule, RepeatDays.key(anchor), RepeatDays.key(today))))
        } catch (_: IllegalArgumentException) {
            this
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
        validateRepeatRule(rule) == null && if (isAfter) startsBeforeItsEnd else preview(previewFrom).isNotEmpty()

    private val startsBeforeItsEnd: Boolean
        get() = endType != EndType.Until || until == null || (activeSeason?.onOrAfter(anchor) ?: anchor) <= until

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
            if (rule.isAfterCompletion) {
                return rule.season?.onOrAfter(from.toLocalDate())?.atTime(from.toLocalTime()) ?: from
            }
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
