package io.github.ksvxydv.bunkmath.data.repository

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reactive source of the current local calendar epoch day.
 *
 * ViewModels observe [todayEpochDay] via `flatMapLatest` so crossing midnight, changing the device
 * clock, changing timezone, or returning to the foreground immediately refreshes date-dependent UI.
 */
interface TodayClock {
    val todayEpochDay: StateFlow<Long>
    fun refresh()
}

/**
 * Pure-logic core clock backed by injectable [clockProvider] and [zoneIdProvider] so unit tests
 * can deterministically advance past midnight or switch timezones.
 */
open class ReactiveTodayClock(
    private val clockProvider: () -> Clock = { Clock.systemDefaultZone() },
    private val zoneIdProvider: () -> ZoneId = { ZoneId.systemDefault() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) : TodayClock {

    private val _todayEpochDay = MutableStateFlow(computeEpochDay())
    override val todayEpochDay: StateFlow<Long> = _todayEpochDay.asStateFlow()

    private var midnightJob: Job? = null

    private fun computeEpochDay(): Long {
        val zone = zoneIdProvider()
        val instant = Instant.now(clockProvider())
        return instant.atZone(zone).toLocalDate().toEpochDay()
    }

    /** Recomputes [todayEpochDay] and reschedules the next midnight tick for the current zone. */
    override fun refresh() {
        _todayEpochDay.value = computeEpochDay()
        scheduleNextMidnightTick()
    }

    /** Starts the coroutine delay-until-next-midnight loop. Safe to call repeatedly. */
    fun scheduleNextMidnightTick() {
        midnightJob?.cancel()
        midnightJob = scope.launch {
            while (isActive) {
                val zone = zoneIdProvider()
                val now = Instant.now(clockProvider()).atZone(zone)
                val delayMs = millisUntilNextMidnight(now, zone)
                delay(delayMs)
                _todayEpochDay.value = computeEpochDay()
            }
        }
    }

    fun stopMidnightTick() {
        midnightJob?.cancel()
        midnightJob = null
    }

    companion object {
        internal fun millisUntilNextMidnight(
            now: ZonedDateTime,
            zoneId: ZoneId = now.zone,
        ): Long {
            val zonedNow = now.withZoneSameInstant(zoneId)
            val nextMidnight = LocalDate.from(zonedNow).plusDays(1).atStartOfDay(zoneId)
            return Duration.between(zonedNow, nextMidnight).toMillis().coerceAtLeast(1_000L)
        }
    }
}

/**
 * Production singleton [TodayClock] wired to system date/time/timezone broadcasts,
 * [ProcessLifecycleOwner] `ON_START`, and a coroutine midnight tick.
 */
@Singleton
class SystemTodayClock @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : ReactiveTodayClock() {

    private var started = false

    private val dateTimeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action == Intent.ACTION_DATE_CHANGED ||
                action == Intent.ACTION_TIME_CHANGED ||
                action == Intent.ACTION_TIMEZONE_CHANGED
            ) {
                refresh()
            }
        }
    }

    private val lifecycleObserver = LifecycleEventObserver { _: LifecycleOwner, event: Lifecycle.Event ->
        if (event == Lifecycle.Event.ON_START) {
            refresh()
        }
    }

    /** Registers system broadcasts, process foreground observer, and midnight tick once. */
    fun start() {
        if (started) return
        started = true

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(
            context,
            dateTimeReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        ProcessLifecycleOwner.get().lifecycle.addObserver(lifecycleObserver)
        refresh()
    }
}
