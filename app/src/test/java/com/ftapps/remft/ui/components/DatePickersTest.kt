package com.ftapps.remft.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.settings.DateFormatId
import com.ftapps.remft.domain.tasks.DateInput
import com.ftapps.remft.ui.tasks.TaskDatePickerDialog
import com.ftapps.remft.ui.tasks.onAllNodesWithTextCount
import com.ftapps.remft.ui.tasks.pickerLocale
import com.ftapps.remft.ui.theme.RemftTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.chrono.IsoChronology
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.time.temporal.WeekFields
import java.util.Locale

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "en-rUS-w411dp-h1200dp")
class DatePickersTest {
    @get:Rule
    val compose = createComposeRule()

    private val headings = mapOf(
        DateFormatId.System to "24/11/2026",
        DateFormatId.DmyDot to "24.11.2026",
        DateFormatId.DmySlash to "24/11/2026",
        DateFormatId.Mdy12h to "11/24/2026",
        DateFormatId.Iso to "2026-11-24",
        DateFormatId.DmyLong to "24 November 2026",
    )

    private fun typedPattern(locale: Locale): String =
        DateTimeFormatterBuilder.getLocalizedDateTimePattern(FormatStyle.SHORT, null, IsoChronology.INSTANCE, locale)
            .replace(Regex("d+"), "dd")
            .replace(Regex("M+"), "MM")
            .replace(Regex("y+"), "yyyy")

    @Test
    fun theHeadingFollowsTheDateFormatSetting() {
        assertEquals(DateFormatId.entries.toSet(), headings.keys)
        var format by mutableStateOf(DateFormatId.System)
        var picked: LocalDate? = null
        val day = LocalDate.of(2026, 11, 24)
        compose.setContent {
            RemftTheme {
                TaskDatePickerDialog(
                    initial = day,
                    first = LocalDate.of(2026, 1, 1),
                    last = LocalDate.of(2027, 12, 31),
                    format = format,
                    onDismiss = {},
                    onPicked = { picked = it },
                )
            }
        }
        headings.forEach { (id, heading) ->
            compose.runOnIdle { format = id }
            compose.waitForIdle()
            assertEquals("$id", 1, compose.onAllNodesWithTextCount(heading))
            assertEquals("$id", 0, compose.onAllNodesWithTextCount("Nov 24, 2026"))
        }
        compose.onNodeWithTag("date-picker-ok").performClick()
        compose.waitForIdle()
        assertEquals(day, picked)
    }

    @Test
    fun typedDatesUseTheOrderAndSignsOfTheSetting() {
        DateFormatId.entries.forEach { id ->
            val locale = pickerLocale(id)
            val wanted = DateInput.pickerPattern(id).compact
            assertEquals("$id", wanted.filter(Char::isLetter), typedPattern(locale).filter(Char::isLetter))
            if (id == DateFormatId.DmyDot) assertEquals("CH", locale.country) else assertEquals("$id", wanted, typedPattern(locale))
            assertEquals("$id", DayOfWeek.MONDAY, WeekFields.of(locale).firstDayOfWeek)
        }
    }
}
