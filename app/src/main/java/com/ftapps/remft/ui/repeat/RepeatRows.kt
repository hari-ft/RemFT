package com.ftapps.remft.ui.repeat

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ftapps.remft.R
import com.ftapps.remft.data.alarm.SnoozeLabels
import com.ftapps.remft.domain.repeat.ClampHint
import com.ftapps.remft.domain.repeat.EndType
import com.ftapps.remft.domain.repeat.MaxRepeatCount
import com.ftapps.remft.domain.repeat.MonthMode
import com.ftapps.remft.domain.repeat.RepeatBasis
import com.ftapps.remft.domain.repeat.RepeatEditor
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatSentence
import com.ftapps.remft.domain.repeat.RepeatString
import com.ftapps.remft.domain.repeat.RepeatWeekdays
import com.ftapps.remft.domain.settings.DateFormatId
import com.ftapps.remft.domain.tasks.DateInput
import com.ftapps.remft.domain.time.DateFormats
import com.ftapps.remft.ui.components.ChipRow
import com.ftapps.remft.ui.components.MarkedCard
import com.ftapps.remft.ui.components.stringFilled
import com.ftapps.remft.ui.tasks.ChoiceField
import com.ftapps.remft.ui.tasks.SideBySideOrStacked
import com.ftapps.remft.ui.tasks.TaskDatePickerDialog
import com.ftapps.remft.ui.tasks.TaskTimePickerDialog
import com.ftapps.remft.ui.theme.MarkedShapes
import com.ftapps.remft.ui.theme.RemftTheme
import com.ftapps.remft.ui.theme.Sizes
import com.ftapps.remft.ui.theme.Space
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import kotlin.math.abs

private enum class RepeatRow(@param:StringRes val label: Int, val tag: String) {
    On(R.string.repeat_row_on, "repeat-row-on"),
    Dates(R.string.repeat_row_dates, "repeat-row-dates"),
    Time(R.string.repeat_row_time, "repeat-row-time"),
    Ends(R.string.repeat_row_ends, "repeat-row-ends"),
    Next(R.string.repeat_row_next, "repeat-row-next"),
}

private val ModeOptions = listOf(
    Segment(MonthMode.MonthDay, R.string.repeat_mode_monthDay, "repeat-mode-${MonthMode.MonthDay.name}"),
    Segment(MonthMode.NthWeekday, R.string.repeat_mode_nthWeekday, "repeat-mode-${MonthMode.NthWeekday.name}"),
    Segment(MonthMode.AfterDay, R.string.repeat_mode_afterDay, "repeat-mode-${MonthMode.AfterDay.name}"),
)

private val SeasonOptions = listOf(
    Segment(false, R.string.repeat_season_off, "repeat-season-off"),
    Segment(true, R.string.repeat_season_on, "repeat-season-on"),
)

private val EndOptions = listOf(
    Segment(EndType.Never, R.string.repeat_end_never, "repeat-end-${EndType.Never.wire}"),
    Segment(EndType.Until, R.string.repeat_end_until, "repeat-end-${EndType.Until.wire}"),
    Segment(EndType.Count, R.string.repeat_end_count, "repeat-end-${EndType.Count.wire}"),
)

private val BasisOptions = listOf(
    Segment(RepeatBasis.Calendar, R.string.repeat_basis_calendar, "repeat-basis-calendar"),
    Segment(RepeatBasis.Completion, R.string.repeat_basis_completion, "repeat-basis-completion"),
)

@Composable
internal fun RepeatRows(
    form: RepeatForm,
    timing: RepeatTiming,
    sentence: RepeatSentence,
    format: DateFormatId,
    today: LocalDate,
    countsFromToday: Boolean,
    onTime: (LocalTime) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf<RepeatRow?>(null) }
    var editor by form::editor
    val rows = RepeatRow.entries.filter { it != RepeatRow.On || editor.picksMonthDays }
    MarkedCard(Modifier.fillMaxWidth()) {
        rows.forEach { row ->
            key(row) {
                if (row != rows.first()) {
                    HorizontalDivider(thickness = Sizes.hairline, color = MaterialTheme.colorScheme.outlineVariant)
                }
                ExpandingRow(
                    label = stringResource(row.label),
                    value = when (row) {
                        RepeatRow.On -> sentence.days(editor.calendarRule, editor.anchor).replaceFirstChar(Char::uppercase)
                        RepeatRow.Dates -> datesText(editor, sentence)
                        RepeatRow.Time -> timeAndRingText(timing, form.time, form.remindBefore, format)
                        RepeatRow.Ends -> endText(editor, format)
                        RepeatRow.Next -> stringResource(BasisOptions.first { it.value == editor.basis }.label)
                    },
                    open = open == row,
                    onToggle = { open = if (open == row) null else row },
                    tag = row.tag,
                ) {
                    when (row) {
                        RepeatRow.On -> OnFields(editor, sentence) { editor = it }
                        RepeatRow.Dates -> SeasonFields(editor, sentence) { editor = it }
                        RepeatRow.Time -> TimeFields(timing, form.time, form.remindBefore, format, onTime) { form.remindBefore = it }
                        RepeatRow.Ends -> EndFields(editor, format, today, countsFromToday) { editor = it }
                        RepeatRow.Next -> NextFields(editor) { editor = it }
                    }
                }
            }
        }
    }
}

private const val LabelWidthInLetters = 4.8f

@Composable
private fun ExpandingRow(
    label: String,
    value: String,
    open: Boolean,
    onToggle: () -> Unit,
    tag: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val whole = remember { BringIntoViewRequester() }
    var contentHeight by remember { mutableIntStateOf(0) }
    LaunchedEffect(open, contentHeight) {
        if (open) {
            withFrameNanos {}
            whole.bringIntoView()
        }
    }
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(whole)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = Sizes.listRow)
                .clickable(role = Role.Button, onClick = onToggle)
                .semantics {
                    val toggle = {
                        onToggle()
                        true
                    }
                    if (open) collapse(action = toggle) else expand(action = toggle)
                }
                .testTag(tag)
                .padding(horizontal = Space.x4, vertical = Space.x2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = soft,
                modifier = Modifier.width(with(LocalDensity.current) { 14.sp.toDp() * LabelWidthInLetters }),
            )
            Text(
                value,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).testTag("$tag-value"),
            )
            Spacer(Modifier.width(Space.x2))
            Icon(if (open) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null, tint = soft)
        }
        if (open) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { contentHeight = it.height }
                    .padding(start = Space.x4, end = Space.x4, bottom = Space.x4),
                content = content,
            )
        }
    }
}

@Composable
private fun OnFields(editor: RepeatEditor, sentence: RepeatSentence, onChange: (RepeatEditor) -> Unit) {
    if (editor.freq == RepeatFreq.Yearly) {
        MonthGrid(editor.months, onTap = { onChange(editor.toggleMonth(it)) }, tag = "repeat-month")
        Spacer(Modifier.height(Space.x2))
    }
    if (editor.picksCycle) {
        val choices = editor.cycleStartChoices
        ChoiceField(
            label = stringResource(R.string.repeat_monthsLabel),
            selected = editor.cycleStartChoice,
            options = (1..choices.size).toList(),
            onSelect = { onChange(editor.withMonth(it)) },
            tag = "repeat-months",
            modifier = Modifier.fillMaxWidth(),
        ) { start -> Text(choices[start - 1].joinToString(", ") { shortMonth(it) }) }
        Spacer(Modifier.height(Space.x3))
    }
    Segments(ModeOptions, editor.monthMode, onSelect = { onChange(editor.copy(monthMode = it)) })
    Spacer(Modifier.height(Space.x2))
    when (editor.monthMode) {
        MonthMode.MonthDay -> DayGrid(editor.monthDays, onTap = { onChange(editor.toggleMonthDay(it)) }, tag = "repeat-day")
        MonthMode.NthWeekday -> NthWeekdayFields(editor, sentence, onChange)
        MonthMode.AfterDay -> AfterDayFields(editor, sentence, onChange)
    }
    ClampHintText(editor)
}

@Composable
private fun NthWeekdayFields(editor: RepeatEditor, sentence: RepeatSentence, onChange: (RepeatEditor) -> Unit) {
    val last = stringResource(R.string.repeat_ordinal_last)
    val ordinals = (1..5).associateWith { n -> RepeatString.ordinal(n)?.let { stringResource(RepeatTexts.res(it)) }.orEmpty() }
    SideBySideOrStacked(gap = Space.x3, modifier = Modifier.fillMaxWidth()) {
        ChoiceField(
            label = stringResource(R.string.repeat_ordinalLabel),
            selected = editor.ordinal,
            options = (1..5).toList() + LAST_DAY,
            onSelect = { onChange(editor.copy(ordinal = it)) },
            tag = "repeat-ordinal",
        ) { Text(if (it == LAST_DAY) last else ordinals[it].orEmpty()) }
        ChoiceField(
            label = stringResource(R.string.repeat_weekdayLabel),
            selected = editor.ordinalWeekday,
            options = RepeatWeekdays,
            onSelect = { onChange(editor.copy(ordinalWeekday = it)) },
            tag = "repeat-ordinal-weekday",
        ) { Text(sentence.weekdayName(it)) }
    }
}

@Composable
private fun AfterDayFields(editor: RepeatEditor, sentence: RepeatSentence, onChange: (RepeatEditor) -> Unit) {
    SideBySideOrStacked(gap = Space.x3, modifier = Modifier.fillMaxWidth()) {
        ChoiceField(
            label = stringResource(R.string.repeat_weekdayLabel),
            selected = editor.afterWeekday,
            options = RepeatWeekdays,
            onSelect = { onChange(editor.copy(afterWeekday = it)) },
            tag = "repeat-after-weekday",
        ) { Text(sentence.weekdayName(it)) }
        ChoiceField(
            label = stringResource(R.string.repeat_monthDayLabel),
            selected = editor.afterDay,
            options = (1..24).toList(),
            onSelect = { onChange(editor.copy(afterDay = it)) },
            tag = "repeat-after-day",
        ) { Text(it.toString()) }
    }
    Hint(stringResource(R.string.repeat_afterDayHint))
}

@Composable
private fun ClampHintText(editor: RepeatEditor) {
    val hint = when (editor.clampHint) {
        ClampHint.ShortMonths -> R.string.repeat_clampHint
        ClampHint.ShortMonthYearly -> if (editor.months.size > 1) R.string.repeat_clampHint else R.string.repeat_clampHintYearly
        ClampHint.LeapDay -> R.string.repeat_clampHintLeap
        null -> return
    }
    Hint(stringResource(hint), Modifier.testTag("repeat-clamp-hint"))
}

@Composable
private fun datesText(editor: RepeatEditor, sentence: RepeatSentence): String = if (editor.inSeason) {
    stringFilled(R.string.repeat_season_range, "from" to sentence.monthDay(editor.season.from), "to" to sentence.monthDay(editor.season.to))
} else {
    stringResource(R.string.repeat_season_off)
}

@Composable
private fun SeasonFields(editor: RepeatEditor, sentence: RepeatSentence, onChange: (RepeatEditor) -> Unit) {
    Segments(SeasonOptions, editor.inSeason, onSelect = { onChange(editor.copy(inSeason = it)) })
    if (!editor.inSeason) return
    Spacer(Modifier.height(Space.x2))
    Row(horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
        SeasonDay(
            label = stringResource(R.string.repeat_season_from),
            day = editor.season.from,
            text = sentence.monthDay(editor.season.from),
            tag = "repeat-season-from",
            onPicked = { onChange(editor.withSeasonFrom(it)) },
            modifier = Modifier.weight(1f),
        )
        SeasonDay(
            label = stringResource(R.string.repeat_season_to),
            day = editor.season.to,
            text = sentence.monthDay(editor.season.to),
            tag = "repeat-season-to",
            onPicked = { onChange(editor.withSeasonTo(it)) },
            modifier = Modifier.weight(1f),
        )
    }
    Hint(stringResource(R.string.repeat_season_hint), Modifier.testTag("repeat-season-hint"))
}

@Composable
private fun SeasonDay(
    label: String,
    day: MonthDay,
    text: String,
    tag: String,
    onPicked: (MonthDay) -> Unit,
    modifier: Modifier = Modifier,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Surface(
        onClick = { picking = true },
        shape = MarkedShapes.small,
        color = RemftTheme.tonal.level2,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.heightIn(min = Sizes.listRow).testTag(tag),
    ) {
        Column(Modifier.padding(horizontal = Space.x4, vertical = Space.x2)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(2.dp))
            Text(text, style = MaterialTheme.typography.titleMedium)
        }
    }
    if (picking) {
        YearDayDialog(
            title = label,
            initial = day,
            tag = tag,
            onDismiss = { picking = false },
            onPicked = {
                picking = false
                onPicked(it)
            },
        )
    }
}

@Composable
private fun timeAndRingText(timing: RepeatTiming, time: LocalTime, remindBefore: Int?, format: DateFormatId): String {
    val ring = timing.ringOptions.firstOrNull { it.isPicked(remindBefore) }?.takeIf { it.kind != RingKind.At }
    return listOfNotNull(timeText(time, format), ring?.let { ringLabel(it, timing.isUrgent) }).joinToString(" · ")
}

@Composable
private fun TimeFields(
    timing: RepeatTiming,
    time: LocalTime,
    remindBefore: Int?,
    format: DateFormatId,
    onTime: (LocalTime) -> Unit,
    onRemindBefore: (Int?) -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    PickButton(timeText(time, format), Icons.Outlined.Schedule, stringResource(R.string.repeat_row_time), "repeat-time") { picking = true }
    Spacer(Modifier.height(Space.x1))
    ChipRow {
        timing.ringOptions.forEach { option ->
            Chip(
                text = ringLabel(option, timing.isUrgent),
                selected = option.isPicked(remindBefore),
                onClick = { onRemindBefore(option.minutes) },
                tag = "repeat-ring-${option.kind.key}",
            )
        }
    }
    if (picking) {
        TaskTimePickerDialog(
            initial = time,
            is24Hour = DateFormats.spec(format).uses24HourClock,
            onDismiss = { picking = false },
            onPicked = {
                picking = false
                onTime(it)
            },
        )
    }
}

private fun RingOption.isPicked(remindBefore: Int?): Boolean = (minutes ?: 0) == (remindBefore ?: 0)

@Composable
private fun ringLabel(option: RingOption, isUrgent: Boolean): String {
    val minutes = option.minutes ?: 0
    if (minutes == 0) return stringResource(R.string.repeat_ring_at)
    val template = when {
        minutes > 0 -> if (isUrgent) R.string.repeat_ring_alsoBefore else R.string.repeat_ring_before
        else -> if (isUrgent) R.string.repeat_ring_alsoAfter else R.string.repeat_ring_after
    }
    return stringFilled(template, "duration" to SnoozeLabels.duration(LocalResources.current, abs(minutes).toLong()))
}

@Composable
private fun endText(editor: RepeatEditor, format: DateFormatId): String {
    val until = editor.until
    return when {
        editor.endType == EndType.Count -> pluralStringResource(R.plurals.repeat_end_afterTimes, editor.count, editor.count)
        editor.endType == EndType.Until && until != null -> DateFormats.date(until.atStartOfDay(), format)
        else -> stringResource(R.string.repeat_end_never)
    }
}

@Composable
private fun EndFields(
    editor: RepeatEditor,
    format: DateFormatId,
    today: LocalDate,
    countsFromToday: Boolean,
    onChange: (RepeatEditor) -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Segments(
        EndOptions,
        editor.endType,
        onSelect = { type ->
            val needsDate = type == EndType.Until && editor.until == null
            onChange(editor.copy(endType = type, until = if (needsDate) maxOf(editor.anchor, today).plusMonths(1) else editor.until))
        },
    )
    when (editor.endType) {
        EndType.Never -> Unit
        EndType.Until -> {
            val label = stringResource(R.string.repeat_endUntilLabel)
            val until = editor.until
            Spacer(Modifier.height(Space.x2))
            PickButton(
                text = if (until == null) label else DateFormats.date(until.atStartOfDay(), format),
                icon = Icons.Outlined.CalendarToday,
                description = label,
                tag = "repeat-until",
            ) { picking = true }
        }
        EndType.Count -> {
            Spacer(Modifier.height(Space.x2))
            NumberRow(
                before = stringResource(R.string.repeat_end_after),
                value = editor.count,
                after = pluralStringResource(R.plurals.repeat_end_times, editor.count),
                label = stringResource(R.string.repeat_endCountLabel),
                tag = "repeat-count",
                range = 1..MaxRepeatCount,
                onValue = { onChange(editor.copy(count = it)) },
            )
            if (!editor.isAfter) {
                Hint(
                    stringResource(if (countsFromToday) R.string.repeat_count_hintToday else R.string.repeat_count_hint),
                    Modifier.testTag("repeat-count-hint"),
                )
            }
        }
    }
    if (picking) {
        val noon = today.atTime(LocalTime.NOON)
        TaskDatePickerDialog(
            initial = editor.until ?: today,
            first = minOf(editor.anchor, DateInput.pickerFirstDate(noon)),
            last = DateInput.pickerLastDate(noon),
            format = format,
            onDismiss = { picking = false },
            onPicked = {
                picking = false
                onChange(editor.copy(until = it, endType = EndType.Until))
            },
        )
    }
}

@Composable
private fun NextFields(editor: RepeatEditor, onChange: (RepeatEditor) -> Unit) {
    Segments(BasisOptions, editor.basis, onSelect = { onChange(editor.withBasis(it)) })
    if (editor.isAfter) Hint(stringResource(R.string.repeat_after_hint), Modifier.testTag("repeat-after-hint"))
}
