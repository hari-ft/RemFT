package com.ftapps.remft.ui.repeat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.setValue
import com.ftapps.remft.domain.repeat.EndType
import com.ftapps.remft.domain.repeat.MonthMode
import com.ftapps.remft.domain.repeat.RepeatBasis
import com.ftapps.remft.domain.repeat.RepeatEditor
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.repeat.RepeatSeason
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay

class RepeatForm(editor: RepeatEditor, time: LocalTime, remindBefore: Int?) {
    var editor by mutableStateOf(editor)
    var time by mutableStateOf(time)
    var remindBefore by mutableStateOf(remindBefore)

    companion object {
        fun open(timing: RepeatTiming, initial: RepeatRule?, now: LocalDateTime): RepeatForm = RepeatForm(
            editor = RepeatEditor.open(timing.startAt(timing.time, now).toLocalDate(), initial),
            time = timing.time,
            remindBefore = timing.remindMinutesBefore,
        )

        val Saver: Saver<RepeatForm, Any> = mapSaver(
            save = { form -> saved(form.editor) + mapOf("time" to form.time.toString(), "remindBefore" to form.remindBefore) },
            restore = { RepeatForm(editor(it), LocalTime.parse(it.text("time")), it["remindBefore"] as Int?) },
        )

        private fun saved(editor: RepeatEditor): Map<String, Any?> = mapOf(
            "anchor" to editor.anchor.toString(),
            "basis" to editor.basis.name,
            "freq" to editor.freq.name,
            "interval" to editor.interval,
            "weekdays" to ArrayList(editor.weekdays),
            "monthMode" to editor.monthMode.name,
            "monthDays" to ArrayList(editor.monthDays),
            "months" to ArrayList(editor.months),
            "step" to editor.step,
            "ordinal" to editor.ordinal,
            "ordinalWeekday" to editor.ordinalWeekday,
            "afterDay" to editor.afterDay,
            "afterWeekday" to editor.afterWeekday,
            "endType" to editor.endType.name,
            "until" to editor.until?.toString(),
            "count" to editor.count,
            "inSeason" to editor.inSeason,
            "seasonFrom" to editor.season.from.toString(),
            "seasonTo" to editor.season.to.toString(),
            "afterFreq" to editor.afterFreq.name,
            "afterInterval" to editor.afterInterval,
        )

        private fun editor(saved: Map<String, Any?>): RepeatEditor = RepeatEditor(
            anchor = LocalDate.parse(saved.text("anchor")),
            basis = RepeatBasis.valueOf(saved.text("basis")),
            freq = RepeatFreq.valueOf(saved.text("freq")),
            interval = saved.number("interval"),
            weekdays = saved.picked("weekdays"),
            monthMode = MonthMode.valueOf(saved.text("monthMode")),
            monthDays = saved.picked("monthDays"),
            months = saved.picked("months"),
            step = saved.number("step"),
            ordinal = saved.number("ordinal"),
            ordinalWeekday = saved.text("ordinalWeekday"),
            afterDay = saved.number("afterDay"),
            afterWeekday = saved.text("afterWeekday"),
            endType = EndType.valueOf(saved.text("endType")),
            until = (saved["until"] as String?)?.let(LocalDate::parse),
            count = saved.number("count"),
            inSeason = saved["inSeason"] == true,
            season = RepeatSeason(MonthDay.parse(saved.text("seasonFrom")), MonthDay.parse(saved.text("seasonTo"))),
            afterFreq = RepeatFreq.valueOf(saved.text("afterFreq")),
            afterInterval = saved.number("afterInterval"),
        )

        private fun Map<String, Any?>.text(key: String): String = getValue(key) as String

        private fun Map<String, Any?>.number(key: String): Int = getValue(key) as Int

        private inline fun <reified T> Map<String, Any?>.picked(key: String): Set<T> = (getValue(key) as List<*>).filterIsInstance<T>().toSet()
    }
}
