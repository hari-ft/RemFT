package com.ftapps.remft.ui.quickadd

import android.os.Bundle
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ftapps.remft.R
import com.ftapps.remft.data.alarm.AppLogs
import com.ftapps.remft.domain.quickadd.QuickParse
import com.ftapps.remft.domain.text.fill
import com.ftapps.remft.ui.components.RemftDialog
import com.ftapps.remft.ui.components.RemftFilledButton
import com.ftapps.remft.ui.components.RemftTextButton
import com.ftapps.remft.ui.tasks.DateTimeField
import com.ftapps.remft.ui.tasks.LocalTasksEnvironment
import com.ftapps.remft.ui.tasks.TasksEnvironment
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

data class QuickEntry(val raw: String, val ignored: Set<String> = emptySet()) {
    fun toBundle(): Bundle = Bundle().apply {
        putString(RAW, raw)
        putStringArrayList(IGNORED, ArrayList(ignored))
    }

    companion object {
        private const val RAW = "raw"
        private const val IGNORED = "ignored"

        fun from(bundle: Bundle?): QuickEntry? =
            bundle?.getString(RAW)?.let { QuickEntry(it, bundle.getStringArrayList(IGNORED).orEmpty().toSet()) }
    }
}

data class PendingDeadline(val entry: QuickEntry, val title: String, val priority: String?, val due: LocalDateTime?) {
    fun toBundle(): Bundle = entry.toBundle().apply {
        putString(TITLE, title)
        putString(PRIORITY, priority)
        putString(DUE, due?.toString())
    }

    companion object {
        private const val TITLE = "title"
        private const val PRIORITY = "priority"
        private const val DUE = "due"

        fun from(bundle: Bundle?): PendingDeadline? {
            if (bundle == null) return null
            val entry = QuickEntry.from(bundle) ?: return null
            val title = bundle.getString(TITLE) ?: return null
            return PendingDeadline(entry, title, bundle.getString(PRIORITY), bundle.getString(DUE)?.let(LocalDateTime::parse))
        }
    }
}

class QuickAddViewModel(env: TasksEnvironment, private val savedState: SavedStateHandle) : ViewModel() {
    private val repository = env.repository
    private val creator = QuickAddCreator(repository, env.series)
    private val pendingState = MutableStateFlow(PendingDeadline.from(savedState[KEY_PENDING]))
    private val returnedState = MutableStateFlow(QuickEntry.from(savedState[KEY_RETURNED]))
    val pending: StateFlow<PendingDeadline?> = pendingState.asStateFlow()
    val returned: StateFlow<QuickEntry?> = returnedState.asStateFlow()

    fun now(): LocalDateTime = LocalDateTime.ofInstant(repository.now(), repository.zone)

    fun submitFromHome(entry: QuickEntry, parsed: QuickParse, prefill: LocalDateTime?, onFailed: (String) -> Unit) {
        if (parsed.hasSchedule) {
            create(entry, parsed, null, capture = false, onFailed)
        } else {
            keepPending(PendingDeadline(entry, parsed.title, parsed.priority, prefill))
        }
    }

    fun pickDeadline(due: LocalDateTime?) {
        pendingState.value?.let { keepPending(it.copy(due = due)) }
    }

    fun answerDeadline(withDate: Boolean, onFailed: (String) -> Unit) {
        val answered = pendingState.value ?: return
        keepPending(null)
        val parsed = QuickParse(answered.title, tokens = emptyList(), chips = emptyList(), priority = answered.priority)
        create(answered.entry, parsed, answered.due.takeIf { withDate }, capture = false, onFailed)
    }

    fun capture(entry: QuickEntry, parsed: QuickParse, onFailed: (String) -> Unit) {
        create(entry, parsed, null, capture = true, onFailed)
    }

    fun returnedTaken() = keepReturned(null)

    private fun create(entry: QuickEntry, parsed: QuickParse, due: LocalDateTime?, capture: Boolean, onFailed: (String) -> Unit) {
        viewModelScope.launch {
            withContext(NonCancellable) {
                runCatching { creator.createFromQuickAdd(parsed, due, capture) }.onFailure {
                    AppLogs.error("tasks.quick_add_failed", it)
                    keepReturned(entry)
                    onFailed(entry.raw)
                }
            }
        }
    }

    private fun keepPending(pending: PendingDeadline?) {
        savedState[KEY_PENDING] = pending?.toBundle()
        pendingState.value = pending
    }

    private fun keepReturned(entry: QuickEntry?) {
        savedState[KEY_RETURNED] = entry?.toBundle()
        returnedState.value = entry
    }

    private companion object {
        const val KEY_PENDING = "quickAddPending"
        const val KEY_RETURNED = "quickAddReturned"
    }
}

@Composable
private fun failureToast(): (String) -> Unit {
    val context = LocalContext.current
    val template = stringResource(R.string.task_couldNotAdd)
    return { raw -> Toast.makeText(context, template.fill("title" to raw), Toast.LENGTH_SHORT).show() }
}

@Composable
fun HomeQuickAdd(hint: String, prefillDue: () -> LocalDateTime?, modifier: Modifier = Modifier) {
    val env = LocalTasksEnvironment.current
    val vm: QuickAddViewModel = viewModel { QuickAddViewModel(env, createSavedStateHandle()) }
    val pending by vm.pending.collectAsStateWithLifecycle()
    val returned by vm.returned.collectAsStateWithLifecycle()
    val onFailed = failureToast()
    QuickAddBar(
        hint = hint,
        tag = "home-quick-add",
        onSubmit = { entry, parsed -> vm.submitFromHome(entry, parsed, prefillDue(), onFailed) },
        modifier = modifier,
        selectedDay = prefillDue()?.toLocalDate(),
        returned = returned,
        onReturnedTaken = vm::returnedTaken,
    )
    pending?.let { current ->
        DeadlineDialog(
            value = current.due,
            now = vm::now,
            onChanged = vm::pickDeadline,
            onAnswer = { withDate -> vm.answerDeadline(withDate, onFailed) },
        )
    }
}

@Composable
fun InboxQuickCapture(hint: String, modifier: Modifier = Modifier) {
    val env = LocalTasksEnvironment.current
    val vm: QuickAddViewModel = viewModel { QuickAddViewModel(env, createSavedStateHandle()) }
    val returned by vm.returned.collectAsStateWithLifecycle()
    val onFailed = failureToast()
    QuickAddBar(
        hint = hint,
        tag = "inbox-capture",
        onSubmit = { entry, parsed -> vm.capture(entry, parsed, onFailed) },
        modifier = modifier,
        capture = true,
        returned = returned,
        onReturnedTaken = vm::returnedTaken,
    )
}

@Composable
fun DeadlineDialog(value: LocalDateTime?, now: () -> LocalDateTime, onChanged: (LocalDateTime?) -> Unit, onAnswer: (withDate: Boolean) -> Unit) {
    RemftDialog(
        onDismissRequest = { onAnswer(false) },
        title = stringResource(R.string.home_deadlineTitle),
        text = {
            DateTimeField(
                tag = "quick-add-deadline",
                label = stringResource(R.string.task_due),
                icon = Icons.Outlined.Flag,
                value = value,
                now = now,
                onChanged = onChanged,
            )
        },
        dismissButton = {
            RemftTextButton(
                stringResource(R.string.home_deadlineSkip),
                onClick = { onAnswer(false) },
                modifier = Modifier.testTag("quick-add-deadline-skip"),
            )
        },
        confirmButton = {
            RemftFilledButton(
                stringResource(R.string.home_deadlineSet),
                onClick = { onAnswer(true) },
                modifier = Modifier.testTag("quick-add-deadline-set"),
            )
        },
        modifier = Modifier.testTag("quick-add-deadline-dialog"),
    )
}
