package com.ftapps.remft.ui.repeat

import androidx.compose.runtime.saveable.SaverScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.repeat.EndType
import com.ftapps.remft.domain.repeat.MonthMode
import com.ftapps.remft.domain.repeat.RepeatBasis
import com.ftapps.remft.domain.repeat.RepeatEditor
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatSeason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay

@RunWith(AndroidJUnit4::class)
class RepeatFormTest {
    private val now = LocalDateTime.of(2026, 11, 20, 10, 0)

    private fun roundTrip(form: RepeatForm): RepeatForm {
        val scope = object : SaverScope {
            override fun canBeSaved(value: Any): Boolean = value is Serializable
        }
        val saved = with(RepeatForm.Saver) { scope.save(form) }
        return RepeatForm.Saver.restore(saved!!)!!
    }

    @Test
    fun everyChoiceIsKept() {
        val editor = RepeatEditor(
            anchor = LocalDate.of(2026, 11, 21),
            basis = RepeatBasis.Completion,
            freq = RepeatFreq.Yearly,
            interval = 4,
            weekdays = setOf("MO", "FR"),
            monthMode = MonthMode.NthWeekday,
            monthDays = setOf(3, LAST_DAY),
            months = setOf(2, 8),
            step = 3,
            ordinal = LAST_DAY,
            ordinalWeekday = "TU",
            afterDay = 17,
            afterWeekday = "WE",
            endType = EndType.Until,
            until = LocalDate.of(2027, 5, 6),
            count = 42,
            inSeason = true,
            season = RepeatSeason(MonthDay.of(12, 15), MonthDay.of(2, 29)),
            afterFreq = RepeatFreq.Weekly,
            afterInterval = 9,
        )
        val restored = roundTrip(RepeatForm(editor, LocalTime.of(6, 45), 30))
        assertEquals(editor, restored.editor)
        assertEquals(LocalTime.of(6, 45), restored.time)
        assertEquals(30, restored.remindBefore)
    }

    @Test
    fun aFreshFormWithoutAReminderOrEndDateIsKept() {
        val form = RepeatForm.open(RepeatTiming(null, LocalTime.of(11, 0), null, isUrgent = false), null, now)
        val restored = roundTrip(form)
        assertEquals(form.editor, restored.editor)
        assertNull(restored.editor.until)
        assertNull(restored.remindBefore)
    }
}
