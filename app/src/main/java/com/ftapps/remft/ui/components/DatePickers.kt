package com.ftapps.remft.ui.components

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerColors
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerFormatter
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.ftapps.remft.domain.settings.DateFormatId
import com.ftapps.remft.domain.time.DateFormats
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
private class SettingDateFormatter(
    private val format: DateFormatId,
    private val spoken: DatePickerFormatter = DatePickerDefaults.dateFormatter(),
) : DatePickerFormatter by spoken {
    override fun formatDate(dateMillis: Long?, locale: Locale, forContentDescription: Boolean): String? {
        if (dateMillis == null || forContentDescription) return spoken.formatDate(dateMillis, locale, forContentDescription)
        return DateFormats.date(LocalDateTime.ofInstant(Instant.ofEpochMilli(dateMillis), ZoneOffset.UTC), format)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemftDatePicker(state: DatePickerState, format: DateFormatId, colors: DatePickerColors, modifier: Modifier = Modifier) {
    DatePicker(
        state = state,
        modifier = modifier,
        dateFormatter = remember(format) { SettingDateFormatter(format) },
        colors = colors,
    )
}
