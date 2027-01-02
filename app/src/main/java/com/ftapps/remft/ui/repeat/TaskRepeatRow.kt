package com.ftapps.remft.ui.repeat

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.ftapps.remft.R
import com.ftapps.remft.data.alarm.AppLogs
import com.ftapps.remft.data.repeat.SeriesRepository
import com.ftapps.remft.data.tasks.TasksRepository
import com.ftapps.remft.domain.repeat.SeriesRecord
import com.ftapps.remft.domain.repeat.SeriesTooDenseException
import com.ftapps.remft.domain.tasks.Change
import com.ftapps.remft.domain.tasks.DefaultTime
import com.ftapps.remft.domain.tasks.Task
import com.ftapps.remft.domain.tasks.TaskPatch
import com.ftapps.remft.ui.components.MarkedCard
import com.ftapps.remft.ui.components.PreviewSurface
import com.ftapps.remft.ui.components.RemftTextButton
import com.ftapps.remft.ui.tasks.LocalTasksEnvironment
import com.ftapps.remft.ui.tasks.isLargeFont
import com.ftapps.remft.ui.tasks.rememberDateFormat
import com.ftapps.remft.ui.tasks.successSwitchColors
import com.ftapps.remft.ui.tasks.toInstant
import com.ftapps.remft.ui.tasks.toLocal
import com.ftapps.remft.ui.theme.MarkedShapes
import com.ftapps.remft.ui.theme.RemftTheme
import com.ftapps.remft.ui.theme.Sizes
import com.ftapps.remft.ui.theme.Space
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp

object TaskRepeatActions {
    fun anchorFor(task: Task, now: LocalDateTime, zone: ZoneId): LocalDateTime {
        val at = task.dueAt ?: task.remindAt
        return at?.let { LocalDateTime.ofInstant(it, zone) } ?: DefaultTime.repeatStart(now)
    }

    suspend fun start(repository: TasksRepository, series: SeriesRepository, task: Task, choice: RepeatChoice): String? {
        val zone = repository.zone
        val now = LocalDateTime.ofInstant(repository.now(), zone)
        val timing = RepeatTiming.of(task, now, zone)
        val planned = if (timing.day == null) timing.firstDue(choice.rule, choice.time, now) else timing.countedStart(choice.rule, choice.time, now)
        val dueAt = task.dueAt?.takeIf { it.toLocal(zone).truncatedTo(ChronoUnit.MINUTES) == planned } ?: planned.toInstant(zone)
        val sameReminder = dueAt == task.dueAt && choice.remindMinutesBefore == timing.remindMinutesBefore
        val remindAt = if (sameReminder) task.remindAt else choice.remindMinutesBefore?.let { dueAt.minus(Duration.ofMinutes(it.toLong())) }
        if (dueAt != task.dueAt || remindAt != task.remindAt) {
            repository.update(task.id, TaskPatch(dueAt = Change(dueAt), remindAt = Change(remindAt)))
        }
        return series.start(task.id, choice.rule, dueAt)
    }

    suspend fun change(series: SeriesRepository, record: SeriesRecord, task: Task, choice: RepeatChoice, shown: ShownRepeat = ShownRepeat(record.rule)): String? {
        val change = RepeatTiming.of(record).changeFrom(shown, choice) ?: return task.id
        series.updateSchedule(record.id, change.rule, change.time, change.remindMinutesBefore)
        return series.occurrenceInPlaceOf(record.id, task.id, task.occurrenceDate)
    }
}

private data class Counting(val seriesId: String, val timesLeft: Int?)

private fun rethrowCancelled(error: Throwable) {
    if (error is CancellationException) throw error
}

@Composable
fun TaskRepeatRow(task: Task, follow: (suspend () -> String?) -> Unit, modifier: Modifier = Modifier) {
    val env = LocalTasksEnvironment.current
    val series = env.series ?: return
    val repository = env.repository
    val zone = repository.zone
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val format = rememberDateFormat()
    val sentence = rememberRepeatSentence()
    val seriesId = task.seriesId
    val flow = remember(seriesId) { seriesId?.let { series.watch(it) } ?: flowOf(null) }
    val record: SeriesRecord? by flow.collectAsStateWithLifecycle(null)
    val rule = record?.let { runCatching { it.rule }.getOrNull() }
    val counting by produceState<Counting?>(null, record, task) {
        value = record?.let { Counting(it.id, runCatching { series.timesLeft(it.id) }.onFailure(::rethrowCancelled).getOrNull()) }
    }
    val timesLeft = counting?.takeIf { it.seriesId == record?.id }?.timesLeft
    var editing by rememberSaveable { mutableStateOf(false) }
    var stopping by rememberSaveable { mutableStateOf(false) }
    val tooDense = stringResource(R.string.repeat_tooDense)
    val failed = stringResource(R.string.repeat_couldNotSave)
    val report: (Throwable) -> Unit = { error ->
        AppLogs.warn("series.change_failed", error, mapOf("reason" to if (error is SeriesTooDenseException) "too_dense" else "failed"))
        Toast.makeText(context, if (error is SeriesTooDenseException) tooDense else failed, Toast.LENGTH_SHORT).show()
    }
    val on = seriesId != null
    val current = record
    RepeatSwitchRow(
        on = on,
        summary = if (current != null && rule != null) sentence.sentence(rule, format, current.anchorDay, timesLeft) else null,
        onToggle = { wanted -> if (wanted) editing = true else stopping = true },
        onChange = { editing = true },
        switchTag = "repeat-switch",
        summaryTag = "repeat-summary",
        changeTag = "repeat-change",
        modifier = modifier.testTag("repeat-row"),
    )
    if (editing && (seriesId == null || (current != null && counting?.seriesId == current.id))) {
        val now = remember { LocalDateTime.ofInstant(repository.now(), zone) }
        val shown = remember { rule?.let { ShownRepeat.of(it, timesLeft) } }
        val timing = remember { if (current != null) RepeatTiming.of(current) else RepeatTiming.of(task, now, zone) }
        RepeatEditorSheet(
            timing = timing,
            initial = shown?.rule,
            format = format,
            now = now,
            previewFrom = if (current != null) TaskRepeatActions.anchorFor(task, now, zone).toLocalDate() else null,
            countFrom = now.toLocalDate(),
            onDismiss = { editing = false },
            onTurnOff = if (current != null) {
                {
                    editing = false
                    stopping = true
                }
            } else {
                null
            },
            onSave = { choice ->
                editing = false
                if (current == null) {
                    scope.launch {
                        runCatching {
                            withContext(NonCancellable) { TaskRepeatActions.start(repository, series, task, choice) }
                        }.onFailure(report)
                    }
                } else {
                    follow {
                        runCatching {
                            withContext(NonCancellable) { TaskRepeatActions.change(series, current, task, choice, shown ?: ShownRepeat(current.rule)) }
                        }.onFailure(report).getOrDefault(task.id)
                    }
                }
            },
        )
    }
    if (stopping) {
        val current = record
        var binOn by remember { mutableStateOf(true) }
        LaunchedEffect(Unit) { binOn = repository.binEnabled() }
        StopRepeatDialog(
            binOn = binOn,
            afterCompletion = current?.let { runCatching { it.isCompletionSeries }.getOrDefault(false) } ?: false,
            onDismiss = { stopping = false },
            onConfirm = {
                stopping = false
                val id = task.seriesId
                if (id != null) scope.launch { runCatching { series.stop(id, keepTaskId = task.id) }.onFailure(report) }
            },
        )
    }
}

@Composable
fun RepeatSwitchRow(
    on: Boolean,
    summary: String?,
    onToggle: (Boolean) -> Unit,
    onChange: () -> Unit,
    switchTag: String,
    summaryTag: String,
    changeTag: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val repeat = RemftTheme.colors.repeat
    Column(modifier.fillMaxWidth()) {
        ListItem(
            headlineContent = { Text(stringResource(R.string.repeat_switchTitle), style = MaterialTheme.typography.titleMedium) },
            supportingContent = { Text(stringResource(R.string.repeat_switchSubtitle), color = scheme.onSurfaceVariant) },
            leadingContent = if (isLargeFont()) {
                null
            } else {
                {
                    Box(Modifier.size(Sizes.avatar + 4.dp).testTag("$switchTag-icon"), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Repeat, contentDescription = null, tint = if (on) repeat.color else scheme.onSurfaceVariant)
                    }
                }
            },
            trailingContent = {
                Switch(
                    checked = on,
                    onCheckedChange = onToggle,
                    colors = successSwitchColors(),
                    modifier = Modifier.testTag(switchTag),
                )
            },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
        if (summary != null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = Space.x4, end = Space.x2, bottom = Space.x2)
                    .background(repeat.container, MarkedShapes.small)
                    .padding(start = Space.x3),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = repeat.onContainer,
                    modifier = Modifier.weight(1f).padding(vertical = Space.x2).testTag(summaryTag),
                )
                RemftTextButton(
                    stringResource(R.string.repeat_change),
                    onClick = onChange,
                    color = repeat.onContainer,
                    modifier = Modifier.testTag(changeTag),
                )
            }
        }
    }
}

@Preview(name = "Repeat row light")
@Composable
private fun RepeatRowLightPreview() {
    RemftTheme(darkTheme = false) { RepeatRowPreviewContent() }
}

@Preview(name = "Repeat row dark")
@Composable
private fun RepeatRowDarkPreview() {
    RemftTheme(darkTheme = true) { RepeatRowPreviewContent() }
}

@Composable
private fun RepeatRowPreviewContent() {
    PreviewSurface {
        MarkedCard {
            RepeatSwitchRow(false, null, {}, {}, "preview-switch-off", "preview-summary-off", "preview-change-off")
            RepeatSwitchRow(true, "Every week on Sunday · no end", {}, {}, "preview-switch", "preview-summary", "preview-change")
        }
    }
}
