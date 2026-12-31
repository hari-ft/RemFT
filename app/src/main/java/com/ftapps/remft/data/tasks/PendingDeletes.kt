package com.ftapps.remft.data.tasks

import com.ftapps.remft.data.alarm.AppLogs
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class PendingDeletes(
    private val scope: CoroutineScope,
    val window: Long = UNDO_WINDOW_MS,
    private val settle: Long = SETTLE_MS,
    private val generation: () -> Int = { 0 },
) {
    private class Entry(val from: Int, val onDropped: () -> Unit, val commit: suspend () -> Unit, val timer: Job)

    private val entries = mutableMapOf<String, Entry>()
    private val running = mutableMapOf<Any, CompletableJob>()
    private val hiddenBy = mutableMapOf<Any, Set<String>>()
    private val hidden = MutableStateFlow<Set<String>>(emptySet())

    val ids: StateFlow<Set<String>> = hidden.asStateFlow()

    @Synchronized
    fun schedule(id: String, hide: Set<String> = emptySet(), onDropped: () -> Unit = {}, commit: suspend () -> Unit) {
        entries.remove(id)?.timer?.cancel()
        entries[id] = Entry(generation(), onDropped, commit, startTimer(id))
        hiddenBy[id] = hide + id
        publish()
    }

    @Synchronized
    fun restartWindow(id: String): Boolean {
        val entry = entries[id] ?: return false
        entry.timer.cancel()
        entries[id] = Entry(entry.from, entry.onDropped, entry.commit, startTimer(id))
        return true
    }

    private fun startTimer(id: String): Job = scope.launch {
        delay(window)
        val timer = coroutineContext[Job]
        val current = synchronized(this@PendingDeletes) { entries[id]?.timer === timer }
        if (current) commitNow(id)
    }

    @Synchronized
    fun undo(id: String): Boolean {
        val entry = entries.remove(id) ?: return false
        entry.timer.cancel()
        hiddenBy.remove(id)
        publish()
        return true
    }

    fun commitNow(id: String) {
        val token = Any()
        val done = Job()
        val leaving = synchronized(this) {
            val entry = entries.remove(id) ?: return
            entry.timer.cancel()
            hiddenBy.remove(id)?.let { hiddenBy[token] = it }
            running[token] = done
            publish()
            entry
        }
        scope.launch {
            try {
                val deleted = runCatching { finish(leaving) }.onFailure { AppLogs.error("tasks.delete_failed", it) }.getOrDefault(false)
                done.complete()
                if (deleted) delay(settle)
            } finally {
                done.complete()
                synchronized(this@PendingDeletes) {
                    running.remove(token)
                    hiddenBy.remove(token)
                    publish()
                }
            }
        }
    }

    private suspend fun finish(entry: Entry): Boolean {
        if (entry.from != generation()) {
            AppLogs.info("tasks.delete_dropped_by_restore")
            entry.onDropped()
            return false
        }
        entry.commit()
        return true
    }

    fun commitAll() {
        val pending = synchronized(this) { entries.keys.toList() }
        pending.forEach(::commitNow)
    }

    suspend fun settleAll() {
        commitAll()
        synchronized(this) { running.values.toList() }.forEach { it.join() }
    }

    fun isPending(id: String): Boolean = id in hidden.value

    private fun publish() {
        hidden.value = if (hiddenBy.isEmpty()) emptySet() else hiddenBy.values.flatMapTo(mutableSetOf()) { it }
    }

    companion object {
        const val UNDO_WINDOW_MS = 5_000L
        const val SETTLE_MS = 1_000L

        fun <T> without(items: List<T>, pending: Set<String>, idOf: (T) -> String): List<T> =
            if (pending.isEmpty()) items else items.filterNot { idOf(it) in pending }
    }
}
