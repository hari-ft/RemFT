package com.ftapps.remft.ui.shell

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    private fun show() {
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = HomeRoute) {
                composable<HomeRoute> { Box(Modifier.fillMaxSize().testTag("home")) }
                composable<SettingsRoute> { Box(Modifier.fillMaxSize().testTag("settings")) }
                composable<SettingsGeneralRoute> { Box(Modifier.fillMaxSize().testTag("general")) }
            }
        }
        compose.waitForIdle()
    }

    private fun open(route: Any): NavBackStackEntry {
        compose.runOnUiThread { nav.navigate(route) }
        compose.waitForIdle()
        return compose.runOnUiThread<NavBackStackEntry> { nav.currentBackStackEntry!! }
    }

    private fun onUi(back: NavHostController.() -> Boolean): Boolean = compose.runOnUiThread<Boolean> { nav.back() }

    @Test
    fun goingBackTwiceFromOneScreenLeavesItOnlyOnce() {
        show()
        val settings = open(SettingsRoute)
        val results = compose.runOnUiThread<List<Boolean>> { listOf(nav.goBack(settings), nav.goBack(settings)) }
        assertEquals(listOf(true, false), results)
        compose.onNodeWithTag("home").assertIsDisplayed()
    }

    @Test
    fun goingBackTwiceFromANestedScreenStopsAtTheOneBelow() {
        show()
        open(SettingsRoute)
        open(SettingsGeneralRoute)
        val results = compose.runOnUiThread<List<Boolean>> {
            listOf(nav.goBack(SettingsGeneralRoute::class), nav.goBack(SettingsGeneralRoute::class))
        }
        assertEquals(listOf(true, false), results)
        compose.onNodeWithTag("settings").assertIsDisplayed()
    }

    @Test
    fun theFirstScreenIsNeverRemoved() {
        show()
        val home = compose.runOnUiThread<NavBackStackEntry> { nav.currentBackStackEntry!! }
        assertEquals(false, onUi { goBack(home) })
        assertEquals(false, onUi { goBack(HomeRoute::class) })
        assertNotNull(compose.runOnUiThread<NavBackStackEntry?> { nav.currentBackStackEntry })
        compose.onNodeWithTag("home").assertIsDisplayed()
    }

    @Test
    fun aScreenThatClosesItselfWhilePausedStillCloses() {
        show()
        val settings = open(SettingsRoute)
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        assertEquals(true, onUi { goBack(settings) })
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.onNodeWithTag("home").assertIsDisplayed()
    }
}
