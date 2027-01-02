package com.ftapps.remft.ui.repeat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.ftapps.remft.domain.repeat.RepeatDays
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.tasks.DefaultTime
import com.ftapps.remft.ui.tasks.TaskSheetState
import com.ftapps.remft.ui.tasks.rememberDateFormat
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

class RepeatDraft(
    rule: RepeatRule? = null,
    private var time: LocalTime? = null,
    private var remindMinutesBefore: Int? = null,
    private var dueFromRepeat: Boolean = false,
    private var remindFromRepeat: Boolean = false,
    private var remindWasAuto: Boolean = false,
) {
    var rule by mutableStateOf(rule)
        private set

    fun timing(state: TaskSheetState, now: LocalDateTime): RepeatTiming {
        val given = (state.dueAt ?: state.remindAt)?.takeUnless { rule == null && isLateTodayDefault(state.dueAt, now) }
        return RepeatTiming(
            day = given?.toLocalDate()?.takeUnless { dueFromRepeat && remindFromRepeat },
            time = (given?.toLocalTime() ?: time ?: DefaultTime.repeatStart(now).toLocalTime()).truncatedTo(ChronoUnit.MINUTES),
            remindMinutesBefore = offset(state),
            isUrgent = state.isUrgent,
        )
    }

    fun startDay(state: TaskSheetState, now: LocalDateTime): LocalDate {
        val at = state.dueAt ?: state.remindAt ?: timing(state, now).let { it.startAt(it.time, now) }
        return at.toLocalDate()
    }

    fun choose(state: TaskSheetState, choice: RepeatChoice, now: LocalDateTime) {
        val first = timing(state, now).firstDue(choice.rule, choice.time, now)
        if (rule == null) {
            dueFromRepeat = state.dueAt == null
            remindFromRepeat = state.remindAt == null || state.remindAuto
            remindWasAuto = state.dueAt == null || state.remindAuto
        }
        rule = choice.rule
        time = choice.time
        remindMinutesBefore = choice.remindMinutesBefore
        state.dueAt = first
        state.changeRemind(remindFor(first))
    }

    fun settle(state: TaskSheetState, now: LocalDateTime): LocalDateTime? {
        val chosen = rule ?: return null
        if (state.dueAt == null && state.remindAt == null) {
            val timing = timing(state, now)
            choose(state, RepeatChoice(chosen, timing.time, timing.remindMinutesBefore), now)
        }
        return state.dueAt ?: state.remindAt
    }

    fun changeDue(state: TaskSheetState, value: LocalDateTime?, now: LocalDateTime) {
        if (rule == null) {
            state.changeDue(value, now)
            return
        }
        time = (value ?: state.dueAt)?.toLocalTime() ?: time
        dueFromRepeat = value == null
        state.dueAt = value
        if (remindFromRepeat) state.changeRemind(value?.let(::remindFor))
    }

    fun changeRemind(state: TaskSheetState, value: LocalDateTime?) {
        state.changeRemindByHand(value)
        if (rule == null) return
        remindFromRepeat = false
        remindMinutesBefore = offset(state)
    }

    fun clear(state: TaskSheetState, now: LocalDateTime) {
        rule = null
        time = null
        remindMinutesBefore = null
        if (dueFromRepeat) state.dueAt = null
        if (remindFromRepeat) {
            state.changeRemind(null)
            if (remindWasAuto) state.syncAutoReminder(now)
        }
        dueFromRepeat = false
        remindFromRepeat = false
        remindWasAuto = false
    }

    private fun isLateTodayDefault(due: LocalDateTime?, now: LocalDateTime): Boolean =
        due != null && DefaultTime.isLateTodayDefault(due, now) && due.hour == 23 && due.minute == 59

    private fun remindFor(due: LocalDateTime): LocalDateTime? = remindMinutesBefore?.let { due.minusMinutes(it.toLong()) }

    private fun offset(state: TaskSheetState): Int? {
        val remind = state.remindAt
        return when {
            rule == null && (remind == null || state.remindAuto) -> 0
            remind == null -> if (state.dueAt == null) remindMinutesBefore else null
            else -> Duration.between(remind, state.dueAt ?: remind).toMinutes().toInt()
        }
    }

    companion object {
        val Saver: Saver<RepeatDraft, Any> = listSaver(
            save = {
                listOf(
                    it.rule?.toJsonString().orEmpty(),
                    it.time?.toString().orEmpty(),
                    it.remindMinutesBefore?.toString().orEmpty(),
                    it.dueFromRepeat,
                    it.remindFromRepeat,
                    it.remindWasAuto,
                )
            },
            restore = {
                RepeatDraft(
                    rule = (it[0] as String).takeIf(String::isNotEmpty)?.let(RepeatRule::fromJsonString),
                    time = (it[1] as String).takeIf(String::isNotEmpty)?.let(LocalTime::parse),
                    remindMinutesBefore = (it[2] as String).toIntOrNull(),
                    dueFromRepeat = it[3] as Boolean,
                    remindFromRepeat = it[4] as Boolean,
                    remindWasAuto = it[5] as Boolean,
                )
            },
        )
    }
}

@Composable
fun CreateSheetRepeatRow(draft: RepeatDraft, state: TaskSheetState, now: () -> LocalDateTime) {
    val format = rememberDateFormat()
    val sentence = rememberRepeatSentence()
    var editing by rememberSaveable { mutableStateOf(false) }
    val rule = draft.rule
    RepeatSwitchRow(
        on = rule != null,
        summary = rule?.let { sentence.sentence(it, format, RepeatDays.key(draft.startDay(state, now()))) },
        onToggle = { wanted -> if (wanted) editing = true else draft.clear(state, now()) },
        onChange = { editing = true },
        switchTag = "task-sheet-repeat",
        summaryTag = "task-sheet-repeat-summary",
        changeTag = "task-sheet-repeat-change",
        modifier = Modifier.testTag("task-sheet-repeat-row"),
    )
    if (editing) {
        val openedAt = remember { now() }
        val timing = remember { draft.timing(state, openedAt) }
        RepeatEditorSheet(
            timing = timing,
            initial = rule,
            format = format,
            now = openedAt,
            onDismiss = { editing = false },
            onTurnOff = if (rule != null) {
                {
                    editing = false
                    draft.clear(state, now())
                }
            } else {
                null
            },
            onSave = { choice ->
                editing = false
                draft.choose(state, choice, now())
            },
        )
    }
}
