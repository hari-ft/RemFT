package com.ftapps.remft.ui.tasks

import android.os.Looper
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.repeat.RepeatFreq
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.settings.DateFormatId
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.testing.TestTasks
import com.ftapps.remft.ui.repeat.RepeatEditorContent
import com.ftapps.remft.ui.repeat.RepeatTiming
import com.ftapps.remft.ui.repeat.YearDayDialog
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h2400dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargeFontLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private val tasks = TestTasks()

    @After
    fun tearDown() {
        tasks.close()
    }

    private fun show(fontScale: Float, content: @Composable () -> Unit) {
        compose.setContent {
            RemftTheme {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, fontScale),
                    LocalTasksEnvironment provides tasks.environment,
                ) { content() }
            }
        }
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun layoutOf(node: SemanticsNode): TextLayoutResult? {
        val action = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: return null
        val results = mutableListOf<TextLayoutResult>()
        action(results)
        return results.firstOrNull()
    }

    private fun splitWords(): List<String> {
        val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
        val split = mutableListOf<String>()
        for (node in nodes) {
            val layout = layoutOf(node) ?: continue
            val text = layout.layoutInput.text.text
            for (line in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                if (end in 1 until text.length && text[end - 1].isLetterOrDigit() && text[end].isLetterOrDigit()) split += text
            }
        }
        return split
    }

    private fun ellipsized(text: String): Boolean {
        val nodes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()
        return nodes.mapNotNull(::layoutOf).filter { it.layoutInput.text.text == text }.any { it.isLineEllipsized(0) || it.lineCount > 1 }
    }

    private fun detail(fontScale: Float): String {
        val id = runBlocking {
            tasks.repository.create(
                TaskDraft(title = "Renew passport", priority = "medium", dueAt = Instant.parse("2026-11-22T04:30:00Z"), isUrgent = true),
            )
        }
        show(fontScale) { TaskDetailScreen(taskId = id, onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("priority-dropdown") == 1 }
        return id
    }

    @Test
    fun atNormalSizeStatusAndPrioritySitSideBySide() {
        detail(1f)
        val status = compose.onNodeWithTag("status-dropdown").getBoundsInRoot()
        val priority = compose.onNodeWithTag("priority-dropdown").getBoundsInRoot()
        assertEquals(status.top, priority.top)
        assertTrue(priority.left > status.right)
    }

    @Test
    fun atDoubleFontTheDetailStacksFieldsAndSplitsNoWord() {
        detail(2f)
        val status = compose.onNodeWithTag("status-dropdown").getBoundsInRoot()
        val priority = compose.onNodeWithTag("priority-dropdown").getBoundsInRoot()
        val medium = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull(::layoutOf).first { it.layoutInput.text.text == "Medium" }
        assertEquals(2f, medium.layoutInput.density.fontScale)
        assertTrue(priority.top >= status.bottom)
        assertFalse(ellipsized("Medium"))
        assertFalse(ellipsized("22/11/2026"))
        assertFalse(ellipsized("Add date"))
        assertEquals(emptyList<String>(), splitWords())
    }

    @Test
    fun atDoubleFontTheMonthCalendarKeepsLabelsAndNumbersInTheirCells() {
        show(2f) {
            MonthCalendar(
                today = LocalDate.of(2026, 11, 20),
                markedDays = setOf(LocalDate.of(2026, 11, 22)),
                selectedDay = null,
                onDaySelected = {},
                modifier = Modifier.width(320.dp),
            )
        }
        waitFor { compose.onAllNodesWithTagCount("month-calendar") == 1 }
        val cell = compose.onNodeWithTag("calendar-day-2026-11-20").getBoundsInRoot()
        for (day in 1..7) {
            val node = compose.onNodeWithTag("calendar-weekday-$day", useUnmergedTree = true)
            val layout = layoutOf(node.fetchSemanticsNode())!!
            assertEquals(1, layout.lineCount)
            assertTrue("${layout.layoutInput.text}", layout.multiParagraph.intrinsics.maxIntrinsicWidth <= layout.layoutInput.constraints.maxWidth)
            val bounds = node.getBoundsInRoot()
            assertTrue("weekday $day ${bounds.right - bounds.left} vs ${cell.right - cell.left}", bounds.right - bounds.left <= cell.right - cell.left)
        }
        assertEquals(emptyList<String>(), splitWords())
        val visual = calendarDayNumberSize(2f).value * 2f
        assertTrue(visual <= 13f * CalendarMaxFontScale + 0.01f)
        assertEquals(13f, calendarDayNumberSize(1f).value)
    }

    @Test
    fun theTaskPageRowIconsShareOneColumn() {
        detail(1f)
        val tags = listOf("urgent-switch-icon", "mute-alarms-icon", "due-row-icon", "remind-row-icon", "repeat-switch-icon")
        waitFor { tags.all { compose.onAllNodes(hasTestTag(it), useUnmergedTree = true).fetchSemanticsNodes().size == 1 } }
        val centres = tags.map { tag ->
            val bounds = compose.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot()
            tag to (bounds.left + bounds.right) / 2
        }
        val first = centres.first().second
        centres.forEach { (tag, centre) -> assertEquals(tag, first.value, centre.value, 0.5f) }
    }

    private fun assertLabelsShareOneColumn() {
        val labels = listOf("Due", "Remind", "Urgent alarm", "Repeat")
        waitFor { labels.all { compose.onAllNodes(hasText(it), useUnmergedTree = true).fetchSemanticsNodes().size == 1 } }
        val lefts = labels.map { label ->
            label to compose.onNode(hasText(label), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        }
        val pixel = compose.density.density
        lefts.forEach { (label, left) -> assertEquals(label, lefts.last().second, left, pixel / 2) }
    }

    @Test
    fun theTaskPageRowLabelsShareOneColumn() {
        detail(1f)
        assertLabelsShareOneColumn()
    }

    @Test
    fun theCreateSheetRowLabelsShareOneColumn() {
        show(1f) { TaskCreateSheet(onDismiss = {}, initialDue = LocalDateTime.of(2026, 11, 21, 10, 0)) }
        assertLabelsShareOneColumn()
    }

    private fun repeatEditor(fontScale: Float) = show(fontScale) {
        RepeatEditorContent(
            timing = RepeatTiming(LocalDate.of(2026, 11, 21), LocalTime.of(10, 0), 0, isUrgent = true),
            initial = RepeatRule(RepeatFreq.Weekly),
            format = DateFormatId.System,
            now = LocalDateTime.of(2026, 11, 20, 10, 0),
            onCancel = {},
            onSave = {},
        )
    }

    private fun textIn(tag: String): TextLayoutResult = compose.onAllNodes(
        hasAnyAncestor(hasTestTag(tag)) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult),
        useUnmergedTree = true,
    ).fetchSemanticsNodes().mapNotNull(::layoutOf).single()

    private fun assertFits(tag: String) {
        val layout = textIn(tag)
        assertTrue(tag, layout.multiParagraph.maxIntrinsicWidth <= layout.layoutInput.constraints.maxWidth)
    }

    private fun assertWeekdaysFit(fontScale: Float) {
        repeatEditor(fontScale)
        listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU").forEach { assertFits("repeat-weekday-$it") }
        compose.onNodeWithTag("repeat-preset-yearly").performScrollTo().performClick()
        compose.onNodeWithTag("repeat-row-on").performScrollTo().performClick()
        compose.waitForIdle()
        (1..12).forEach { assertFits("repeat-month-$it") }
    }

    @Test
    @Config(qualifiers = "w360dp-h2400dp")
    fun aLittleLargerFontKeepsRepeatWeekdaysAndMonthsWhole() = assertWeekdaysFit(1.3f)

    @Test
    @Config(qualifiers = "w360dp-h2400dp")
    fun atDoubleFontRepeatWeekdaysAndMonthsStayWhole() = assertWeekdaysFit(2f)

    @Test
    @Config(qualifiers = "w360dp-h2400dp", fontScale = 2f)
    fun atDoubleFontTheMonthsOfTheYearDayDialogStayWhole() {
        show(2f) { YearDayDialog("From", MonthDay.of(9, 30), "year-day", onDismiss = {}, onPicked = {}) }
        waitFor { compose.onAllNodesWithTagCount("year-day-dialog") == 1 }
        assertEquals(2f, textIn("year-day-month-9").layoutInput.density.fontScale)
        (1..12).forEach { assertFits("year-day-month-$it") }
    }

    private val monthModes = listOf("repeat-mode-MonthDay", "repeat-mode-NthWeekday", "repeat-mode-AfterDay")
    private val endChoices = listOf("repeat-end-never", "repeat-end-until", "repeat-end-count")

    private fun monthlyEditor(fontScale: Float) {
        repeatEditor(fontScale)
        compose.onNodeWithTag("repeat-preset-monthly").performScrollTo().performClick()
        compose.onNodeWithTag("repeat-row-on").performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test
    @Config(qualifiers = "w360dp-h2400dp")
    fun atNormalSizeTheRepeatChoicesStayOnOneLine() {
        monthlyEditor(1f)
        monthModes.forEach { assertEquals(it, 1, textIn(it).lineCount) }
        compose.onNodeWithTag("repeat-row-ends").performScrollTo().performClick()
        compose.waitForIdle()
        endChoices.forEach { assertEquals(it, 1, textIn(it).lineCount) }
    }

    @Test
    @Config(qualifiers = "w360dp-h2400dp")
    fun whenARepeatChoiceWrapsItsNeighboursGrowWithIt() {
        monthlyEditor(1.8f)
        assertTrue(monthModes.map { textIn(it).lineCount }.toSet().size > 1)
        val heights = monthModes.map { compose.onNodeWithTag(it).fetchSemanticsNode().size.height }
        assertEquals(listOf(heights.first(), heights.first(), heights.first()), heights)
    }

    @Test
    @Config(qualifiers = "w360dp-h2400dp")
    fun atALargerFontTheNthWeekdayChoicesKeepTheirWordsWhole() = assertNthWeekdayChoicesWhole(1.6f)

    @Test
    @Config(qualifiers = "w360dp-h2400dp")
    fun atDoubleFontTheNthWeekdayChoicesKeepTheirWordsWhole() = assertNthWeekdayChoicesWhole(2f)

    private fun assertNthWeekdayChoicesWhole(fontScale: Float) {
        monthlyEditor(fontScale)
        compose.onNodeWithTag("repeat-mode-NthWeekday").performScrollTo().performClick()
        compose.waitForIdle()
        val which = compose.onNodeWithTag("repeat-ordinal").getBoundsInRoot()
        val weekday = compose.onNodeWithTag("repeat-ordinal-weekday").getBoundsInRoot()
        assertTrue(weekday.top >= which.bottom)
        assertEquals(emptyList<String>(), splitWords())
    }

    @Test
    fun atALargeFontNoneOfTheTaskPageSwitchesKeepsItsIcon() {
        detail(1.6f)
        listOf("urgent-switch-icon", "mute-alarms-icon", "repeat-switch-icon").forEach { tag ->
            assertEquals(tag, 0, compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size)
        }
    }

    private fun homeDate(fontScale: Float): SemanticsNode {
        show(fontScale) { HomeTasksScreen(bottomPadding = 0.dp, onOpenSettings = {}, onOpenTask = {}) }
        waitFor {
            val nodes = compose.onAllNodes(hasTestTag("home-date")).fetchSemanticsNodes()
            nodes.size == 1 && nodes.single().config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString().isNotEmpty()
        }
        return compose.onNodeWithTag("home-date").fetchSemanticsNode()
    }

    @Test
    @Config(qualifiers = "w360dp-h2400dp")
    fun atDoubleFontTheHomeDateFitsOnOneLineAndTalkBackStillHearsTheFullDate() {
        val node = homeDate(2f)
        val layout = layoutOf(node)!!
        assertEquals(1, layout.lineCount)
        assertFalse(layout.isLineEllipsized(0))
        assertTrue(layout.multiParagraph.maxIntrinsicWidth <= layout.layoutInput.constraints.maxWidth)
        val shown = layout.layoutInput.text.text
        assertTrue(shown, shown.endsWith("20 Nov"))
        assertEquals(listOf("Friday, 20 Nov"), node.config.getOrNull(SemanticsProperties.ContentDescription))
    }

    @Test
    @Config(qualifiers = "w360dp-h2400dp")
    fun atNormalSizeTheHomeDateShowsTheFullWeekday() {
        val node = homeDate(1f)
        assertEquals("Friday, 20 Nov", layoutOf(node)!!.layoutInput.text.text)
        assertEquals(null, node.config.getOrNull(SemanticsProperties.ContentDescription))
    }
}
