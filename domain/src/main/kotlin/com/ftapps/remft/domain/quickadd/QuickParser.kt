package com.ftapps.remft.domain.quickadd

import com.ftapps.remft.domain.Fold
import com.ftapps.remft.domain.repeat.RepeatSeason
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.MonthDay
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

internal class QuickParser(private val text: String, private val o: QuickParseOptions) {

    private class Word(val raw: String, val start: Int, val end: Int) {
        val norm: String = normWord(raw)
        val bare: String = norm.replace("'", "")
    }

    private enum class DateShape { Exact, Weekday, Weekend, MonthEnd, Relative }

    private class DateHit(val day: LocalDate, val len: Int, val shape: DateShape, val weekdayToday: Boolean = false) {
        val comesWeekly: Boolean get() = shape == DateShape.Weekday || shape == DateShape.Weekend
    }

    private class DateParts(val day: Int, val month: Int, val year: Int?, val len: Int)

    private class DateRange(val season: RepeatSeason?, val start: LocalDate?, val end: LocalDate?) {
        fun fits(rule: QuickRepeatRule): Boolean = rule.takesDateRange || (season == null && start == null)
    }

    private class Cand(
        val kind: QuickTokenKind,
        val len: Int,
        val date: DateHit? = null,
        val hour: Int? = null,
        val minute: Int? = null,
        val rule: QuickRepeatRule? = null,
        val priority: String? = null,
        val range: DateRange? = null,
    )

    private enum class TimeShape { Bare, Colon, AmPm }

    private class TimeForm(val hour: Int, val minute: Int, val len: Int, val shape: TimeShape)

    private class Clock(val hour: Int, val minute: Int, val len: Int, val sure: Boolean, val marked: Boolean)

    private class Placed(val token: QuickToken, val cand: Cand, val at: Int)

    private val words: List<Word> = nonSpace.findAll(text).map { Word(it.value, it.range.first, it.range.last + 1) }.toList()
    private val today: LocalDate = o.now.toLocalDate()

    private fun n(i: Int): String = if (i < words.size) words[i].norm else ""
    private fun b(i: Int): String = if (i < words.size) words[i].bare else ""

    private fun plusDays(d: LocalDate, days: Int): LocalDate = d.plusDays(days.toLong())

    private fun plusMonths(d: LocalDate, months: Int): LocalDate = d.plusMonths(months.toLong())

    private val dow: Int get() = today.dayOfWeek.value
    private val weekStart: Int get() = o.weekStart.value

    private fun weekStartDay(): LocalDate = plusDays(today, -((dow - weekStart + 7) % 7))

    private fun nextWeek(weekday: Int): LocalDate {
        val start = plusDays(weekStartDay(), 7)
        return plusDays(start, (weekday - weekStart + 7) % 7)
    }

    private fun weekday(i: Int, keyworded: Boolean = false): Int? {
        val word = n(i)
        if (word.isEmpty()) return null
        return weekdays[word] ?: if (keyworded) weekdaysKeyworded[word] else null
    }

    private fun plainWeekday(i: Int): Int? = weekday(i, keyworded = true)

    private fun month(i: Int): Int? = months[n(i)]

    private fun dayNum(i: Int): Int? {
        val m = dayNumPattern.matchEntire(n(i)) ?: return null
        val d = m.groupValues[1].toInt()
        return if (d in 1..31) d else null
    }

    private fun year(i: Int): Int? {
        if (!fourDigits.matches(n(i))) return null
        val y = n(i).toInt()
        return if (y in 1970..2199) y else null
    }

    private fun lastDay(year: Int, month: Int): Int = YearMonth.of(year, month).lengthOfMonth()

    private fun resolve(day: Int, month: Int, year: Int?): LocalDate? {
        if (month < 1 || month > 12 || day < 1) return null
        if (year != null) {
            if (day > lastDay(year, month)) return null
            return LocalDate.of(year, month, day)
        }
        var y = today.year
        if (day > lastDay(y, month)) return null
        if (LocalDate.of(y, month, day).isBefore(today)) {
            y += 1
            if (day > lastDay(y, month)) return null
        }
        return LocalDate.of(y, month, day)
    }

    private fun dates(i: Int, keyworded: Boolean = false): List<DateHit> = buildList {
        numericDate(i)?.let { add(it) }
        addAll(namedDates(i))
        addAll(relative(i))
        addAll(weekdayDates(i, keyworded))
    }

    private fun numericDate(i: Int): DateHit? = if (meansNonStop(i)) null else numericParts(i)?.let(::hit)

    private fun meansNonStop(i: Int): Boolean = n(i) == "24/7" && (i == 0 || n(i - 1) !in dueKeywords)

    private fun namedDates(i: Int): List<DateHit> = namedParts(i).mapNotNull(::hit)

    private fun hit(parts: DateParts): DateHit? = resolve(parts.day, parts.month, parts.year)?.let { DateHit(it, parts.len, DateShape.Exact) }

    private fun numericParts(i: Int): DateParts? {
        val word = n(i)
        if (word.isEmpty()) return null
        val iso = isoPattern.matchEntire(word)
        if (iso != null) {
            val g = iso.groupValues
            return DateParts(g[3].toInt(), g[2].toInt(), g[1].toInt(), 1)
        }
        val m = numericPattern.matchEntire(word) ?: return null
        val first = m.groupValues[1]
        val sep = m.groupValues[2]
        val second = m.groupValues[3]
        val yearText = m.groups[4]?.value
        if (yearText != null && !word.contains("$sep$yearText")) return null
        if (yearText == null && first.length < 2 && second.length < 2) return null
        if (yearText == null && n(i + 1) in amountUnits) return null
        val a = first.toInt()
        val c = second.toInt()
        val year = yearText?.let { if (it.length == 2) it.toInt() + 2000 else it.toInt() }
        val monthFirst = when {
            sep == "." -> false
            a > 12 && c <= 12 -> false
            c > 12 && a <= 12 -> true
            else -> o.monthFirstSlash
        }
        return if (monthFirst) DateParts(c, a, year, 1) else DateParts(a, c, year, 1)
    }

    private fun namedParts(i: Int): List<DateParts> = buildList {
        val d = dayNum(i)
        if (d != null) {
            var at = i + 1
            if (n(at) == "of") at += 1
            val month = month(at)
            if (month != null) {
                val year = year(at + 1)
                add(DateParts(d, month, year, at - i + 1 + if (year != null) 1 else 0))
            }
        }
        val month = month(i)
        if (month != null) {
            val day2 = dayNum(i + 1)
            if (day2 != null) {
                val year = year(i + 2)
                add(DateParts(day2, month, year, if (year != null) 3 else 2))
            }
        }
    }

    private fun ranges(i: Int): List<Cand> {
        val open = n(i)
        val lead = if (open == "from" || open == "between") 1 else 0
        for (from in datePartsAt(i + lead)) {
            val joint = i + lead + from.len
            if (!joins(open, joint)) continue
            for (to in datePartsAt(joint + 1)) {
                val end = joint + 1 + to.len
                val yearly = yearlyWords(end)
                val range = rangeOf(from, to, yearly > 0) ?: continue
                return listOf(Cand(QuickTokenKind.Repeat, end + yearly - i, range = range))
            }
        }
        return emptyList()
    }

    private fun joins(open: String, i: Int): Boolean =
        if (open == "between") n(i) == "and" else n(i) in rangeJoints || words.getOrNull(i)?.raw in rangeDashes

    private fun lastDays(i: Int): List<Cand> {
        if (n(i) !in lastDayKeywords) return emptyList()
        return dates(i + 1, keyworded = true).map { hit ->
            Cand(QuickTokenKind.Repeat, 1 + hit.len, date = hit, range = DateRange(null, null, hit.day))
        }
    }

    private fun datePartsAt(i: Int): List<DateParts> = listOfNotNull(numericParts(i)) + namedParts(i)

    private fun yearlyWords(i: Int): Int {
        val at = if (n(i) == "in" || n(i) == "of") i + 1 else i
        return when {
            (n(at) == "every" || n(at) == "each") && n(at + 1) == "year" -> at - i + 2
            n(i) == "yearly" || n(i) == "annually" -> 1
            else -> 0
        }
    }

    private fun rangeOf(from: DateParts, to: DateParts, everyYear: Boolean): DateRange? {
        val first = monthDay(from) ?: return null
        val last = monthDay(to) ?: return null
        if (everyYear || (from.year == null && to.year == null)) return DateRange(RepeatSeason(first, last), null, null)
        val start = first.atYear(from.year ?: if (first <= last) to.year!! else to.year!! - 1)
        val end = last.atYear(to.year ?: if (first <= last) start.year else start.year + 1)
        if (end < start || end < today) return null
        return DateRange(null, start, end)
    }

    private fun monthDay(parts: DateParts): MonthDay? = runCatching { MonthDay.of(parts.month, parts.day) }.getOrNull()

    private fun relative(i: Int): List<DateHit> {
        val out = mutableListOf<DateHit>()
        val w = n(i)
        val w1 = n(i + 1)
        val w2 = n(i + 2)
        fun add(day: LocalDate, len: Int, shape: DateShape = DateShape.Relative) = out.add(DateHit(day, len, shape))

        if (w == "today") add(today, 1)
        if (w == "tomorrow" || w == "tmrw") add(plusDays(today, 1), 1)
        if (w == "day" && w1 == "after" && w2 == "tomorrow") add(plusDays(today, 2), 3, DateShape.Exact)
        if (w == "the" && w1 == "day" && w2 == "after" && n(i + 3) == "tomorrow") add(plusDays(today, 2), 4, DateShape.Exact)

        fun plus(count: Int, unit: String): LocalDate? = when (unit) {
            "day", "days" -> plusDays(today, count)
            "week", "weeks" -> plusDays(today, count * 7)
            "month", "months" -> plusMonths(today, count)
            else -> null
        }
        if (w == "in") {
            val c = count(w1)
            val day = c?.let { plus(it, w2) }
            if (day != null) add(day, 3)
        }
        val count = count(w)
        if (count != null && w2 == "from" && n(i + 3) == "now") {
            val day = plus(count, w1)
            if (day != null) add(day, 4)
        }

        if (w == "next" && w1 == "week") add(nextWeek(weekStart), 2)

        val saturday = plusDays(today, (6 - dow + 7) % 7)
        val at = if (w == "this") i + 1 else i
        if (n(at) == "weekend") add(saturday, at - i + 1, DateShape.Weekend)

        val monthEnd = today.withDayOfMonth(today.lengthOfMonth())
        if (w == "end" && w1 == "of") {
            if (w2 == "month") add(monthEnd, 3, DateShape.MonthEnd)
            if (w2 == "the" && n(i + 3) == "month") add(monthEnd, 4, DateShape.MonthEnd)
        }
        return out
    }

    private fun weekdayDates(i: Int, keyworded: Boolean): List<DateHit> {
        val out = mutableListOf<DateHit>()
        val prefixes = mutableListOf(0 to 0)
        val w = n(i)
        val w1 = n(i + 1)
        if (w == "this" || w == "on") prefixes.add(1 to 0)
        if (w == "next") prefixes.add(1 to 1)
        if (w == "next" && w1 == "week") prefixes.add((if (n(i + 2) == "on") 3 else 2) to 1)
        if (w == "coming") prefixes.add(1 to 2)
        for ((plen, mode) in prefixes) {
            val inNextWeek = if (mode == 0) nextWeekWords(i + plen + 1) else 0
            if (inNextWeek > 0) {
                plainWeekday(i + plen)?.let { out.add(DateHit(nextWeek(it), plen + 1 + inNextWeek, DateShape.Weekday)) }
            }
            val weekday = weekday(i + plen, keyworded = keyworded || plen > 0) ?: continue
            var isToday = false
            val day = when (mode) {
                1 -> nextWeek(weekday)
                2 -> {
                    val delta = (weekday - dow + 7) % 7
                    plusDays(today, if (delta == 0) 7 else delta)
                }
                else -> {
                    val delta = (weekday - dow + 7) % 7
                    isToday = delta == 0
                    plusDays(today, delta)
                }
            }
            out.add(DateHit(day, plen + 1, DateShape.Weekday, weekdayToday = isToday))
        }
        return out
    }

    private fun nextWeekWords(i: Int): Int {
        val at = if (n(i) == "of") i + 1 else i
        return if (n(at) == "next" && n(at + 1) == "week") at - i + 2 else 0
    }

    private fun schedule(i: Int): List<Cand> {
        val out = mutableListOf<Cand>()
        val w = n(i)
        if (w in dueKeywords) {
            val skip = if (n(i + 1) == "by" || n(i + 1) == "on") 2 else 1
            for (hit in dates(i + skip, keyworded = true)) out.add(Cand(QuickTokenKind.Due, skip + hit.len, date = hit))
        }
        if (w == "for") {
            for (hit in dates(i + 1, keyworded = true)) out.add(Cand(QuickTokenKind.Due, 1 + hit.len, date = hit))
        }
        if (w == "on") {
            val hits = listOfNotNull(numericDate(i + 1)) + namedDates(i + 1)
            for (hit in hits) out.add(Cand(QuickTokenKind.Due, 1 + hit.len, date = hit))
        }
        for (hit in dates(i)) out.add(Cand(QuickTokenKind.Due, hit.len, date = hit))
        return out
    }

    private fun timeForm(i: Int): TimeForm? {
        val word = n(i)
        if (word.isEmpty()) return null
        val ampm = ampmPattern.matchEntire(word)
        if (ampm != null) {
            return ampm(ampm.groupValues[1], ampm.groups[2]?.value, ampm.groupValues[3], 1)
        }
        val m = clockPattern.matchEntire(word) ?: return null
        if (markerPattern.matches(n(i + 1))) return ampm(m.groupValues[1], m.groups[3]?.value, n(i + 1), 2)
        val hour = m.groupValues[1].toInt()
        val minute = m.groups[3]?.value?.toInt() ?: 0
        if (hour > 23 || minute > 59) return null
        val shape = if (m.groups[2]?.value == ":") TimeShape.Colon else TimeShape.Bare
        return TimeForm(hour, minute, 1, shape)
    }

    private fun ampm(h: String, mm: String?, marker: String, len: Int): TimeForm? {
        var hour = h.toInt()
        val minute = mm?.toInt() ?: 0
        if (hour < 1 || hour > 12 || minute > 59) return null
        val pm = marker.startsWith("p")
        if (hour == 12) hour = 0
        if (pm) hour += 12
        return TimeForm(hour, minute, len, TimeShape.AmPm)
    }

    private fun period(i: Int): Pair<String, Int>? {
        if (n(i) == "in" && n(i + 1) == "the") {
            val p = n(i + 2)
            if (p == "morning" || p == "afternoon" || p == "evening") return p to 3
        }
        if (n(i) == "at" && n(i + 1) == "night") return "night" to 2
        return null
    }

    private fun clock(i: Int): Clock? {
        when (n(i)) {
            "noon", "midday" -> return Clock(12, 0, 1, sure = true, marked = true)
            "midnight" -> return Clock(0, 0, 1, sure = true, marked = true)
        }
        val form = timeForm(i) ?: return null
        if (form.shape == TimeShape.AmPm) return Clock(form.hour, form.minute, form.len, sure = true, marked = true)
        val oclock = if (b(i + form.len) == "oclock") 1 else 0
        val len = form.len + oclock
        val (name, periodLen) = period(i + len) ?: ("" to 0)
        val hour = when (name) {
            "morning" -> if (form.hour == 12) 0 else form.hour.takeIf { it < 12 }
            "afternoon", "evening" -> if (form.hour < 12) form.hour + 12 else form.hour
            "night" -> if (form.hour == 12) 0 else if (form.hour in 6..11) form.hour + 12 else form.hour
            else -> null
        }
        if (hour != null) return Clock(hour, form.minute, len + periodLen, sure = true, marked = true)
        return Clock(form.hour, form.minute, len, sure = oclock == 1 || form.shape == TimeShape.Colon, marked = false)
    }

    private fun times(i: Int): List<Cand> {
        val lead = if (n(i) == "at") 1 else 0
        val single = clock(i + lead)?.takeIf { lead == 1 || it.sure }
        return listOfNotNull(
            single?.let { Cand(QuickTokenKind.Time, lead + it.len, hour = it.hour, minute = it.minute) },
            timeRange(i),
        )
    }

    private fun timeRange(i: Int): Cand? {
        val open = n(i)
        val named = open == "from" || open == "between"
        val lead = if (named || open == "at") 1 else 0
        val from = clock(i + lead) ?: return null
        val joint = i + lead + from.len
        if (!joins(open, joint)) return null
        val to = clock(joint + 1) ?: return null
        if (!from.sure && (lead == 0 || !to.sure)) return null
        if (!to.sure && (!named || dates(joint + 1).isNotEmpty())) return null
        return Cand(QuickTokenKind.Time, joint + 1 + to.len - i, hour = startHour(from, to), minute = from.minute)
    }

    private fun startHour(from: Clock, to: Clock): Int {
        if (from.marked || !to.marked || from.hour !in 1..12) return from.hour
        val sameHalf = from.hour % 12 + if (to.hour >= 12) 12 else 0
        val startsFirst = sameHalf * 60 + from.minute < to.hour * 60 + to.minute
        return if (startsFirst) sameHalf else (sameHalf + 12) % 24
    }

    private fun repeats(i: Int): List<Cand> {
        val out = mutableListOf<Cand>()
        fun add(rule: QuickRepeatRule, len: Int) {
            if (QuickRepeatDays.isValid(rule)) out.add(Cand(QuickTokenKind.Repeat, len, rule = rule))
        }
        fun rule(freq: QuickRepeatFreq, interval: Int = 1, byMonthDay: List<Int> = emptyList()) =
            QuickRepeatRule(freq = freq, interval = interval, byMonthDay = byMonthDay)
        fun days(list: List<Int>) = QuickRepeatRule(
            freq = QuickRepeatFreq.Weekly,
            byWeekday = list.map { QuickWeekdayPick(QuickRepeatRule.weekdayCodes[it - 1]) },
        )
        val weekdaysRule = days(listOf(1, 2, 3, 4, 5))
        val weekendRule = days(listOf(6, 7))

        val w = n(i)
        val w1 = n(i + 1)
        val w2 = n(i + 2)

        fun unit(s: String): QuickRepeatFreq? = when (s) {
            "day", "days" -> QuickRepeatFreq.Daily
            "week", "weeks" -> QuickRepeatFreq.Weekly
            "month", "months" -> QuickRepeatFreq.Monthly
            "year", "years" -> QuickRepeatFreq.Yearly
            else -> null
        }

        fun weekdayList(at: Int): Pair<List<Int>, Int>? {
            val first = plainWeekday(at) ?: return null
            val picked = mutableListOf(first)
            var end = at + 1
            while (true) {
                var next = end
                if (n(next) == "and" || n(next) == "&") next += 1
                val day = plainWeekday(next) ?: break
                if (day !in picked) picked.add(day)
                end = next + 1
            }
            picked.sort()
            return picked to (end - at)
        }

        fun everyMonths(interval: Int, len: Int) {
            add(rule(QuickRepeatFreq.Monthly, interval), len)
            if (n(i + len) == "on" && n(i + len + 1) == "the") {
                val d = dayNum(i + len + 2)
                if (d != null) add(rule(QuickRepeatFreq.Monthly, interval, listOf(d)), len + 3)
            }
        }

        if (w == "quarterly") everyMonths(3, 1)
        if (w == "half-yearly" || w == "halfyearly" || w == "semiannually" || w == "semi-annually") everyMonths(6, 1)
        if (w == "half" && w1 == "yearly") everyMonths(6, 2)
        if (w == "twice" && w1 == "a" && w2 == "year") everyMonths(6, 3)
        if (w == "daily" || w == "everyday") add(rule(QuickRepeatFreq.Daily), 1)
        if (w == "weekly") add(rule(QuickRepeatFreq.Weekly), 1)
        if (w == "yearly" || w == "annually") add(rule(QuickRepeatFreq.Yearly), 1)
        if (w == "monthly") {
            add(rule(QuickRepeatFreq.Monthly), 1)
            if (w1 == "on" && w2 == "the") {
                val d = dayNum(i + 3)
                if (d != null) add(rule(QuickRepeatFreq.Monthly, byMonthDay = listOf(d)), 4)
            }
        }
        if (w == "once" && w1 == "a") {
            val f = unit(w2)
            if (f != null && f != QuickRepeatFreq.Daily && !w2.endsWith("s")) add(rule(f), 3)
        }
        if (w == "every") {
            val f1 = unit(w1)
            if (f1 != null && !w1.endsWith("s")) {
                add(rule(f1), 2)
                if (f1 == QuickRepeatFreq.Monthly && w2 == "on" && n(i + 3) == "the") {
                    val d = dayNum(i + 4)
                    if (d != null) add(rule(QuickRepeatFreq.Monthly, byMonthDay = listOf(d)), 5)
                }
            }
            val c = if (w1 == "other") 2 else count(w1)
            val f2 = unit(w2)
            if (c != null && f2 != null && w1 != "a") add(rule(f2, c), 3)
            if (w1 == "quarter") everyMonths(3, 2)
            if (w1 == "half" && w2 == "year") everyMonths(6, 3)
            if (c != null && f2 == QuickRepeatFreq.Monthly && w1 != "a" && n(i + 3) == "on" && n(i + 4) == "the") {
                val d = dayNum(i + 5)
                if (d != null) add(rule(QuickRepeatFreq.Monthly, c, listOf(d)), 6)
            }
            if (w1 == "weekday") add(weekdaysRule, 2)
            if (w1 == "weekend") add(weekendRule, 2)
            val nth = if (ordinalDayPattern.matches(w1)) dayNum(i + 1) else null
            if (nth != null) {
                var len = 2
                if (w2 == "of" && n(i + 3) == "the" && n(i + 4) == "month") len = 5
                if (w2 == "of" && n(i + 3) == "month") len = 4
                add(rule(QuickRepeatFreq.Monthly, byMonthDay = listOf(nth)), len)
            }
            if (w1 == "last" && w2 == "day" && n(i + 3) == "of" && n(i + 4) == "the" && n(i + 5) == "month") {
                add(rule(QuickRepeatFreq.Monthly, byMonthDay = listOf(-1)), 6)
            }
            val list = weekdayList(i + 1)
            if (list != null) add(days(list.first), 1 + list.second)
        }
        run {
            val at = if (w == "on") i + 1 else i
            val word = n(at)
            val len = at - i + 1
            if (word == "weekdays") add(weekdaysRule, len)
            if (word == "weekends") add(weekendRule, len)
            if (word.endsWith("days")) {
                val day = weekdays[word.dropLast(1)]
                if (day != null) add(days(listOf(day)), len)
            }
        }
        return out
    }

    private fun marks(i: Int): List<Cand> {
        val priority = priorityWords[n(i)] ?: return emptyList()
        return listOf(Cand(QuickTokenKind.Priority, 1, priority = priority))
    }

    private class Scan(val consumed: Array<QuickTokenKind?>, val placed: List<Placed>) {
        val range: Placed? = placed.firstOrNull { it.cand.range != null }
        val rangeFits: Boolean
            get() {
                val dates = range?.cand?.range ?: return true
                return placed.any { it.cand.rule?.let(dates::fits) == true }
            }
    }

    private fun scan(rangesAt: (Int) -> List<Cand>): Scan {
        val consumed = arrayOfNulls<QuickTokenKind>(words.size)
        val placed = mutableListOf<Placed>()
        val filled = mutableSetOf<QuickTokenKind>()
        var ranged = false

        fun keyOf(kind: QuickTokenKind, from: Int, len: Int): String {
            val src = unifyApostrophes(text.substring(words[from].start, words[from + len - 1].end))
            return "${kind.id}:${Fold.searchText(src)}"
        }

        var i = 0
        while (i < words.size) {
            val open = (repeats(i) + schedule(i) + times(i) + marks(i)).filter { it.kind !in filled }
            val spans: List<Cand> = if (ranged) emptyList() else rangesAt(i)
            val cands = (spans + open)
                .filter { i + it.len <= words.size && it.kind in o.kinds }
            if (cands.isEmpty()) {
                i += 1
                continue
            }
            var best = cands.first()
            for (c in cands) if (c.len > best.len) best = c
            val key = keyOf(best.kind, i, best.len)
            if (key in o.ignored) {
                i += best.len
                continue
            }
            val start = words[i].start
            val end = words[i + best.len - 1].end
            placed.add(Placed(QuickToken(best.kind, start, end, key, text.substring(start, end)), best, i))
            for (k in i until i + best.len) consumed[k] = best.kind
            if (best.range != null) ranged = true else filled.add(best.kind)
            i += best.len
        }
        return Scan(consumed, placed)
    }

    private fun withLeadWords(scan: Scan): Scan {
        val consumed = scan.consumed.copyOf()
        val placed = scan.placed.toMutableList()
        for (index in placed.indices.reversed()) {
            val old = placed[index]
            val at = leadStart(old, consumed)
            if (at == old.at) continue
            for (k in at until old.at) consumed[k] = old.cand.kind
            val start = words[at].start
            placed[index] = Placed(old.token.copy(start = start, text = text.substring(start, old.token.end)), old.cand, at)
        }
        return Scan(consumed, placed)
    }

    private fun leadStart(placed: Placed, consumed: Array<QuickTokenKind?>): Int {
        val cand = placed.cand
        if (cand.kind != QuickTokenKind.Due && cand.kind != QuickTokenKind.Time) return placed.at
        fun word(i: Int): String = if (i >= 0 && consumed[i] == null && words[i].raw.last().isLetter()) n(i) else ""

        var at = placed.at
        if (n(at) in leadWords) return if (word(at - 1) in deadlineWords) at - 1 else at

        val next = at + cand.len
        val closes = next == words.size || consumed[next] != null || !words[next - 1].raw.last().isLetterOrDigit()
        val article = cand.date != null && word(at - 1) == "the"
        if (article) at -= 1
        val lead = word(at - 1)
        val counted = lead == "from" && word(at - 2) in countedUnits
        val led = (lead in leadsOf(cand, article) && !counted) || (lead == "for" && (closes || at == 1))
        if (led) at -= 1
        if (word(at - 1) in deadlineWords) at -= 1
        val opens = at == 0 && at < placed.at - 1
        return if (article && !closes && !opens && lead !in firmLeads) placed.at else at
    }

    private fun leadsOf(cand: Cand, article: Boolean): Set<String> = when (cand.date?.shape) {
        null, DateShape.Relative -> timeLeads
        DateShape.Exact, DateShape.Weekday -> timeLeads + "on"
        DateShape.Weekend -> timeLeads + if (article) setOf("on", "at", "over") else setOf("on", "at")
        DateShape.MonthEnd -> timeLeads + "at"
    }

    private fun movedEnd(end: DateHit?, first: LocalDate): LocalDate =
        if (end != null && end.comesWeekly) first.with(TemporalAdjusters.nextOrSame(end.day.dayOfWeek)) else first

    fun run(): QuickParse {
        val best = scan { ranges(it) + lastDays(it) }.takeIf { it.rangeFits }
            ?: scan(::lastDays).takeIf { it.rangeFits }
            ?: scan { emptyList() }
        val scan = withLeadWords(best)
        val consumed = scan.consumed
        val placed = scan.placed.filter { it.cand.range == null }
        val range = scan.range?.cand?.range

        fun candOf(kind: QuickTokenKind): Cand? = placed.firstOrNull { it.token.kind == kind }?.cand
        fun tokenOf(kind: QuickTokenKind): QuickToken? = placed.firstOrNull { it.token.kind == kind }?.token

        val dueCand = candOf(QuickTokenKind.Due)
        val timeCand = candOf(QuickTokenKind.Time)
        val repeatCand = candOf(QuickTokenKind.Repeat)

        fun at(day: LocalDate): LocalDateTime {
            val hour = timeCand?.hour ?: o.defaultTime?.hour ?: return QuickDefaultTime.on(day, o.now, o.zone)
            val minute = timeCand?.minute ?: o.defaultTime?.minute ?: 0
            return day.atTime(hour, minute)
        }

        fun dayOf(hit: DateHit): LocalDate =
            if (timeCand != null && hit.weekdayToday && !at(hit.day).isAfter(o.now)) plusDays(hit.day, 7) else hit.day

        var dueAt: LocalDateTime? = null
        var repeat: QuickRepeatRule? = null
        val rule = repeatCand?.rule?.let { base ->
            val end = scan.range?.cand?.date?.let(::dayOf) ?: range?.end
            base.copy(season = range?.season, end = if (end == null) base.end else QuickRepeatEnd.Until(end.toString()))
        }
        if (rule != null) {
            val anchor = dueCand?.date?.day ?: listOfNotNull(range?.start, today).max()
            val lateDayOnly = timeCand == null && o.defaultTime == null && QuickDefaultTime.pastMidnight(o.now, o.zone)
            fun ahead(day: LocalDate): Boolean = when {
                timeCand != null -> at(day).isAfter(o.now)
                lateDayOnly -> day.isAfter(today)
                else -> !day.isBefore(today)
            }
            fun firstAhead(within: QuickRepeatRule): LocalDate? = QuickRepeatDays.firstDays(within, anchor, 3).firstOrNull(::ahead)

            var kept: QuickRepeatRule = rule
            var first = firstAhead(rule)
            if (first == null && rule.end is QuickRepeatEnd.Until) {
                first = firstAhead(rule.copy(end = QuickRepeatEnd.Never))
                if (first != null) kept = rule.copy(end = QuickRepeatEnd.Until(movedEnd(scan.range?.cand?.date, first).toString()))
            }
            val start = first ?: anchor
            dueAt = at(start)
            repeat = keepMonthDay(kept, anchor, start)
        } else if (dueCand != null) {
            dueAt = at(dayOf(dueCand.date!!))
        } else if (timeCand != null) {
            var value = at(o.selectedDay ?: today)
            if (o.selectedDay == null && !value.isAfter(o.now)) value = at(plusDays(today, 1))
            dueAt = value
        }

        val chips = mutableListOf<QuickChip>()
        val timeToken = tokenOf(QuickTokenKind.Time)
        val dueToken = tokenOf(QuickTokenKind.Due)
        val repeatToken = tokenOf(QuickTokenKind.Repeat)
        if (dueToken != null) {
            chips.add(QuickChip(QuickTokenKind.Due, listOfNotNull(dueToken, timeToken)))
        } else if (timeToken != null && repeatToken == null) {
            chips.add(QuickChip(QuickTokenKind.Due, listOf(timeToken)))
        }
        for (p in placed) {
            when (p.token.kind) {
                QuickTokenKind.Due, QuickTokenKind.Time -> Unit
                QuickTokenKind.Repeat -> chips.add(
                    QuickChip(
                        QuickTokenKind.Repeat,
                        listOfNotNull(p.token, scan.range?.token, if (dueToken == null) timeToken else null),
                    ),
                )
                else -> chips.add(QuickChip(p.token.kind, listOf(p.token)))
            }
        }

        var title = words.indices.filter { consumed[it] == null }.joinToString(" ") { words[it].raw }
        title = title.replaceFirst(titleLead, "").replaceFirst(titleTrail, "")
        if (title.isEmpty()) title = text.replace(edgeSpace, "").replace(spaceRun, " ")

        return QuickParse(
            title = title,
            tokens = scan.placed.map { it.token },
            chips = chips,
            dueAt = dueAt,
            dueHasTime = dueAt != null && timeCand != null,
            repeat = repeat,
            priority = candOf(QuickTokenKind.Priority)?.priority,
        )
    }

    private fun keepMonthDay(rule: QuickRepeatRule, start: LocalDate, first: LocalDate): QuickRepeatRule {
        val followsStart = (rule.freq == QuickRepeatFreq.Monthly || rule.freq == QuickRepeatFreq.Yearly) &&
            rule.byMonthDay.isEmpty() && rule.byWeekday.isEmpty()
        return if (followsStart && first.dayOfMonth != start.dayOfMonth) rule.copy(byMonthDay = listOf(start.dayOfMonth)) else rule
    }

    companion object {
        private const val SPACE = "\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF"
        private val nonSpace = Regex("[^$SPACE]+")
        private val spaceRun = Regex("[$SPACE]+")
        private val edgeSpace = Regex("^[$SPACE]+|[$SPACE]+$")
        private val titleLead = Regex("^[$SPACE,;:\\-–—]+")
        private val titleTrail = Regex("[$SPACE,;:\\-–—]+$")
        private val apostrophes = Regex("[’ʼ`´‘]")
        private val trailingPunct = Regex("[,;.!?:)\\]]+$")
        private val leadingPunct = Regex("^[(\\[]+")
        private val bangWord = Regex("^![A-Za-z0-9_]+$")
        private val countPattern = Regex("^\\d{1,3}$")
        private val dayNumPattern = Regex("^(\\d{1,2})(?:st|nd|rd|th)?$")
        private val ordinalDayPattern = Regex("^\\d{1,2}(st|nd|rd|th)$")
        private val fourDigits = Regex("^\\d{4}$")
        private val isoPattern = Regex("^(\\d{4})-(\\d{1,2})-(\\d{1,2})$")
        private val numericPattern = Regex("^(\\d{1,2})([./])(\\d{1,2})(?:[./](\\d{4}|\\d{2}))?$")
        private val ampmPattern = Regex("^(\\d{1,2})(?:[:.](\\d{2}))?(am|pm|a\\.m|p\\.m)$")
        private val clockPattern = Regex("^(\\d{1,2})(?:([:.])(\\d{2}))?$")
        private val markerPattern = Regex("^(am|pm|a\\.m|p\\.m)$")

        private fun unifyApostrophes(s: String): String = s.replace(apostrophes, "'")

        private fun normWord(raw: String): String {
            var s = Fold.searchText(unifyApostrophes(raw))
            s = s.replaceFirst(leadingPunct, "")
            if (!bangWord.matches(s)) s = s.replaceFirst(trailingPunct, "")
            return s
        }

        private val numberWords = mapOf(
            "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
            "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "a" to 1,
        )

        private fun count(norm: String): Int? {
            if (countPattern.matches(norm)) {
                val n = norm.toInt()
                return if (n >= 1) n else null
            }
            return numberWords[norm]
        }

        private val weekdays = mapOf(
            "monday" to 1, "mon" to 1,
            "tuesday" to 2, "tue" to 2, "tues" to 2,
            "wednesday" to 3, "wed" to 3,
            "thursday" to 4, "thu" to 4, "thur" to 4, "thurs" to 4,
            "friday" to 5, "fri" to 5,
            "saturday" to 6,
            "sunday" to 7,
        )

        private val weekdaysKeyworded = mapOf("sat" to 6, "sun" to 7)

        private val months = mapOf(
            "january" to 1, "jan" to 1, "february" to 2, "feb" to 2, "march" to 3, "mar" to 3,
            "april" to 4, "apr" to 4, "may" to 5, "june" to 6, "jun" to 6, "july" to 7, "jul" to 7,
            "august" to 8, "aug" to 8, "september" to 9, "sep" to 9, "sept" to 9,
            "october" to 10, "oct" to 10, "november" to 11, "nov" to 11, "december" to 12, "dec" to 12,
        )

        private val rangeJoints = setOf("to", "till", "until", "through")
        private val rangeDashes = setOf("-", "–", "—")

        private val lastDayKeywords = setOf("until", "till")
        private val deadlineWords = setOf("due", "deadline")
        private val dueKeywords = deadlineWords + "by" + lastDayKeywords
        private val firmLeads = lastDayKeywords + "by"
        private val timeLeads = firmLeads + "from"
        private val leadWords = timeLeads + deadlineWords + setOf("at", "on", "for", "between")
        private val countedUnits = setOf("minute", "minutes", "hour", "hours", "day", "days", "week", "weeks", "month", "months")

        private val amountUnits = setOf(
            "%", "percent", "kg", "kgs", "kilo", "kilos", "g", "gm", "gms", "gram", "grams", "mg", "lb", "lbs", "oz",
            "l", "ltr", "litre", "litres", "liter", "liters", "ml",
            "km", "kms", "m", "cm", "mm", "mile", "miles", "inch", "inches", "ft", "feet",
            "h", "hr", "hrs", "hour", "hours", "min", "mins", "minutes",
            "lakh", "lakhs", "crore", "crores",
        )

        private val priorityWords = mapOf(
            "p1" to "high", "p2" to "medium", "p3" to "low", "p4" to "none",
            "!1" to "high", "!2" to "medium", "!3" to "low", "!4" to "none",
            "!urgent" to "urgent", "!high" to "high", "!medium" to "medium", "!low" to "low",
        )
    }
}
