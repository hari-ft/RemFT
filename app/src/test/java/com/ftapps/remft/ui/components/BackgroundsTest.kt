package com.ftapps.remft.ui.components

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.ui.theme.RemftTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackgroundsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun iconsDrawnStraightOnTheBackgroundUseTheThemeColour() {
        var icon = Color.Unspecified
        var expected = Color.Unspecified
        compose.setContent {
            RemftTheme {
                AppBackground {
                    icon = LocalContentColor.current
                    expected = MaterialTheme.colorScheme.onSurface
                }
            }
        }
        compose.waitForIdle()
        assertEquals(expected, icon)
    }
}
