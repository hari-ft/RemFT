package com.ftapps.remft.domain.repeat

import java.time.LocalDate
import java.time.YearMonth

object Recurrence {
    private const val IterationGuard = 20000
    private const val SeasonGuard = 400
    private const val DaysInLongestYear = 366

    data class SeasonRun(val first: String, val last: String, val count: Int)

    private class Period(val start: LocalDate, val days: () -> List<LocalDate>)

    fun expand(
        rule: RepeatRule,
        anchor: String,
        from: String? = null,
        to: String? = null,
        max: Int = MaxOccurrences,
    ): List<String> {
        validateRepeatRule(rule)?.let { throw IllegalArgumentException(it) }
        val anchorDay = RepeatDays.parse(anchor) ?: throw IllegalArgumentException("anchor must be a YYYY-MM-DD date")
        val fromDay = if (from == null) anchorDay else RepeatDays.parse(from)
            ?: throw IllegalArgumentException("from must be a YYYY-MM-DD date")
        val toDay = if (to == null) null else RepeatDays.parse(to)
            ?: throw IllegalArgumentException("to must be a YYYY-MM-DD date")
        val end = rule.end
        val untilDay = if (end is RepeatEnd.Until) RepeatDays.parse(end.until) else null
        val limit = if (end is RepeatEnd.Count) end.count else null

        if (rule.isAfterCompletion) {
            if (untilDay != null && anchorDay > untilDay) return emptyList()
            if (anchorDay < fromDay) return emptyList()
            if (toDay != null && anchorDay > toDay) return emptyList()
            return if (max > 0) listOf(RepeatDays.key(anchorDay)) else emptyList()
        }

        val out = mutableListOf<String>()
        var emitted = 0
        var last: LocalDate? = null
        for (period in periods(rule, anchorDay)) {
            if (toDay != null && period.start > toDay) return out
            for (candidate in period.days()) {
                if (candidate < anchorDay) continue
                if (last != null && candidate <= last) continue
                last = candidate
                if (untilDay != null && candidate > untilDay) return out
                if (limit != null && emitted >= limit) return out
                emitted += 1
                if (toDay != null && candidate > toDay) continue
                if (candidate < fromDay) continue
                out.add(RepeatDays.key(candidate))
                if (out.size >= max) return out
            }
        }
        return out
    }

    fun seasonRuns(rule: RepeatRule, anchor: String, from: String? = null, max: Int = 2): List<SeasonRun> {
        val season = rule.season ?: return emptyList()
        return expand(rule, anchor = anchor, from = from, max = (max + 1) * DaysInLongestYear)
            .groupBy { season.startYearOf(RepeatDays.parseKey(it)) }
            .values
            .take(max)
            .map { SeasonRun(it.first(), it.last(), it.size) }
    }

    fun nextAfterCompletion(rule: RepeatRule, completedDay: String, emitted: Int = 1): String? {
        validateRepeatRule(rule)?.let { throw IllegalArgumentException(it) }
        require(rule.isAfterCompletion) { "nextAfterCompletion needs basis=completion" }
        val from = RepeatDays.parse(completedDay) ?: throw IllegalArgumentException("completedDay must be a YYYY-MM-DD date")
        val end = rule.end
        if (end is RepeatEnd.Count && emitted >= end.count) return null
        val counted = when (rule.freq) {
            RepeatFreq.Daily -> from.plusDays(rule.interval.toLong())
            RepeatFreq.Weekly -> from.plusDays(rule.interval * 7L)
            RepeatFreq.Monthly, RepeatFreq.Yearly -> monthShift(from, rule.interval)
        }
        val next = rule.season?.onOrAfter(counted) ?: counted
        val until = if (end is RepeatEnd.Until) RepeatDays.parse(end.until) else null
        if (until != null && next > until) return null
        return RepeatDays.key(next)
    }

    fun evenMonths(start: Int, step: Int): List<Int> =
        (0 until 12 / step).map { k -> (start - 1 + k * step) % 12 + 1 }.sorted()

    fun monthStep(rule: RepeatRule): Int? {
        if (rule.freq != RepeatFreq.Monthly || rule.isAfterCompletion) return null
        if (rule.byMonth.isEmpty()) return if (rule.interval == 3 || rule.interval == 6) rule.interval else null
        if (rule.interval != 1) return null
        val months = rule.byMonth.toSortedSet().toList()
        for (step in listOf(3, 6)) {
            if (months.size == 12 / step && evenMonths(months.first(), step) == months) return step
        }
        return null
    }

    fun cycleMonths(rule: RepeatRule, anchorMonth: Int?): List<Int>? {
        if (rule.freq != RepeatFreq.Monthly || rule.isAfterCompletion) return null
        if (rule.byMonth.isNotEmpty()) return rule.byMonth.toSortedSet().toList()
        val n = rule.interval
        if (anchorMonth == null || n <= 1 || n >= 12 || 12 % n != 0) return null
        return evenMonths(anchorMonth, n)
    }

    fun countStart(rule: RepeatRule, anchor: String, today: String): String {
        if (rule.end !is RepeatEnd.Count || rule.isAfterCompletion || today <= anchor) return anchor
        return expand(rule.copy(end = RepeatEnd.Never), anchor = anchor, from = today, max = 1).firstOrNull() ?: anchor
    }

    fun plans(rule: RepeatRule, anchor: String, day: String): Boolean =
        day >= anchor && expand(rule.copy(end = RepeatEnd.Never), anchor = anchor, from = day, to = day, max = 1).isNotEmpty()

    private fun monthShift(from: LocalDate, months: Int): LocalDate {
        val index = from.year * 12 + (from.monthValue - 1) + months
        val year = index / 12
        val month = index % 12 + 1
        val last = RepeatDays.lastDayOfMonth(year, month)
        return LocalDate.of(year, month, minOf(from.dayOfMonth, last))
    }

    private fun startOfWeek(day: LocalDate): LocalDate = day.minusDays(RepeatDays.weekdayIndex(day).toLong())

    private fun daysInMonthFor(rule: RepeatRule, year: Int, month: Int, anchor: LocalDate): List<Int> {
        val last = RepeatDays.lastDayOfMonth(year, month)
        val hasMonthDays = rule.byMonthDay.isNotEmpty()
        val hasWeekdays = rule.byWeekday.isNotEmpty()
        if (!hasMonthDays && !hasWeekdays) return listOf(minOf(anchor.dayOfMonth, last))

        val monthDays: Set<Int>? = if (hasMonthDays) {
            val set = linkedSetOf<Int>()
            for (value in rule.byMonthDay) {
                val day = if (value < 0) last + 1 + value else minOf(value, last)
                if (day in 1..last) set.add(day)
            }
            set
        } else {
            null
        }

        val weekdayDays: Set<Int>? = if (hasWeekdays) {
            val set = linkedSetOf<Int>()
            for (pick in rule.byWeekday) {
                val target = RepeatWeekdays.indexOf(pick.day)
                val matches = (1..last).filter { RepeatDays.weekdayIndex(LocalDate.of(year, month, it)) == target }
                when (val ordinal = pick.ordinal) {
                    null -> set.addAll(matches)
                    -1 -> matches.lastOrNull()?.let(set::add)
                    else -> if (matches.size >= ordinal) set.add(matches[ordinal - 1])
                }
            }
            set
        } else {
            null
        }

        val result = if (monthDays != null && weekdayDays != null) {
            monthDays.filter { it in weekdayDays }
        } else {
            (monthDays ?: weekdayDays!!).toList()
        }
        return result.sorted()
    }

    private fun periods(rule: RepeatRule, anchor: LocalDate): Sequence<Period> {
        val season = rule.season
        if (season != null) return seasonPeriods(rule, season, anchor)
        return (0 until IterationGuard).asSequence().map { step ->
            Period(periodStart(rule, anchor, step)) { candidates(rule, anchor, step).sorted() }
        }
    }

    private fun seasonPeriods(rule: RepeatRule, season: RepeatSeason, anchor: LocalDate): Sequence<Period> =
        (0 until SeasonGuard).asSequence()
            .map { anchor.year - 1 + it }
            .filter { season.endOfSeasonStartedIn(it) >= anchor }
            .map { year ->
                val start = maxOf(season.startIn(year), anchor)
                Period(start) { seasonDays(rule, anchor, start, season.endOfSeasonStartedIn(year)) }
            }

    private fun seasonDays(rule: RepeatRule, anchor: LocalDate, start: LocalDate, end: LocalDate): List<LocalDate> {
        val days = when (rule.freq) {
            RepeatFreq.Daily -> generateSequence(start) { it.plusDays(rule.interval.toLong()) }.takeWhile { it <= end }
            RepeatFreq.Weekly -> {
                val targets = weekdayTargets(rule, anchor)
                generateSequence(startOfWeek(start)) { it.plusDays(rule.interval * 7L) }
                    .takeWhile { it <= end }
                    .flatMap { week -> targets.asSequence().map { week.plusDays(it.toLong()) } }
            }
            RepeatFreq.Monthly ->
                generateSequence(YearMonth.from(start)) { it.plusMonths(rule.interval.toLong()) }
                    .takeWhile { it <= YearMonth.from(end) }
                    .filter { rule.byMonth.isEmpty() || it.monthValue in rule.byMonth }
                    .flatMap { daysOf(rule, it, anchor) }
            RepeatFreq.Yearly ->
                (start.year..end.year).asSequence()
                    .filter { (it - anchor.year) % rule.interval == 0 }
                    .flatMap { year -> yearlyMonths(rule, anchor).asSequence().map { YearMonth.of(year, it) } }
                    .flatMap { daysOf(rule, it, anchor) }
        }
        return days.filter { it in start..end }.toList()
    }

    private fun daysOf(rule: RepeatRule, month: YearMonth, anchor: LocalDate): Sequence<LocalDate> =
        daysInMonthFor(rule, month.year, month.monthValue, anchor).asSequence().map(month::atDay)

    private fun yearlyMonths(rule: RepeatRule, anchor: LocalDate): List<Int> =
        if (rule.byMonth.isNotEmpty()) rule.byMonth.toSortedSet().toList() else listOf(anchor.monthValue)

    private fun weekdayTargets(rule: RepeatRule, anchor: LocalDate): List<Int> =
        if (rule.byWeekday.isNotEmpty()) {
            rule.byWeekday.map { RepeatWeekdays.indexOf(it.day) }.distinct().sorted()
        } else {
            listOf(RepeatDays.weekdayIndex(anchor))
        }

    private fun candidates(rule: RepeatRule, anchor: LocalDate, step: Int): List<LocalDate> = when (rule.freq) {
        RepeatFreq.Daily -> listOf(anchor.plusDays(step.toLong() * rule.interval))
        RepeatFreq.Weekly -> {
            val weekStart = startOfWeek(anchor).plusDays(step.toLong() * rule.interval * 7)
            weekdayTargets(rule, anchor).map { weekStart.plusDays(it.toLong()) }
        }
        RepeatFreq.Monthly -> {
            val index = anchor.year * 12 + (anchor.monthValue - 1) + step * rule.interval
            val year = index / 12
            val month = index % 12 + 1
            if (rule.byMonth.isNotEmpty() && month !in rule.byMonth) {
                emptyList()
            } else {
                daysInMonthFor(rule, year, month, anchor).map { LocalDate.of(year, month, it) }
            }
        }
        RepeatFreq.Yearly -> {
            val year = anchor.year + step * rule.interval
            yearlyMonths(rule, anchor).flatMap { month -> daysInMonthFor(rule, year, month, anchor).map { LocalDate.of(year, month, it) } }
        }
    }

    private fun periodStart(rule: RepeatRule, anchor: LocalDate, step: Int): LocalDate = when (rule.freq) {
        RepeatFreq.Daily -> anchor.plusDays(step.toLong() * rule.interval)
        RepeatFreq.Weekly -> startOfWeek(anchor).plusDays(step.toLong() * rule.interval * 7)
        RepeatFreq.Monthly -> {
            val index = anchor.year * 12 + (anchor.monthValue - 1) + step * rule.interval
            LocalDate.of(index / 12, index % 12 + 1, 1)
        }
        RepeatFreq.Yearly -> LocalDate.of(anchor.year + step * rule.interval, 1, 1)
    }
}
