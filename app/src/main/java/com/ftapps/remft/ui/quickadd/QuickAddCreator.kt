package com.ftapps.remft.ui.quickadd

import com.ftapps.remft.data.repeat.SeriesRepository
import com.ftapps.remft.data.tasks.TasksRepository
import com.ftapps.remft.domain.quickadd.QuickAdd
import com.ftapps.remft.domain.quickadd.QuickParse
import com.ftapps.remft.domain.quickadd.QuickParseOptions
import com.ftapps.remft.domain.quickadd.QuickTokenKind
import com.ftapps.remft.domain.repeat.RepeatRule
import com.ftapps.remft.domain.settings.DateFormatId
import com.ftapps.remft.domain.tasks.TaskDefaults
import com.ftapps.remft.domain.tasks.TaskDraft
import com.ftapps.remft.domain.tasks.TaskPriority
import com.ftapps.remft.domain.tasks.TaskStatus
import java.time.LocalDate
import java.time.LocalDateTime

class QuickAddCreator(
    private val repository: TasksRepository,
    private val series: SeriesRepository? = null,
) {
    fun options(
        format: DateFormatId,
        ignored: Set<String> = emptySet(),
        capture: Boolean = false,
        selectedDay: LocalDate? = null,
    ): QuickParseOptions =
        QuickParseOptions.of(
            repository.now(),
            repository.zone,
            format,
            ignored,
            if (capture) QuickParseOptions.CaptureKinds else QuickTokenKind.entries.toSet(),
            selectedDay,
        )

    fun parse(
        text: String,
        format: DateFormatId,
        ignored: Set<String> = emptySet(),
        capture: Boolean = false,
        selectedDay: LocalDate? = null,
    ): QuickParse = QuickAdd.parse(text, options(format, ignored, capture, selectedDay))

    fun draftFor(parsed: QuickParse, fallbackDue: LocalDateTime? = null, capture: Boolean = false): TaskDraft {
        if (capture) {
            return TaskDraft(title = parsed.title.trim(), status = TaskStatus.Inbox.db, priority = parsed.priority)
        }
        val due = (parsed.dueAt ?: fallbackDue)?.atZone(repository.zone)?.toInstant()
        val now = repository.now()
        return TaskDraft(
            title = parsed.title.trim(),
            priority = parsed.priority ?: TaskPriority.Medium.db,
            dueAt = due,
            remindAt = if (parsed.repeat != null) due?.takeIf { it.isAfter(now) } else TaskDefaults.autoReminderFor(due, now),
            isUrgent = true,
        )
    }

    suspend fun createFromQuickAdd(parsed: QuickParse, fallbackDue: LocalDateTime? = null, capture: Boolean = false): String {
        val rule = parsed.repeat?.takeUnless { capture }?.let { RepeatRule.fromJson(it.toJson()) }
        val anchor = parsed.dueAt?.atZone(repository.zone)?.toInstant()
        val startSeries: (suspend (String) -> Unit)? = if (series != null && rule != null && anchor != null) {
            { id -> series.start(id, rule, anchor) }
        } else {
            null
        }
        return repository.create(draftFor(parsed, fallbackDue, capture), startSeries)
    }
}
