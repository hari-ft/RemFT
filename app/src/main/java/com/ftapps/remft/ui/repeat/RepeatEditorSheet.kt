package com.ftapps.remft.ui.repeat

import androidx.annotation.PluralsRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ftapps.remft.R
import com.ftapps.remft.domain.repeat.EndType
import com.ftapps.remft.domain.repeat.Recurrence
import com.ftapps.remft.domain.repeat.RepeatDays
import com.ftapps.remft.domain.repeat.RepeatEditor
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.repeat.WeekdayPick
import com.ftapps.remft.domain.settings.DateFormatId
import com.ftapps.remft.domain.time.DateFormats
import com.ftapps.remft.ui.components.RemftBottomSheet
import com.ftapps.remft.ui.components.RemftFilledButton
import com.ftapps.remft.ui.components.RemftTextButton
import com.ftapps.remft.ui.components.stringFilled
import com.ftapps.remft.ui.theme.MarkedShapes
import com.ftapps.remft.ui.theme.RemftTheme
import com.ftapps.remft.ui.theme.Sizes
import com.ftapps.remft.ui.theme.Space
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepeatEditorSheet(
    timing: RepeatTiming,
    initial: RepeatRule?,
    format: DateFormatId,
    now: LocalDateTime,
    onDismiss: () -> Unit,
    onSave: (RepeatChoice) -> Unit,
    previewFrom: LocalDate? = null,
    countFrom: LocalDate? = null,
    onTurnOff: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val form = rememberRepeatForm(timing, initial, now)
    RemftBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("repeat-sheet"),
    ) {
        RepeatEditorContent(timing, initial, format, now, onDismiss, onSave, previewFrom, countFrom, onTurnOff, form)
    }
}

@Composable
private fun rememberRepeatForm(timing: RepeatTiming, initial: RepeatRule?, now: LocalDateTime): RepeatForm =
    rememberSaveable(timing, initial, saver = RepeatForm.Saver) { RepeatForm.open(timing, initial, now) }

@Composable
fun RepeatEditorContent(
    timing: RepeatTiming,
    initial: RepeatRule?,
    format: DateFormatId,
    now: LocalDateTime,
    onCancel: () -> Unit,
    onSave: (RepeatChoice) -> Unit,
    previewFrom: LocalDate? = null,
    countFrom: LocalDate? = null,
    onTurnOff: (() -> Unit)? = null,
    form: RepeatForm = rememberRepeatForm(timing, initial, now),
) {
    val today = now.toLocalDate()
    var editor by form::editor
    val sentence = rememberRepeatSentence()
    val numberErrors = remember(timing, initial) { NumberFieldErrors() }
    val shown = remember(editor, countFrom) { if (countFrom == null) editor else editor.countedFrom(countFrom) }
    val shownFrom = previewFrom.takeUnless { countFrom != null && editor.endType == EndType.Count }
    val valid = remember(shown, shownFrom) { shown.isValid(shownFrom) } && !numberErrors.any
    CompositionLocalProvider(LocalNumberFieldErrors provides numberErrors) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Space.x6, vertical = Space.x1),
            ) {
                Text(
                    stringResource(R.string.repeat_dialogTitle),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(Space.x3))
                SummaryCard(
                    sentence = sentence.sentence(editor.rule, format, if (editor.isAfter) null else RepeatDays.key(editor.anchor)),
                    rings = ringsText(RepeatTiming.ringTimes(form.time, form.remindBefore, timing.isUrgent), format),
                    next = nextTexts(shown, format, today, shownFrom),
                )
                Spacer(Modifier.height(Space.x3))
                EveryFields(editor) { editor = it }
                Spacer(Modifier.height(Space.x4))
                RepeatRows(form, timing, sentence, format, today, countsFromToday = countFrom != null && countFrom > editor.anchor) {
                    form.time = it
                    editor = editor.copy(anchor = timing.startAt(it, now).toLocalDate())
                }
                Spacer(Modifier.height(Space.x2))
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = Space.x6, end = Space.x6, top = Space.x2, bottom = Space.x4),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onTurnOff != null) {
                    RemftTextButton(
                        stringResource(R.string.repeat_off),
                        onClick = onTurnOff,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("repeat-off"),
                    )
                }
                Spacer(Modifier.weight(1f))
                RemftTextButton(stringResource(R.string.common_cancel), onClick = onCancel, modifier = Modifier.testTag("repeat-cancel"))
                Spacer(Modifier.width(Space.x2))
                RemftFilledButton(
                    stringResource(R.string.common_save),
                    onClick = { onSave(RepeatChoice(editor.rule, form.time, form.remindBefore)) },
                    enabled = valid,
                    modifier = Modifier.testTag("repeat-save"),
                )
            }
        }
    }
}

private val UnitOptions = listOf(
    Segment(RepeatFreq.Daily, R.string.repeat_freq_day, "repeat-preset-daily"),
    Segment(RepeatFreq.Weekly, R.string.repeat_freq_week, "repeat-preset-weekly"),
    Segment(RepeatFreq.Monthly, R.string.repeat_freq_month, "repeat-preset-monthly"),
    Segment(RepeatFreq.Yearly, R.string.repeat_freq_year, "repeat-preset-yearly"),
)

@PluralsRes
private fun unitLabel(freq: RepeatFreq): Int = when (freq) {
    RepeatFreq.Daily -> R.plurals.repeat_unit_day
    RepeatFreq.Weekly -> R.plurals.repeat_unit_week
    RepeatFreq.Monthly -> R.plurals.repeat_unit_month
    RepeatFreq.Yearly -> R.plurals.repeat_unit_year
}

@Composable
private fun EveryFields(editor: RepeatEditor, onChange: (RepeatEditor) -> Unit) {
    val label = stringResource(if (editor.isAfter) R.string.repeat_after_intervalLabel else R.string.repeat_intervalLabel)
    NumberRow(
        before = label,
        value = editor.every,
        after = pluralStringResource(unitLabel(editor.unit), editor.every),
        label = label,
        tag = "repeat-interval",
        onValue = { onChange(editor.withEvery(it)) },
    )
    Spacer(Modifier.height(Space.x2))
    Segments(UnitOptions.filter { it.value in editor.units }, editor.unit, onSelect = { onChange(editor.withUnit(it)) })
    if (editor.picksWeekdays) {
        Spacer(Modifier.height(Space.x2))
        WeekdayRow(editor.shownWeekdays, onTap = { onChange(editor.toggleWeekday(it)) }, tag = "repeat-weekday")
        Chip(
            text = stringResource(R.string.repeat_preset_weekdays),
            selected = editor.isWorkWeek,
            onClick = { onChange(editor.toggleWorkWeek()) },
            tag = "repeat-preset-weekdays",
        )
    }
}

internal fun timeText(time: LocalTime, format: DateFormatId): String = DateFormats.time(LocalDate.of(2026, 1, 1).atTime(time), format)

@Composable
private fun ringText(ring: RingTime, format: DateFormatId): String {
    val time = timeText(ring.time, format)
    return when {
        ring.daysBefore == 0 -> time
        ring.daysBefore == 1 -> stringFilled(R.string.repeat_when_dayBefore, "time" to time)
        ring.daysBefore > 1 -> stringFilled(R.string.repeat_when_daysBefore, "time" to time, "n" to ring.daysBefore)
        ring.daysBefore == -1 -> stringFilled(R.string.repeat_when_dayAfter, "time" to time)
        else -> stringFilled(R.string.repeat_when_daysAfter, "time" to time, "n" to -ring.daysBefore)
    }
}

@Composable
private fun ringsText(rings: List<RingTime>, format: DateFormatId): String {
    val texts = rings.map { ringText(it, format) }
    return if (texts.size == 1) {
        stringFilled(R.string.repeat_when_one, "time" to texts.first())
    } else {
        stringFilled(R.string.repeat_when_two, "first" to texts.first(), "second" to texts.last())
    }
}

private const val NextDays = 3

@Composable
private fun nextTexts(editor: RepeatEditor, format: DateFormatId, today: LocalDate, previewFrom: LocalDate?): List<String> {
    if (editor.isAfter) {
        val day = remember(editor, today) { editor.takeIf { it.isValid() }?.afterPreview(today) }
        return listOf(
            if (day == null) stringResource(R.string.repeat_noUpcoming) else stringFilled(R.string.repeat_after_next, "date" to dayText(day, format)),
        )
    }
    val runs = remember(editor, previewFrom) { if (editor.picksMonthDays) emptyList() else editor.seasonPreview(previewFrom) }
    if (runs.isNotEmpty()) {
        return runs.mapIndexed { index, run ->
            stringFilled(if (index == 0) R.string.repeat_next else R.string.repeat_then, "dates" to seasonText(run))
        }
    }
    val days = remember(editor, previewFrom) { editor.preview(previewFrom, NextDays) }
    if (days.isEmpty()) return listOf(stringResource(R.string.repeat_noUpcoming))
    return listOf(stringFilled(R.string.repeat_next, "dates" to days.joinToString(" · ") { dayText(it, format) }))
}

private const val NoBreakSpace = '\u00A0'

private val WeekdayFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)

private fun dayText(day: String, format: DateFormatId): String {
    val date = LocalDate.parse(day)
    return "${date.format(WeekdayFormat)} ${DateFormats.date(date.atStartOfDay(), format)}".replace(' ', NoBreakSpace)
}

private val SeasonDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

@Composable
private fun seasonText(run: Recurrence.SeasonRun): String {
    val from = LocalDate.parse(run.first).format(SeasonDateFormat)
    val to = LocalDate.parse(run.last).format(SeasonDateFormat)
    val times = pluralStringResource(R.plurals.repeat_season_times, run.count, run.count)
    return if (run.first == run.last) {
        stringFilled(R.string.repeat_season_runOneDay, "day" to from, "times" to times)
    } else {
        stringFilled(R.string.repeat_season_run, "from" to from, "to" to to, "times" to times)
    }
}

@Composable
private fun SummaryCard(sentence: String, rings: String, next: List<String>) {
    val repeat = RemftTheme.colors.repeat
    Row(
        Modifier
            .fillMaxWidth()
            .background(repeat.container, MarkedShapes.medium)
            .padding(horizontal = Space.x4, vertical = Space.x3),
    ) {
        Icon(Icons.Outlined.Repeat, contentDescription = null, tint = repeat.onContainer, modifier = Modifier.padding(top = 2.dp).size(Sizes.iconSmall))
        Spacer(Modifier.width(Space.x3))
        Column(Modifier.weight(1f)) {
            Text(sentence, style = MaterialTheme.typography.titleMedium, color = repeat.onContainer, modifier = Modifier.testTag("repeat-sentence"))
            Spacer(Modifier.height(Space.x1))
            Text(rings, style = MaterialTheme.typography.bodyMedium, color = repeat.onContainer, modifier = Modifier.testTag("repeat-when"))
            next.forEachIndexed { index, line ->
                Text(line, style = MaterialTheme.typography.bodyMedium, color = repeat.onContainer, modifier = Modifier.testTag("repeat-next-$index"))
            }
        }
    }
}

@Preview(name = "Repeat editor light", heightDp = 900)
@Composable
private fun RepeatEditorLightPreview() {
    RemftTheme(darkTheme = false) { RepeatEditorPreviewContent() }
}

@Preview(name = "Repeat editor dark", heightDp = 900)
@Composable
private fun RepeatEditorDarkPreview() {
    RemftTheme(darkTheme = true) { RepeatEditorPreviewContent() }
}

@Composable
private fun RepeatEditorPreviewContent() {
    val day = LocalDate.of(2026, 11, 22)
    Box(Modifier.background(MaterialTheme.colorScheme.surfaceContainerLow).padding(vertical = Space.x4)) {
        RepeatEditorContent(
            timing = RepeatTiming(day, LocalTime.of(11, 0), remindMinutesBefore = 0, isUrgent = true),
            initial = RepeatRule(RepeatFreq.Weekly, byWeekday = listOf(WeekdayPick("SU"))),
            format = DateFormatId.System,
            now = day.atTime(10, 0),
            onCancel = {},
            onSave = {},
            onTurnOff = {},
        )
    }
}
