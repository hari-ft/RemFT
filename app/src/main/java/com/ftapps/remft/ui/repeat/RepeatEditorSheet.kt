package com.ftapps.remft.ui.repeat

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ftapps.remft.R
import com.ftapps.remft.data.alarm.SnoozeLabels
import com.ftapps.remft.domain.repeat.AfterCompletionUnits
import com.ftapps.remft.domain.repeat.ClampHint
import com.ftapps.remft.domain.repeat.EndType
import com.ftapps.remft.domain.repeat.MonthMode
import com.ftapps.remft.domain.repeat.Recurrence
import com.ftapps.remft.domain.repeat.RepeatBasis
import com.ftapps.remft.domain.repeat.RepeatDays
import com.ftapps.remft.domain.repeat.RepeatEditor
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatPreset
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.repeat.RepeatSentence
import com.ftapps.remft.domain.repeat.RepeatString
import com.ftapps.remft.domain.repeat.RepeatWeekdays
import com.ftapps.remft.domain.repeat.WeekdayPick
import com.ftapps.remft.domain.settings.DateFormatId
import com.ftapps.remft.domain.tasks.DateInput
import com.ftapps.remft.domain.time.DateFormats
import com.ftapps.remft.ui.components.ChipRow
import com.ftapps.remft.ui.components.MarkedCard
import com.ftapps.remft.ui.components.RemftBottomSheet
import com.ftapps.remft.ui.components.RemftFilledButton
import com.ftapps.remft.ui.components.RemftTextButton
import com.ftapps.remft.ui.components.stringFilled
import com.ftapps.remft.ui.tasks.ChoiceField
import com.ftapps.remft.ui.tasks.TaskDatePickerDialog
import com.ftapps.remft.ui.tasks.TaskTimePickerDialog
import com.ftapps.remft.ui.theme.MarkedShapes
import com.ftapps.remft.ui.theme.RemftTheme
import com.ftapps.remft.ui.theme.Sizes
import com.ftapps.remft.ui.theme.Space
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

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
    onTurnOff: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val form = rememberRepeatForm(timing, initial, now)
    RemftBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        modifier = Modifier.testTag("repeat-sheet"),
    ) {
        RepeatEditorContent(timing, initial, format, now, onDismiss, onSave, previewFrom, onTurnOff, form)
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
    onTurnOff: (() -> Unit)? = null,
    form: RepeatForm = rememberRepeatForm(timing, initial, now),
) {
    val today = now.toLocalDate()
    var time by form::time
    var remindBefore by form::remindBefore
    var editor by form::editor
    val sentence = rememberRepeatSentence()
    val numberErrors = remember(timing, initial) { NumberFieldErrors() }
    val valid = remember(editor, previewFrom) { editor.isValid(previewFrom) } && !numberErrors.any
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
                Spacer(Modifier.height(Space.x4))
                Segments(BasisOptions, editor.basis, onSelect = { editor = editor.copy(basis = it) })
                if (editor.isAfter) {
                    AfterFields(editor) { editor = it }
                } else {
                    FrequencyFields(editor) { editor = it }
                    DayFields(editor, sentence) { editor = it }
                    if (editor.canUseSeason) SeasonFields(editor, sentence) { editor = it }
                }
                TimeFields(
                    timing = timing,
                    time = time,
                    remindBefore = remindBefore,
                    format = format,
                    onTime = {
                        time = it
                        editor = editor.copy(anchor = timing.startAt(it, now).toLocalDate())
                    },
                    onRemindBefore = { remindBefore = it },
                )
                EndFields(editor, format, today) { editor = it }
                Spacer(Modifier.height(Space.x4))
                SummaryBanner(
                    sentence = sentence.sentence(editor.rule, format, if (editor.isAfter) null else RepeatDays.key(editor.anchor)),
                    rings = ringsText(RepeatTiming.ringTimes(time, remindBefore, timing.isUrgent), format),
                )
                Spacer(Modifier.height(Space.x2))
                UpcomingPreview(editor, format, today, previewFrom)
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
                    onClick = { onSave(RepeatChoice(editor.rule, time, remindBefore)) },
                    enabled = valid,
                    modifier = Modifier.testTag("repeat-save"),
                )
            }
        }
    }
}

private class NumberFieldErrors {
    private val bad = mutableStateMapOf<String, Boolean>()

    val any: Boolean get() = bad.values.any { it }

    fun report(tag: String, invalid: Boolean) {
        if (bad[tag] != invalid) bad[tag] = invalid
    }
}

private val LocalNumberFieldErrors = staticCompositionLocalOf<NumberFieldErrors?> { null }

private class Segment<T>(val value: T, @param:StringRes val label: Int, val tag: String)

private val BasisOptions = listOf(
    Segment(RepeatBasis.Calendar, R.string.repeat_basis_calendar, "repeat-basis-calendar"),
    Segment(RepeatBasis.Completion, R.string.repeat_basis_completion, "repeat-basis-completion"),
)

private val FreqOptions = listOf(
    Segment(RepeatFreq.Daily, R.string.repeat_freq_day, "repeat-preset-daily"),
    Segment(RepeatFreq.Weekly, R.string.repeat_freq_week, "repeat-preset-weekly"),
    Segment(RepeatFreq.Monthly, R.string.repeat_freq_month, "repeat-preset-monthly"),
    Segment(RepeatFreq.Yearly, R.string.repeat_freq_year, "repeat-preset-yearly"),
)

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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Segments(options: List<Segment<T>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = selected == option.value,
                onClick = { onSelect(option.value) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                icon = {},
                colors = repeatSegmentColors(),
                modifier = Modifier.fillMaxHeight().heightIn(min = Sizes.touchTarget).testTag(option.tag),
            ) {
                Text(stringResource(option.label), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = Space.x4)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = Space.x2).semantics { heading() },
        )
        content()
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(top = Space.x2),
    )
}

@Composable
private fun Chip(text: String, selected: Boolean, onClick: () -> Unit, tag: String) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text, style = MaterialTheme.typography.labelLarge) },
        shape = MarkedShapes.pill,
        colors = repeatChipColors(),
        border = repeatChipBorder(selected),
        modifier = Modifier.heightIn(min = Sizes.touchTarget).testTag(tag),
    )
}

@PluralsRes
private fun unitLabel(freq: RepeatFreq): Int = when (freq) {
    RepeatFreq.Daily -> R.plurals.repeat_unit_day
    RepeatFreq.Weekly -> R.plurals.repeat_unit_week
    RepeatFreq.Monthly -> R.plurals.repeat_unit_month
    RepeatFreq.Yearly -> R.plurals.repeat_unit_year
}

@StringRes
private fun shortcutLabel(preset: RepeatPreset): Int = when (preset) {
    RepeatPreset.Quarterly -> R.string.repeat_preset_quarterly
    RepeatPreset.HalfYearly -> R.string.repeat_preset_halfYearly
    else -> R.string.repeat_preset_weekdays
}

@Composable
private fun FrequencyFields(editor: RepeatEditor, onChange: (RepeatEditor) -> Unit) {
    Section(stringResource(R.string.repeat_presets)) {
        Segments(FreqOptions, editor.freq, onSelect = { onChange(editor.tapFreq(it)) })
        Spacer(Modifier.height(Space.x2))
        key(editor.freq) {
            NumberRow(
                before = stringResource(R.string.repeat_intervalLabel),
                value = editor.shownInterval,
                after = pluralStringResource(unitLabel(editor.freq), editor.shownInterval),
                label = stringResource(R.string.repeat_intervalLabel),
                tag = "repeat-interval",
                onValue = { onChange(editor.withShownInterval(it)) },
            )
        }
        Spacer(Modifier.height(Space.x1))
        ChipRow {
            RepeatShortcuts.forEach { preset ->
                Chip(
                    text = stringResource(shortcutLabel(preset)),
                    selected = editor.activePreset == preset,
                    onClick = { onChange(editor.tapShortcut(preset)) },
                    tag = "repeat-preset-${preset.key}",
                )
            }
        }
    }
}

@Composable
private fun DayFields(editor: RepeatEditor, sentence: RepeatSentence, onChange: (RepeatEditor) -> Unit) {
    when (editor.freq) {
        RepeatFreq.Daily -> Unit
        RepeatFreq.Weekly -> Section(stringResource(R.string.repeat_days_label)) {
            WeekdayRow(editor.shownWeekdays, onTap = { onChange(editor.tapWeekday(it)) }, tag = "repeat-weekday")
        }
        RepeatFreq.Monthly, RepeatFreq.Yearly -> {
            if (editor.freq == RepeatFreq.Yearly) {
                Section(stringResource(R.string.repeat_monthsLabel)) {
                    MonthGrid(editor.months, onTap = { onChange(editor.toggleMonth(it)) }, tag = "repeat-month")
                }
            }
            Section(stringResource(R.string.repeat_days_label)) {
                Segments(ModeOptions, editor.monthMode, onSelect = { onChange(editor.copy(monthMode = it)) })
                Spacer(Modifier.height(Space.x2))
                when (editor.monthMode) {
                    MonthMode.MonthDay -> DayGrid(editor.monthDays, onTap = { onChange(editor.toggleMonthDay(it)) }, tag = "repeat-day")
                    MonthMode.NthWeekday -> NthWeekdayFields(editor, sentence, onChange)
                    MonthMode.AfterDay -> AfterDayFields(editor, sentence, onChange)
                }
                ClampHintText(editor)
                if (editor.activePreset == RepeatPreset.Quarterly || editor.activePreset == RepeatPreset.HalfYearly) {
                    val choices = editor.cycleStartChoices
                    Spacer(Modifier.height(Space.x2))
                    ChoiceField(
                        label = stringResource(R.string.repeat_monthsLabel),
                        selected = editor.cycleStartChoice,
                        options = (1..choices.size).toList(),
                        onSelect = { onChange(editor.withMonth(it)) },
                        tag = "repeat-months",
                        modifier = Modifier.fillMaxWidth(),
                    ) { start -> Text(choices[start - 1].joinToString(", ") { shortMonth(it) }) }
                }
            }
        }
    }
}

@Composable
private fun NthWeekdayFields(editor: RepeatEditor, sentence: RepeatSentence, onChange: (RepeatEditor) -> Unit) {
    val last = stringResource(R.string.repeat_ordinal_last)
    val ordinals = (1..5).associateWith { n -> RepeatString.ordinal(n)?.let { stringResource(RepeatTexts.res(it)) }.orEmpty() }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
        ChoiceField(
            label = stringResource(R.string.repeat_ordinalLabel),
            selected = editor.ordinal,
            options = (1..5).toList() + LAST_DAY,
            onSelect = { onChange(editor.copy(ordinal = it)) },
            tag = "repeat-ordinal",
            modifier = Modifier.weight(1f),
        ) { Text(if (it == LAST_DAY) last else ordinals[it].orEmpty()) }
        ChoiceField(
            label = stringResource(R.string.repeat_weekdayLabel),
            selected = editor.ordinalWeekday,
            options = RepeatWeekdays,
            onSelect = { onChange(editor.copy(ordinalWeekday = it)) },
            tag = "repeat-ordinal-weekday",
            modifier = Modifier.weight(1f),
        ) { Text(sentence.weekdayName(it)) }
    }
}

@Composable
private fun AfterDayFields(editor: RepeatEditor, sentence: RepeatSentence, onChange: (RepeatEditor) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.x3)) {
        ChoiceField(
            label = stringResource(R.string.repeat_weekdayLabel),
            selected = editor.afterWeekday,
            options = RepeatWeekdays,
            onSelect = { onChange(editor.copy(afterWeekday = it)) },
            tag = "repeat-after-weekday",
            modifier = Modifier.weight(1f),
        ) { Text(sentence.weekdayName(it)) }
        ChoiceField(
            label = stringResource(R.string.repeat_monthDayLabel),
            selected = editor.afterDay,
            options = (1..24).toList(),
            onSelect = { onChange(editor.copy(afterDay = it)) },
            tag = "repeat-after-day",
            modifier = Modifier.weight(1f),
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
private fun SeasonFields(editor: RepeatEditor, sentence: RepeatSentence, onChange: (RepeatEditor) -> Unit) {
    Section(stringResource(R.string.repeat_season_label)) {
        Segments(SeasonOptions, editor.inSeason, onSelect = { onChange(editor.copy(inSeason = it)) })
        if (editor.inSeason) {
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
    }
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
private fun PickButton(text: String, icon: ImageVector, description: String, tag: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = MarkedShapes.pill,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = RemftTheme.tonal.level2,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = null,
        contentPadding = PaddingValues(horizontal = Space.x4),
        modifier = Modifier.heightIn(min = Sizes.button + 4.dp).semantics { contentDescription = "$description, $text" }.testTag(tag),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(Sizes.iconSmall))
        Spacer(Modifier.width(Space.x2))
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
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
    val label = stringResource(R.string.repeat_time_label)
    Section(label) {
        PickButton(timeText(time, format), Icons.Outlined.Schedule, label, "repeat-time") { picking = true }
        Spacer(Modifier.height(Space.x1))
        ChipRow {
            timing.ringOptions.forEach { option ->
                Chip(
                    text = ringLabel(option, timing.isUrgent),
                    selected = (option.minutes ?: 0) == (remindBefore ?: 0),
                    onClick = { onRemindBefore(option.minutes) },
                    tag = "repeat-ring-${option.kind.key}",
                )
            }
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

private fun timeText(time: LocalTime, format: DateFormatId): String = DateFormats.time(LocalDate.of(2026, 1, 1).atTime(time), format)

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

@Composable
private fun NumberRow(
    before: String,
    value: Int,
    after: String?,
    label: String,
    tag: String,
    range: IntRange = 1..366,
    onValue: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(before, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(Space.x3))
        NumberField(value, label, tag, range, onValue)
        if (after != null) {
            Spacer(Modifier.width(Space.x3))
            Text(after, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun NumberField(value: Int, label: String, tag: String, range: IntRange, onValue: (Int) -> Unit) {
    var text by rememberSaveable(tag) { mutableStateOf(value.toString()) }
    var seen by rememberSaveable(tag) { mutableIntStateOf(value) }
    if (seen != value) {
        seen = value
        if (text.toIntOrNull() != value) text = value.toString()
    }
    val errors = LocalNumberFieldErrors.current
    val bad = text.toIntOrNull()?.let { it !in range } ?: true
    SideEffect { errors?.report(tag, bad) }
    DisposableEffect(errors, tag) { onDispose { errors?.report(tag, false) } }
    OutlinedTextField(
        value = text,
        onValueChange = { next ->
            val digits = next.filter(Char::isDigit).take(4)
            text = digits
            digits.toIntOrNull()?.takeIf { it in range }?.let(onValue)
        },
        isError = bad,
        singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
        shape = MarkedShapes.small,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.width(84.dp).semantics { contentDescription = label }.testTag(tag),
    )
}

@Composable
private fun EndFields(editor: RepeatEditor, format: DateFormatId, today: LocalDate, onChange: (RepeatEditor) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    Section(stringResource(R.string.repeat_endLabel)) {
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
                    range = 1..1000,
                    onValue = { onChange(editor.copy(count = it)) },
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
private fun AfterFields(editor: RepeatEditor, onChange: (RepeatEditor) -> Unit) {
    val label = stringResource(R.string.repeat_after_intervalLabel)
    Spacer(Modifier.height(Space.x4))
    NumberRow(
        before = label,
        value = editor.afterInterval,
        after = null,
        label = label,
        tag = "repeat-after-interval",
        onValue = { onChange(editor.withAfterInterval(it)) },
    )
    Spacer(Modifier.height(Space.x1))
    ChipRow {
        AfterCompletionUnits.forEach { unit ->
            val (key, text) = when (unit) {
                RepeatFreq.Daily -> "days" to R.string.repeat_after_unit_days
                RepeatFreq.Weekly -> "weeks" to R.string.repeat_after_unit_weeks
                else -> "months" to R.string.repeat_after_unit_months
            }
            Chip(stringResource(text), editor.afterFreq == unit, { onChange(editor.copy(afterFreq = unit)) }, "repeat-after-unit-$key")
        }
    }
    Hint(stringResource(R.string.repeat_after_hint), Modifier.testTag("repeat-after-hint"))
}

@Composable
private fun UpcomingPreview(editor: RepeatEditor, format: DateFormatId, today: LocalDate, previewFrom: LocalDate?) {
    when {
        editor.isAfter -> PreviewCard(
            title = stringResource(R.string.repeat_after_previewTitle),
            lines = remember(editor, today) { listOfNotNull(editor.afterPreview(today)) }.map { it to dateText(it, format) },
            tag = "repeat-after-preview",
        )
        editor.rule.season != null -> PreviewCard(
            title = stringResource(R.string.repeat_season_previewTitle),
            lines = remember(editor, previewFrom) { editor.seasonPreview(previewFrom) }.map { it.first to seasonText(it) },
            tag = "repeat-preview",
        )
        else -> PreviewCard(
            title = stringResource(R.string.repeat_next5),
            lines = remember(editor, previewFrom) { editor.preview(previewFrom) }.map { it to dateText(it, format) },
            tag = "repeat-preview",
        )
    }
}

private fun dateText(day: String, format: DateFormatId): String = DateFormats.date(LocalDate.parse(day).atStartOfDay(), format)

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
private fun PreviewCard(title: String, lines: List<Pair<String, String>>, tag: String) {
    MarkedCard(Modifier.fillMaxWidth().testTag(tag), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = Space.x4, vertical = Space.x3)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.EventRepeat, contentDescription = null, tint = RemftTheme.colors.repeat.color, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Space.x2))
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(Space.x2))
            lines.forEach { (day, text) ->
                Text(
                    text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(vertical = 2.dp).testTag("$tag-$day"),
                )
            }
            if (lines.isEmpty()) {
                Text(
                    stringResource(R.string.repeat_noUpcoming),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SummaryBanner(sentence: String, rings: String) {
    val repeat = RemftTheme.colors.repeat
    Row(
        Modifier
            .fillMaxWidth()
            .background(repeat.container, MarkedShapes.small)
            .padding(horizontal = Space.x3, vertical = Space.x3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Repeat, contentDescription = null, tint = repeat.onContainer, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(Space.x2))
        Column(Modifier.weight(1f)) {
            Text(sentence, style = MaterialTheme.typography.bodyMedium, color = repeat.onContainer, modifier = Modifier.testTag("repeat-sentence"))
            Text(rings, style = MaterialTheme.typography.bodySmall, color = repeat.onContainer, modifier = Modifier.testTag("repeat-when"))
        }
    }
}

@Composable
private fun repeatChipColors(): SelectableChipColors {
    val repeat = RemftTheme.colors.repeat
    val scheme = MaterialTheme.colorScheme
    return FilterChipDefaults.filterChipColors(
        containerColor = Color.Transparent,
        labelColor = scheme.onSurfaceVariant,
        selectedContainerColor = repeat.container,
        selectedLabelColor = repeat.onContainer,
        selectedLeadingIconColor = repeat.onContainer,
    )
}

@Composable
private fun repeatChipBorder(selected: Boolean): BorderStroke =
    FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = selected,
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        selectedBorderColor = Color.Transparent,
    )

@Composable
private fun repeatSegmentColors(): SegmentedButtonColors {
    val repeat = RemftTheme.colors.repeat
    val scheme = MaterialTheme.colorScheme
    return SegmentedButtonDefaults.colors(
        activeContainerColor = repeat.container,
        activeContentColor = repeat.onContainer,
        activeBorderColor = scheme.outline,
        inactiveContainerColor = Color.Transparent,
        inactiveContentColor = scheme.onSurfaceVariant,
        inactiveBorderColor = scheme.outline,
    )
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
