package com.ftapps.remft.ui.quickadd

import android.os.Bundle
import android.os.Looper
import android.os.Parcel
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.ftapps.remft.data.repeat.SeriesRepository
import com.ftapps.remft.data.tasks.TasksRepository
import com.ftapps.remft.domain.settings.DateFormatId
import com.ftapps.remft.testing.HookedDatabase
import com.ftapps.remft.testing.TestTasks
import com.ftapps.remft.ui.tasks.TasksEnvironment
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import java.time.LocalDateTime

@RunWith(AndroidJUnit4::class)
class QuickAddViewModelTest {
    private val tasks = TestTasks()
    private val failures = mutableListOf<String>()
    private var tasksBroken = false
    private var seriesBroken = false

    @After
    fun tearDown() = tasks.close()

    private val environment: TasksEnvironment = run {
        val series = SeriesRepository(
            HookedDatabase(tasks.holder) { if (seriesBroken) throw IllegalStateException("series unreadable") },
            tasks.clock,
            tasks.scope,
            tasks.settings::binEnabled,
            tasks.attachments,
        )
        val repository = TasksRepository(
            HookedDatabase(tasks.holder) { if (tasksBroken) throw IllegalStateException("database closed") },
            tasks.identity,
            tasks.settings,
            tasks.clock,
            tasks.attachments,
            series,
        )
        TasksEnvironment(repository, tasks.settings, tasks.pendingDeletes, series = series)
    }

    private fun open(saved: SavedStateHandle) = QuickAddViewModel(environment, saved)

    private fun afterProcessDeath(saved: SavedStateHandle): SavedStateHandle {
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(Bundle().apply { saved.keys().forEach { putBundle(it, saved.get<Bundle>(it)) } })
            parcel.setDataPosition(0)
            val restored = parcel.readBundle(javaClass.classLoader)!!
            return SavedStateHandle(restored.keySet().associateWith { restored.getBundle(it) })
        } finally {
            parcel.recycle()
        }
    }

    private fun QuickAddViewModel.submit(text: String, ignored: Set<String> = emptySet(), prefill: LocalDateTime? = null) {
        val parsed = QuickAddCreator(environment.repository, environment.series).parse(text, DateFormatId.System, ignored)
        submitFromHome(QuickEntry(text, ignored), parsed, prefill) { failures += it }
    }

    private fun QuickAddViewModel.answer(withDate: Boolean) = answerDeadline(withDate) { failures += it }

    private fun idleUntil(condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            check(System.currentTimeMillis() < end)
            Thread.sleep(10)
        }
    }

    private fun rows() = tasks.query("SELECT title, priority, due_at FROM tasks ORDER BY due_at")

    @Test
    fun theDeadlineQuestionAndThePickedDateSurviveProcessDeath() {
        val saved = SavedStateHandle()
        val first = open(saved)
        first.submit("Buy milk p1")
        first.pickDeadline(LocalDateTime.of(2026, 11, 24, 18, 30))

        val second = open(afterProcessDeath(saved))
        val pending = second.pending.value!!
        assertEquals("Buy milk", pending.title)
        assertEquals(LocalDateTime.of(2026, 11, 24, 18, 30), pending.due)
        assertTrue(rows().isEmpty())

        second.answer(withDate = true)
        idleUntil { rows().size == 1 }
        val row = rows().single()
        assertEquals("Buy milk", row["title"])
        assertEquals("high", row["priority"])
        assertEquals("2026-11-24T13:00:00.000Z", row["due_at"])
    }

    @Test
    fun anAnsweredQuestionIsNeverAskedOrAddedAgain() {
        val saved = SavedStateHandle()
        val first = open(saved)
        first.submit("Buy milk", prefill = LocalDateTime.of(2026, 11, 24, 11, 0))
        first.answer(withDate = false)
        first.answer(withDate = true)
        assertNull(first.pending.value)

        val second = open(afterProcessDeath(saved))
        assertNull(second.pending.value)
        second.answer(withDate = true)
        idleUntil { rows().isNotEmpty() }
        assertNull(rows().single()["due_at"])
        assertTrue(failures.isEmpty())
    }

    @Test
    fun aFailedAddGivesTheTextAndItsKeptChipsBack() {
        val saved = SavedStateHandle()
        val viewModel = open(saved)
        tasksBroken = true
        viewModel.submit("read the paper tomorrow", ignored = setOf("due:tomorrow"))
        viewModel.answer(withDate = false)
        idleUntil { viewModel.returned.value != null }
        val entry = QuickEntry("read the paper tomorrow", setOf("due:tomorrow"))
        assertEquals(entry, viewModel.returned.value)
        assertEquals(listOf("read the paper tomorrow"), failures)
        assertNull(viewModel.pending.value)

        val restored = afterProcessDeath(saved)
        val second = open(restored)
        assertEquals(entry, second.returned.value)
        second.returnedTaken()
        assertNull(second.returned.value)
        assertNull(open(afterProcessDeath(restored)).returned.value)
        assertTrue(rows().isEmpty())
    }

    @Test
    fun aRepeatThatCannotStartLeavesNoHalfSavedTask() {
        val viewModel = open(SavedStateHandle())
        seriesBroken = true
        viewModel.submit("water plants every day 9am")
        idleUntil { viewModel.returned.value != null }
        assertEquals("water plants every day 9am", viewModel.returned.value?.raw)
        assertTrue(rows().isEmpty())

        seriesBroken = false
        viewModel.returnedTaken()
        viewModel.submit("water plants every day 9am")
        idleUntil { rows().size > 1 }
        val days = rows().map { it["due_at"] }
        assertEquals(days.distinct(), days)
    }
}
