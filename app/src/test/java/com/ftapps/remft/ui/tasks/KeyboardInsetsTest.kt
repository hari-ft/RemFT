package com.ftapps.remft.ui.tasks

import android.os.Looper
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.testing.TestTasks
import com.ftapps.remft.ui.shell.BottomBarClearance
import com.ftapps.remft.ui.theme.RemftTheme
import com.ftapps.remft.ui.theme.Sizes
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h640dp")
class KeyboardInsetsTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val tasks = TestTasks()

    @After
    fun tearDown() {
        tasks.close()
    }

    private fun show(content: @Composable () -> Unit) {
        compose.setContent {
            RemftTheme {
                CompositionLocalProvider(LocalTasksEnvironment provides tasks.environment) { content() }
            }
        }
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
    }

    private fun pixels(dp: Float): Int = (dp * compose.activity.resources.displayMetrics.density).toInt()

    private fun applyInsets(navigation: Float, keyboard: Float) {
        val content = compose.activity.findViewById<ViewGroup>(android.R.id.content)
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, pixels(navigation)))
            .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, pixels(keyboard)))
            .setVisible(WindowInsetsCompat.Type.ime(), keyboard > 0)
            .build()
        compose.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(content, insets) }
        compose.waitForIdle()
    }

    private fun assertClear(what: String, bottom: Float, covered: Float) {
        val limit = compose.onRoot().fetchSemanticsNode().size.height - pixels(covered)
        assertTrue("$what ends at $bottom, only $limit is free", bottom <= limit + 1)
    }

    @Test
    fun theNewChecklistItemFieldScrollsAboveTheKeyboard() {
        val id = runBlocking { tasks.repository.create(TaskDraft(title = "Trip")) }
        show { TaskDetailScreen(taskId = id, onBack = {}) }
        waitFor { compose.onAllNodesWithTagCount("checklist-add") == 1 }
        applyInsets(navigation = 24f, keyboard = 300f)
        val field = compose.onNodeWithTag("checklist-add").performScrollTo().fetchSemanticsNode()
        assertClear("The field", field.positionInRoot.y + field.size.height, 300f)
    }

    private fun lastThoughtBottom(ids: List<String>): Float {
        compose.onNodeWithTag("inbox-list").performScrollToIndex(ids.size)
        compose.waitForIdle()
        return ids.flatMap { compose.onAllNodesWithTag("capture-row-$it").fetchSemanticsNodes() }
            .maxOf { it.positionInRoot.y + it.size.height }
    }

    @Test
    fun theLastInboxThoughtScrollsAboveTheBottomBarAndTheKeyboard() {
        val ids = runBlocking { (1..20).map { tasks.repository.create(TaskDraft(title = "Thought $it", status = "inbox")) } }
        show { InboxTasksScreen(bottomPadding = BottomBarClearance, onOpenSettings = {}) }
        waitFor { ids.any { compose.onAllNodesWithTagCount("capture-row-$it") == 1 } }
        applyInsets(navigation = 48f, keyboard = 0f)
        assertClear("The last thought", lastThoughtBottom(ids), Sizes.navBarHeight.value + 48f)
        applyInsets(navigation = 48f, keyboard = 300f)
        assertClear("The last thought", lastThoughtBottom(ids), 300f)
    }
}
