package com.ftapps.remft.ui.tasks

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import com.ftapps.remft.ui.components.PreviewSurface
import com.ftapps.remft.ui.components.RemftDatePicker
import com.ftapps.remft.ui.components.RemftTimePickerDialog
import com.ftapps.remft.ui.components.RemftIconButton
import com.ftapps.remft.ui.components.RemftTextButton
import com.ftapps.remft.ui.theme.MarkedShapes
import com.ftapps.remft.ui.theme.RemftTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ftapps.remft.R
import com.ftapps.remft.domain.settings.DateFormatId
import com.ftapps.remft.domain.tasks.DateInput
import com.ftapps.remft.domain.tasks.DefaultTime
import com.ftapps.remft.domain.text.fill
import com.ftapps.remft.domain.time.DateFormats
import com.ftapps.remft.ui.theme.Sizes
import com.ftapps.remft.ui.theme.Space
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.unit.Dp

private val ListItemGap = 16.dp

fun Instant.toLocal(zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(this, zone)

fun LocalDateTime.toInstant(zone: ZoneId): Instant = atZone(zone).toInstant()

@Composable
fun DateTimeField(
    tag: String,
    label: String,
    icon: ImageVector,
    value: LocalDateTime?,
    now: () -> LocalDateTime,
    onChanged: (LocalDateTime?) -> Unit,
    modifier: Modifier = Modifier,
    onTimeChanged: ((LocalDateTime) -> Unit)? = null,
    deadline: LocalDateTime? = null,
    anchor: LocalDateTime? = null,
    clearDescription: String? = null,
    leadingInset: Dp? = null,
) {
    val format = rememberDateFormat()
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    val localAnchor = anchor ?: deadline
    val dateText = value?.let { DateFormats.date(it, format) } ?: stringResource(R.string.dateField_addDate)
    val timeText = value?.let { DateFormats.time(it, format) } ?: stringResource(R.string.dateField_addTime)
    val afterDeadline = value != null && deadline != null && value.isAfter(deadline)
    DateTimeFieldContent(
        tag = tag,
        label = label,
        icon = icon,
        dateText = dateText,
        timeText = timeText,
        isSet = value != null,
        afterDeadline = afterDeadline,
        clearDescription = clearDescription ?: stringResource(R.string.task_clearField).fill("field" to label),
        onClear = { onChanged(null) },
        onPickDate = { pickingDate = true },
        onPickTime = { pickingTime = true },
        modifier = modifier,
        leadingInset = leadingInset,
    )
    if (pickingDate) {
        val at = now()
        TaskDatePickerDialog(
            initial = DateInput.initialPickerDate(value, localAnchor, at),
            first = DateInput.pickerFirstDate(at),
            last = DateInput.pickerLastDate(at),
            format = format,
            onDismiss = { pickingDate = false },
            onPicked = { date ->
                pickingDate = false
                onChanged(DateInput.withDate(value, date, deadline, now()))
            },
        )
    }
    if (pickingTime) {
        val at = now()
        TaskTimePickerDialog(
            initial = (value ?: DefaultTime.instant(at)).toLocalTime(),
            is24Hour = DateFormats.spec(format).uses24HourClock,
            onDismiss = { pickingTime = false },
            onPicked = { time ->
                pickingTime = false
                val picked = DateInput.withTime(value, time, localAnchor, now())
                (onTimeChanged ?: onChanged)(picked)
            },
        )
    }
}

@Composable
fun DateTimeFieldContent(
    tag: String,
    label: String,
    icon: ImageVector,
    dateText: String,
    timeText: String,
    isSet: Boolean,
    afterDeadline: Boolean,
    clearDescription: String,
    onClear: () -> Unit,
    onPickDate: () -> Unit,
    onPickTime: () -> Unit,
    modifier: Modifier = Modifier,
    leadingInset: Dp? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.testTag(tag)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            val tint = if (isSet) scheme.primary else scheme.onSurfaceVariant
            if (leadingInset == null) {
                Icon(icon, contentDescription = null, tint = tint)
            } else {
                Spacer(Modifier.width(leadingInset))
                Box(Modifier.size(Sizes.avatar + 4.dp).testTag("$tag-icon"), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = tint)
                }
            }
            Spacer(Modifier.width(if (leadingInset == null) Space.x4 else ListItemGap))
            Text(label, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface, modifier = Modifier.weight(1f))
            if (isSet) {
                RemftIconButton(
                    label = clearDescription,
                    onClick = onClear,
                    colors = IconButtonDefaults.iconButtonColors(contentColor = scheme.onSurfaceVariant),
                    modifier = Modifier.testTag("$tag-clear"),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = clearDescription)
                }
            }
        }
        Spacer(Modifier.size(Space.x2))
        SideBySideOrStacked(gap = Space.x2, modifier = Modifier.fillMaxWidth()) {
            PartButton(
                text = dateText,
                isSet = isSet,
                icon = Icons.Outlined.CalendarToday,
                description = stringResource(R.string.dateField_dateOf).fill("field" to label),
                tag = "$tag-date",
                onClick = onPickDate,
            )
            PartButton(
                text = timeText,
                isSet = isSet,
                icon = Icons.Outlined.Schedule,
                description = stringResource(R.string.dateField_timeOf).fill("field" to label),
                tag = "$tag-time",
                onClick = onPickTime,
            )
        }
        if (afterDeadline) {
            val warning = RemftTheme.colors.warning
            Row(
                Modifier
                    .padding(top = Space.x2)
                    .fillMaxWidth()
                    .background(warning.container, MarkedShapes.small)
                    .padding(horizontal = Space.x3, vertical = Space.x2)
                    .testTag("$tag-after-deadline"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = warning.onContainer, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Space.x2))
                Text(
                    stringResource(R.string.dateField_afterDeadline),
                    style = MaterialTheme.typography.bodySmall,
                    color = warning.onContainer,
                )
            }
        }
    }
}

@Composable
private fun PartButton(
    text: String,
    isSet: Boolean,
    icon: ImageVector,
    description: String,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        shape = MarkedShapes.pill,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (isSet) RemftTheme.tonal.level2 else Color.Transparent,
            contentColor = if (isSet) scheme.onSurface else scheme.primary,
        ),
        border = if (isSet) null else BorderStroke(1.dp, scheme.outline),
        modifier = modifier.heightIn(min = Sizes.button + 4.dp).semantics { contentDescription = "$description, $text" }.testTag(tag),
        contentPadding = PaddingValues(horizontal = Space.x3),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(Space.x2))
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (isSet) FontWeight.SemiBold else null,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

fun pickerLocale(format: DateFormatId): Locale {
    val pattern = DateInput.pickerPattern(format)
    val region = when {
        !pattern.dayFirst -> "US"
        pattern.compact.startsWith("yyyy") -> "SE"
        pattern.compact.contains('.') -> "CH"
        else -> "GB"
    }
    return Locale.Builder()
        .setLanguage("en")
        .setRegion(region)
        .setUnicodeLocaleKeyword("fw", "mon")
        .build()
}

@OptIn(ExperimentalMaterial3Api::class)
private fun datePickerSaver(open: (Long?, Long?, DisplayMode) -> DatePickerState): Saver<DatePickerState, Any> = listSaver<DatePickerState, Any?>(
    save = { listOf(it.selectedDateMillis, it.displayedMonthMillis, it.displayMode == DisplayMode.Input) },
    restore = { open(it[0] as Long?, it[1] as Long?, if (it[2] == true) DisplayMode.Input else DisplayMode.Picker) },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberDayPickerState(initial: LocalDate, first: LocalDate, last: LocalDate, format: DateFormatId): DatePickerState {
    val from = minOf(first, initial)
    val to = maxOf(last, initial)
    val open: (Long?, Long?, DisplayMode) -> DatePickerState = { selected, month, mode ->
        DatePickerState(
            locale = pickerLocale(format),
            initialSelectedDateMillis = selected,
            initialDisplayedMonthMillis = month,
            yearRange = from.year..to.year,
            initialDisplayMode = mode,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    val day = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()
                    return !day.isBefore(from) && !day.isAfter(to)
                }

                override fun isSelectableYear(year: Int): Boolean = year in from.year..to.year
            },
        )
    }
    return rememberSaveable(saver = datePickerSaver(open)) {
        val day = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        open(day, day, DisplayMode.Picker)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDatePickerDialog(
    initial: LocalDate,
    first: LocalDate,
    last: LocalDate,
    format: DateFormatId,
    onDismiss: () -> Unit,
    onPicked: (LocalDate) -> Unit,
) {
    val state = rememberDayPickerState(initial, first, last, format)
    val colors = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            RemftTextButton(
                stringResource(R.string.tasks_pickerOk),
                onClick = {
                    val millis = state.selectedDateMillis
                    if (millis == null) onDismiss() else onPicked(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
                },
                modifier = Modifier.testTag("date-picker-ok"),
            )
        },
        dismissButton = {
            RemftTextButton(stringResource(R.string.common_cancel), onClick = onDismiss)
        },
        shape = MarkedShapes.large,
        colors = colors,
    ) {
        RemftDatePicker(state = state, format = format, colors = colors)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskTimePickerDialog(
    initial: LocalTime,
    is24Hour: Boolean,
    onDismiss: () -> Unit,
    onPicked: (LocalTime) -> Unit,
) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = is24Hour)
    RemftTimePickerDialog(
        state = state,
        onDismissRequest = onDismiss,
        confirmButton = {
            RemftTextButton(
                stringResource(R.string.tasks_pickerOk),
                onClick = { onPicked(LocalTime.of(state.hour, state.minute)) },
                modifier = Modifier.testTag("time-picker-ok"),
            )
        },
        dismissButton = {
            RemftTextButton(stringResource(R.string.common_cancel), onClick = onDismiss)
        },
    )
}

@Preview(name = "Date and time field light")
@Composable
private fun DateTimeFieldLightPreview() {
    RemftTheme(darkTheme = false) { DateTimeFieldPreviewContent() }
}

@Preview(name = "Date and time field dark")
@Composable
private fun DateTimeFieldDarkPreview() {
    RemftTheme(darkTheme = true) { DateTimeFieldPreviewContent() }
}

@Composable
private fun DateTimeFieldPreviewContent() {
    PreviewSurface {
        Column(verticalArrangement = Arrangement.spacedBy(Space.x3)) {
            DateTimeFieldContent(
                tag = "preview-due",
                label = "Due",
                icon = Icons.Outlined.CalendarToday,
                dateText = "Sun, 22 Nov 2026",
                timeText = "6:30 pm",
                isSet = true,
                afterDeadline = false,
                clearDescription = "Clear due",
                onClear = {},
                onPickDate = {},
                onPickTime = {},
            )
            DateTimeFieldContent(
                tag = "preview-remind",
                label = "Remind",
                icon = Icons.Outlined.Schedule,
                dateText = "Add date",
                timeText = "Add time",
                isSet = false,
                afterDeadline = false,
                clearDescription = "Clear reminder",
                onClear = {},
                onPickDate = {},
                onPickTime = {},
            )
            DateTimeFieldContent(
                tag = "preview-late",
                label = "Remind",
                icon = Icons.Outlined.Schedule,
                dateText = "Mon, 23 Nov 2026",
                timeText = "9:00 am",
                isSet = true,
                afterDeadline = true,
                clearDescription = "Clear reminder",
                onClear = {},
                onPickDate = {},
                onPickTime = {},
            )
        }
    }
}
