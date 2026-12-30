package com.ftapps.remft.ui.repeat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ftapps.remft.R
import com.ftapps.remft.domain.repeat.RepeatWeekdays
import com.ftapps.remft.ui.components.PreviewSurface
import com.ftapps.remft.ui.components.RemftDialog
import com.ftapps.remft.ui.components.RemftTextButton
import com.ftapps.remft.ui.components.stringFilled
import com.ftapps.remft.ui.tasks.CalendarMaxFontScale
import com.ftapps.remft.ui.tasks.cappedSize
import com.ftapps.remft.ui.theme.MarkedShapes
import com.ftapps.remft.ui.theme.RemftTheme
import com.ftapps.remft.ui.theme.Sizes
import com.ftapps.remft.ui.theme.Space
import java.time.DayOfWeek
import java.time.Month
import java.time.MonthDay
import java.time.format.TextStyle
import java.util.Locale

const val LAST_DAY = -1

private const val DAYS_PER_ROW = 7
private const val MONTHS_PER_ROW = 6

fun shortMonth(month: Int): String = Month.of(month).getDisplayName(TextStyle.SHORT, Locale.ENGLISH)

private fun fullMonth(month: Int): String = Month.of(month).getDisplayName(TextStyle.FULL, Locale.ENGLISH)

@Composable
private fun GridCell(text: String, description: String, selected: Boolean, role: Role, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val repeat = RemftTheme.colors.repeat
    Box(
        modifier
            .heightIn(min = Sizes.touchTarget)
            .clip(MarkedShapes.pill)
            .selectable(selected = selected, role = role, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .sizeIn(minWidth = 34.dp, minHeight = 34.dp)
                .background(if (selected) repeat.color else Color.Transparent, MarkedShapes.pill)
                .padding(horizontal = 3.dp),
            contentAlignment = Alignment.Center,
        ) {
            val label = MaterialTheme.typography.labelLarge
            Text(
                text,
                style = label.copy(
                    fontSize = cappedSize(label.fontSize, CalendarMaxFontScale),
                    lineHeight = cappedSize(label.lineHeight, CalendarMaxFontScale),
                ),
                color = if (selected) repeat.onColor else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
fun WeekdayRow(selected: Set<String>, onTap: (String) -> Unit, tag: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth()) {
        RepeatWeekdays.forEachIndexed { index, code ->
            val day = DayOfWeek.of(index + 1)
            GridCell(
                text = day.getDisplayName(TextStyle.SHORT, Locale.ENGLISH),
                description = day.getDisplayName(TextStyle.FULL, Locale.ENGLISH),
                selected = code in selected,
                role = Role.Checkbox,
                onClick = { onTap(code) },
                modifier = Modifier.weight(1f).testTag("$tag-$code"),
            )
        }
    }
}

@Composable
fun MonthGrid(selected: Set<Int>, onTap: (Int) -> Unit, tag: String, modifier: Modifier = Modifier, role: Role = Role.Checkbox) {
    Column(modifier.fillMaxWidth()) {
        (1..12).chunked(MONTHS_PER_ROW).forEach { months ->
            Row(Modifier.fillMaxWidth()) {
                months.forEach { month ->
                    GridCell(
                        text = shortMonth(month),
                        description = fullMonth(month),
                        selected = month in selected,
                        role = role,
                        onClick = { onTap(month) },
                        modifier = Modifier.weight(1f).testTag("$tag-$month"),
                    )
                }
            }
        }
    }
}

@Composable
fun DayGrid(
    selected: Set<Int>,
    onTap: (Int) -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
    days: Int = 31,
    offerLastDay: Boolean = true,
    role: Role = Role.Checkbox,
) {
    val lastDay = stringResource(R.string.repeat_day_last)
    Column(modifier.fillMaxWidth()) {
        (1..days).chunked(DAYS_PER_ROW).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { day ->
                    GridCell(
                        text = "$day",
                        description = stringFilled(R.string.repeat_day_a11y, "n" to day),
                        selected = day in selected,
                        role = role,
                        onClick = { onTap(day) },
                        modifier = Modifier.weight(1f).testTag("$tag-$day"),
                    )
                }
                val free = DAYS_PER_ROW - week.size
                if (free > 0 && offerLastDay) {
                    GridCell(
                        text = lastDay,
                        description = lastDay,
                        selected = LAST_DAY in selected,
                        role = role,
                        onClick = { onTap(LAST_DAY) },
                        modifier = Modifier.weight(free.toFloat()).testTag("$tag-last"),
                    )
                } else if (free > 0) {
                    Spacer(Modifier.weight(free.toFloat()))
                }
            }
        }
    }
}

@Composable
fun YearDayDialog(title: String, initial: MonthDay, tag: String, onDismiss: () -> Unit, onPicked: (MonthDay) -> Unit) {
    var month by rememberSaveable { mutableIntStateOf(initial.monthValue) }
    var day by rememberSaveable { mutableIntStateOf(initial.dayOfMonth) }
    RemftDialog(
        onDismissRequest = onDismiss,
        title = title,
        modifier = Modifier.testTag("$tag-dialog"),
        confirmButton = {
            RemftTextButton(
                stringResource(R.string.tasks_pickerOk),
                onClick = { onPicked(MonthDay.of(month, day)) },
                modifier = Modifier.testTag("$tag-ok"),
            )
        },
        dismissButton = { RemftTextButton(stringResource(R.string.common_cancel), onClick = onDismiss) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                MonthGrid(
                    selected = setOf(month),
                    onTap = {
                        month = it
                        day = minOf(day, Month.of(it).maxLength())
                    },
                    tag = "$tag-month",
                    role = Role.RadioButton,
                )
                Spacer(Modifier.height(Space.x2))
                DayGrid(
                    selected = setOf(day),
                    onTap = { day = it },
                    tag = "$tag-day",
                    days = Month.of(month).maxLength(),
                    offerLastDay = false,
                    role = Role.RadioButton,
                )
            }
        },
    )
}

@Preview(name = "Repeat pickers light")
@Composable
private fun RepeatPickersLightPreview() {
    RemftTheme(darkTheme = false) { RepeatPickersPreviewContent() }
}

@Preview(name = "Repeat pickers dark")
@Composable
private fun RepeatPickersDarkPreview() {
    RemftTheme(darkTheme = true) { RepeatPickersPreviewContent() }
}

@Composable
private fun RepeatPickersPreviewContent() {
    PreviewSurface {
        Column {
            WeekdayRow(setOf("MO", "WE", "FR"), {}, "preview-weekday")
            MonthGrid(setOf(1, 7), {}, "preview-month")
            DayGrid(setOf(1, 15, LAST_DAY), {}, "preview-day")
        }
    }
}
