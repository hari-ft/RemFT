package com.ftapps.remft.ui.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.ui.theme.RemftTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LicencesSheetTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theLastLicenceCanBeReachedWhenTheListDoesNotFit() {
        var opened: FontLicence? = null
        compose.setContent {
            RemftTheme { Box(Modifier.height(180.dp)) { FontLicencesList(onOpen = { opened = it }) } }
        }
        compose.onNodeWithTag("licence-jetbrains").performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(FontLicence.JetBrains, opened)
    }
}
