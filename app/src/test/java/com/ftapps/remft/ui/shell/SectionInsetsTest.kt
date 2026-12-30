package com.ftapps.remft.ui.shell

import androidx.compose.ui.unit.dp
import com.ftapps.remft.ui.theme.Sizes
import com.ftapps.remft.ui.theme.Space
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SectionInsetsTest {
    private val gestureBar = 24.dp
    private val buttonBar = 48.dp
    private val keyboard = 300.dp

    @Test
    fun theBottomBarAndTheNavigationInsetAreBothKeptClear() {
        assertEquals(Sizes.navBarHeight + buttonBar, coveredBottom(hasBottomBar = true, buttonBar, 0.dp))
        assertEquals(gestureBar, coveredBottom(hasBottomBar = false, gestureBar, 0.dp))
    }

    @Test
    fun anOpenKeyboardReplacesTheBarsInsteadOfAddingToThem() {
        assertEquals(keyboard, coveredBottom(hasBottomBar = true, buttonBar, keyboard))
        assertEquals(keyboard, coveredBottom(hasBottomBar = false, buttonBar, keyboard))
    }

    @Test
    fun theLastRowOfAListEndsAboveTheAddButton() {
        listOf(0.dp, gestureBar, buttonBar).forEach { inset ->
            val buttonTop = inset + BottomBarClearance + Space.x4 + Sizes.fab
            assertTrue("$inset", bottomPaddingUnderFab(BottomBarClearance, inset, 0.dp) >= buttonTop)
        }
    }

    @Test
    fun theLastRowOfAListEndsAboveTheKeyboard() {
        assertTrue(bottomPaddingUnderFab(BottomBarClearance, buttonBar, keyboard) >= keyboard)
    }
}
