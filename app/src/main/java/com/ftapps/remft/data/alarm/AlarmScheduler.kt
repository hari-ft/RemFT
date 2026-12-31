package com.ftapps.remft.data.alarm

import com.ftapps.remft.data.identity.LocalIdentityRepository
import com.ftapps.remft.data.prefs.SettingsStore
import com.ftapps.remft.data.prefs.SettingsUnavailable
import com.ftapps.remft.domain.alarm.AlarmBooking
import com.ftapps.remft.domain.alarm.AlarmInput
import com.ftapps.remft.domain.alarm.AlarmPlanner
import com.ftapps.remft.domain.alarm.AlarmTexts
import com.ftapps.remft.domain.alarm.HeldRing
import com.ftapps.remft.domain.alarm.PlannedNotification
import com.ftapps.remft.domain.alarm.RebookPolicy
import com.ftapps.remft.domain.alarm.SoundChoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

sealed interface PassOutcome {
    data class Skipped(val reason: String) : PassOutcome
    data class Done(
        val desired: Int,
        val scheduled: Int,
        val rebooked: Int,
        val cancelled: Int,
        val failed: Int,
        val dropped: Int,
        val rebook: Boolean,
    ) : PassOutcome
}

data class ResolvedSounds(val alarm: String?, val reminder: String?)

class AlarmScheduler(
    private val identity: LocalIdentityRepository,
    private val settings: SettingsStore,
    private val store: AlarmStore,
    private val gateway: AlarmGateway,
    private val pending: PendingAlarms,
    private val log: AlarmEventLog,
    private val appLog: AppLog,
    private val sounds: AlarmSoundStore,
    private val planner: AlarmPlanner,
    private val clock: Clock,
    private val ready: suspend () -> Unit = {},
    private val mirror: DirectBootMirror? = null,
    private val texts: AlarmTexts? = null,
) {
    val policy = RebookPolicy()
    private val mutex = Mutex()
    private val requests = Channel<Unit>(Channel.CONFLATED)
    private val rebookRequested = AtomicBoolean(false)
    private val passCount = MutableStateFlow(0L)
    private val degradedSounds = HashSet<String>()

    @Volatile
    private var lateCheckAt: Instant? = null

    val passes: StateFlow<Long> = passCount.asStateFlow()

    fun request(rebook: Boolean = false) {
        if (rebook) rebookRequested.set(true)
        requests.trySend(Unit)
    }

    fun launchWorker(scope: CoroutineScope) {
        scope.launch {
            for (unit in requests) {
                runCatching { pass(rebookRequested.getAndSet(false), "change") }
            }
        }
        scope.launch {
            passes.collectLatest {
                val at = lateCheckAt ?: return@collectLatest
                delay(Duration.between(clock.instant(), at).toMillis().coerceAtLeast(0))
                request()
            }
        }
    }

    suspend fun pass(rebook: Boolean = false, reason: String = "change"): PassOutcome = mutex.withLock {
        try {
            lateCheckAt = null
            runPass(rebook, reason)
        } catch (e: Exception) {
            appLog.warn("alarms.apply_failed", mapOf("reason" to LogCode(reason)), e)
            PassOutcome.Skipped("failed")
        } finally {
            passCount.value = passCount.value + 1
        }
    }

    fun heldRings(now: Instant = clock.instant()): Map<HeldRing, Instant> {
        val payloads = pending.ringPayloads()
        return AlarmPlanner.heldRingsFromPayloads(payloads, now) + AlarmPlanner.firedRingsFromPayloads(payloads, now)
    }

    suspend fun resolveSounds(config: AlarmSettings): ResolvedSounds =
        ResolvedSounds(resolve(config.alarmSound), resolve(config.reminderSound))

    suspend fun ringingNotification(shown: AlarmInput): PlannedNotification? {
        val config = AlarmSettings.from(settings.snapshot())
        val who = identity.resolve()
        val feed = if (who.reliable) store.feed(who.workspaceId) else emptyList()
        val resolved = resolveSounds(config)
        return planner.currentRing(
            alarms = feed,
            shown = shown,
            now = clock.instant(),
            privacyMode = config.privacyMode,
            profile = config.profile,
            alarmSoundName = resolved.alarm,
            reminderSoundName = resolved.reminder,
            held = heldRings(),
        )
    }

    private suspend fun resolve(choice: SoundChoice): String? {
        if (choice is SoundChoice.File) runCatching { sounds.ensureInstalled(choice.fileId) }
        val resolved = sounds.resolve(choice)
        val reason = resolved.degradedReason
        if (reason != null && degradedSounds.add("${choice.encode()}|$reason")) {
            log.record(AlarmLogEvent.DEGRADED, AlarmLogLane.NOTIFICATION, detail = "sound=${choice.encode()} $reason")
        }
        return resolved.name
    }

    private suspend fun runPass(rebook: Boolean, reason: String): PassOutcome {
        ready()
        val values = try {
            settings.snapshot()
        } catch (_: SettingsUnavailable) {
            appLog.warn("alarms.skipped", mapOf("prefs_unreadable" to true, "reason" to LogCode(reason)))
            return PassOutcome.Skipped("prefs_unreadable")
        }
        val who = identity.resolve()
        if (!who.reliable) {
            appLog.warn("alarms.skipped", mapOf("identity_unconfirmed" to true, "reason" to LogCode(reason)))
            return PassOutcome.Skipped("identity_unconfirmed")
        }
        val config = AlarmSettings.from(values)
        val feed: List<AlarmInput> = store.feed(who.workspaceId)
        val resolved = resolveSounds(config)
        val now = clock.instant()

        var forceRebook = false
        val booked = try {
            pending.read()
        } catch (e: PendingUnreadable) {
            log.record(AlarmLogEvent.DEGRADED, AlarmLogLane.NOTIFICATION, detail = "pending set unreadable: ${e.cause?.javaClass?.simpleName}")
            forceRebook = true
            emptyMap()
        }
        val droppedCutoff = now.minus(IN_FLIGHT_GRACE)
        val dropped = booked.values.filter { it.fireAt.isBefore(droppedCutoff) }
        if (dropped.isNotEmpty()) {
            catchUp(dropped, feed, config, now)
            pending.markFired(dropped)
            for (entry in dropped) {
                log.record(
                    AlarmLogEvent.DROPPED,
                    AlarmLogLane.NOTIFICATION,
                    kind = entry.kind,
                    slotIndex = entry.slotIndex,
                    urgent = entry.urgent,
                    fireAt = entry.fireAt,
                    taskId = entry.taskId,
                    reminderId = entry.reminderId,
                    detail = "id=${entry.id}",
                )
            }
        }
        val live = booked - dropped.map { it.id }.toSet()
        val due = live.values.filter { !it.fireAt.isAfter(now) }
        val inFlight = due.map { it.id }.toSet()
        lateCheckAt = due.minOfOrNull { it.fireAt }?.plus(IN_FLIGHT_GRACE)?.plusSeconds(1)
        pending.retainFired { stillFired(it, feed, now) }
        val held = heldRings(now)

        val desired = planner.planNotifications(
            alarms = feed,
            now = now,
            privacyMode = config.privacyMode,
            maxPending = AlarmPlanner.MAX_PENDING,
            profile = config.profile,
            alarmSoundName = resolved.alarm,
            reminderSoundName = resolved.reminder,
            held = held,
        )
        if (rebook || forceRebook) policy.requestRebook()
        val rebookNow = policy.beginPass()
        val plan = AlarmBooking.plan(desired, live.keys - inFlight, rebookNow)

        var cancelled = 0
        var scheduled = 0
        var rebooked = 0
        var failed = 0
        for (id in plan.toCancel) {
            try {
                gateway.cancel(id)
                pending.remove(id)
                cancelled++
                val entry = live[id]
                log.record(
                    AlarmLogEvent.CANCELLED,
                    AlarmLogLane.NOTIFICATION,
                    kind = entry?.kind,
                    slotIndex = entry?.slotIndex,
                    urgent = entry?.urgent ?: false,
                    fireAt = entry?.fireAt,
                    taskId = entry?.taskId,
                    reminderId = entry?.reminderId,
                    detail = "id=$id",
                )
            } catch (e: Exception) {
                failed++
                log.record(AlarmLogEvent.DEGRADED, AlarmLogLane.NOTIFICATION, detail = "cancel id=$id failed: ${e.javaClass.simpleName}")
            }
        }
        for (notification in plan.toBook) {
            try {
                val result = gateway.book(notification)
                pending.put(BookedAlarm.of(notification))
                if (result == BookResult.INEXACT) {
                    log.record(
                        AlarmLogEvent.DEGRADED,
                        AlarmLogLane.NOTIFICATION,
                        urgent = notification.urgent,
                        fireAt = notification.fireAt,
                        taskId = notification.taskId,
                        reminderId = notification.reminderId,
                        detail = "exact alarms refused; booked inexact id=${notification.id}",
                    )
                }
                if (notification.id in live) {
                    rebooked++
                } else {
                    scheduled++
                    log.recordScheduled(notification, AlarmBooking.deliveryFor(notification.urgent, notification.soundName))
                }
            } catch (e: Exception) {
                failed++
                log.record(
                    AlarmLogEvent.DEGRADED,
                    AlarmLogLane.NOTIFICATION,
                    urgent = notification.urgent,
                    fireAt = notification.fireAt,
                    taskId = notification.taskId,
                    reminderId = notification.reminderId,
                    detail = "schedule failed: ${e.javaClass.simpleName}",
                )
            }
        }
        runCatching { gateway.pruneChannels(resolved.alarm, resolved.reminder) }
            .onFailure { appLog.warn("alarms.prune_channels_failed", emptyMap(), it) }
        policy.endPass(rebookNow, failed)
        syncMirror(config, now)
        clearStaleRings(who.workspaceId)
        if (cancelled + scheduled + rebooked + failed + dropped.size > 0 || rebookNow) {
            appLog.info(
                "alarms.applied",
                mapOf(
                    "reason" to LogCode(reason),
                    "desired" to desired.size,
                    "pending" to live.size,
                    "scheduled" to scheduled,
                    "rebooked" to rebooked,
                    "cancelled" to cancelled,
                    "dropped" to dropped.size,
                    "failed" to failed,
                    "rebook" to rebookNow,
                ),
            )
        }
        return PassOutcome.Done(desired.size, scheduled, rebooked, cancelled, failed, dropped.size, rebookNow)
    }

    private fun stillFired(ring: BookedAlarm, feed: List<AlarmInput>, now: Instant): Boolean {
        if (ring.fireAt.isAfter(now) || ring.fireAt.isBefore(now.minus(MISSED_LOOKBACK))) return false
        val payload = AlarmPlanner.parsePayload(ring.payload) ?: return false
        return AlarmPlanner.isCurrentRing(ring.id, payload, feed)
    }

    private suspend fun clearStaleRings(workspaceId: String) {
        try {
            val shown = gateway.shownRings()
            if (shown.isEmpty()) return
            val feed = store.feed(workspaceId)
            for ((id, raw) in shown) {
                val payload = AlarmPlanner.parsePayload(raw) ?: continue
                if (AlarmPlanner.isCurrentRing(id, payload, feed)) continue
                gateway.cancelShown(id)
                log.record(
                    AlarmLogEvent.CANCELLED,
                    AlarmLogLane.NOTIFICATION,
                    kind = payload.kind,
                    slotIndex = payload.chainIndex,
                    taskId = payload.taskId,
                    reminderId = payload.reminderId,
                    detail = "shown id=$id (no longer current)",
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            appLog.warn("alarms.clear_stale_failed", emptyMap(), e)
        }
    }

    private suspend fun catchUp(dropped: List<BookedAlarm>, feed: List<AlarmInput>, config: AlarmSettings, now: Instant) {
        val floor = now.minus(MISSED_LOOKBACK)
        val latest = dropped
            .filter { it.reminderId != null && !it.fireAt.isBefore(floor) }
            .groupBy { it.reminderId }
            .values
            .map { rings -> rings.maxBy { it.fireAtMillis } }
        if (latest.isEmpty()) return
        val alreadyShown = gateway.shownPayloads().values.mapNotNullTo(HashSet()) { AlarmPlanner.parsePayload(it)?.reminderId }
        for (entry in latest) {
            if (entry.reminderId in alreadyShown) continue
            val payload = AlarmPlanner.parsePayload(entry.payload) ?: continue
            if (!AlarmPlanner.isCurrentRing(entry.id, payload, feed)) continue
            val words = texts
            val planned = entry.toPlanned()
            val notification = if (config.privacyMode && words != null) planned.copy(title = words.privacyTitle, body = words.privateBody) else planned
            val shown = runCatching { gateway.showMissed(notification) }
            log.record(
                if (shown.isSuccess) AlarmLogEvent.DELIVERED else AlarmLogEvent.DEGRADED,
                AlarmLogLane.NOTIFICATION,
                kind = entry.kind,
                slotIndex = entry.slotIndex,
                urgent = entry.urgent,
                fireAt = entry.fireAt,
                taskId = entry.taskId,
                reminderId = entry.reminderId,
                detail = if (shown.isSuccess) "id=${entry.id} missed, caught up" else "catch-up id=${entry.id} failed: ${shown.exceptionOrNull()?.javaClass?.simpleName}",
            )
        }
    }

    suspend fun bookTest(): Boolean = mutex.withLock {
        try {
            val config = AlarmSettings.from(settings.snapshot())
            val notification = planner.testAlarm(clock.instant(), resolve(config.alarmSound))
            gateway.book(notification)
            pending.put(BookedAlarm.of(notification))
            syncMirror(config, clock.instant())
            log.record(
                AlarmLogEvent.TEST,
                AlarmLogLane.NOTIFICATION,
                urgent = true,
                sound = AlarmBooking.deliveryFor(true, notification.soundName).sound,
                fireAt = notification.fireAt,
                detail = "id=${notification.id}",
            )
            true
        } catch (e: Exception) {
            appLog.warn("alarms.test_failed", emptyMap(), e)
            log.record(AlarmLogEvent.DEGRADED, AlarmLogLane.NOTIFICATION, urgent = true, detail = "test alarm failed: ${e.javaClass.simpleName}")
            false
        }
    }

    private fun syncMirror(config: AlarmSettings, now: Instant) {
        val target = mirror ?: return
        val words = texts ?: return
        runCatching {
            val booked = pending.read()
            val gone = target.replaceAlarms(booked.values, now, config.privacyMode, words, config.snoozeOrder)
            for (id in gone) {
                if (id !in booked) runCatching { gateway.cancel(id) }
            }
        }.onFailure { appLog.warn("alarms.mirror_failed", emptyMap(), it) }
    }

    companion object {
        val IN_FLIGHT_GRACE: Duration = Duration.ofMinutes(2)
        val HEARTBEAT: Duration = Duration.ofHours(6)
        val MISSED_LOOKBACK: Duration = Duration.ofHours(24)
    }
}
