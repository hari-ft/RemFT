package com.ftapps.remft.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.settings.SettingKeys
import com.ftapps.remft.testing.TestTasks
import com.ftapps.remft.ui.components.CenteredList
import com.ftapps.remft.ui.components.SectionScaffold
import com.ftapps.remft.ui.tasks.LocalTasksEnvironment
import com.ftapps.remft.ui.theme.RemftTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w411dp-h900dp")
class SettingsLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private val tasks = TestTasks()

    @After
    fun tearDown() {
        tasks.close()
    }

    @Composable
    private fun FirstSection(tag: String, padding: PaddingValues) {
        CenteredList(padding, 400.dp) { item { Box(Modifier.size(10.dp).testTag(tag)) } }
    }

    private fun titleStyle(title: String): TextStyle {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(title, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single().layoutInput.style
    }

    @Test
    fun alarmPagesHaveTheSameBarAndFirstGapAsTheOtherSettingsPages() {
        compose.setContent {
            RemftTheme {
                Row {
                    Box(Modifier.weight(1f)) {
                        SectionScaffold(title = "General", onBack = {}) { FirstSection("general-first", it) }
                    }
                    Box(Modifier.weight(1f)) {
                        AlarmSettingsScaffold(title = "Alarms", onBack = {}) { FirstSection("alarms-first", it) }
                    }
                }
            }
        }
        assertEquals(compose.onNodeWithTag("general-first").getBoundsInRoot().top, compose.onNodeWithTag("alarms-first").getBoundsInRoot().top)
        assertEquals(titleStyle("General").fontSize, titleStyle("Alarms").fontSize)
        assertEquals(titleStyle("General").fontWeight, titleStyle("Alarms").fontWeight)
    }

    @Test
    fun theDividerStartsWhereTheRowTextStarts() {
        compose.setContent {
            RemftTheme {
                SettingsCard {
                    SettingsRow(Icons.Outlined.Tune, "First row", null, "row-first")
                    SettingsRow(Icons.Outlined.Tune, "Second row", null, "row-second")
                }
            }
        }
        val row = compose.onNodeWithTag("row-second").getBoundsInRoot()
        val text = compose.onNodeWithText("Second row", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(DividerInset.value, (text.left - row.left).value, 0.5f)
    }

    @Test
    @Config(qualifiers = "w804dp-h360dp-land")
    fun everyDateFormatCanBeReachedOnAShortScreen() {
        compose.setContent {
            RemftTheme {
                CompositionLocalProvider(LocalTasksEnvironment provides tasks.environment) { SettingsGeneralScreen(onBack = {}) }
            }
        }
        compose.onNodeWithTag("settings-date-format").performClick()
        compose.waitFor { compose.tagCount("date-format-dmy_long") == 1 }
        compose.onNodeWithTag("date-format-dmy_long").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitFor { runBlocking { tasks.settings.get(SettingKeys.DateFormat.name) } == "dmy_long" }
    }
}
