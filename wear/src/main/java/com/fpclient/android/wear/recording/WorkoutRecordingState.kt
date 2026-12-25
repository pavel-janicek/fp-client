package com.fpclient.android.wear.recording

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

@Serializable
enum class WorkoutStatus { IDLE, RECORDING, PAUSED, STOPPED }

@Serializable
enum class WorkoutActivityType(val label: String) {
    RUN("Run"),
    WALK("Walk"),
    HIKE("Hike"),
    BIKE("Bike"),
    OTHER("Other");

    companion object {
        fun fromStorage(value: String?): WorkoutActivityType =
            entries.firstOrNull { it.name == value } ?: RUN
    }
}

enum class WorkoutHeartRateZone(val label: String) {
    EASY("EASY"),
    AEROBIC("AEROBIC"),
    TEMPO("TEMPO"),
    THRESHOLD("THRESHOLD"),
    PEAK("PEAK");

    companion object {
        const val GENERIC_MAX_HEART_RATE_BPM = 190

        fun fromBpm(bpm: Int?): WorkoutHeartRateZone? {
            if (bpm == null || bpm !in 1..300) return null
            val percent = bpm * 100 / GENERIC_MAX_HEART_RATE_BPM
            return when {
                percent < 60 -> EASY
                percent < 70 -> AEROBIC
                percent < 80 -> TEMPO
                percent < 90 -> THRESHOLD
                else -> PEAK
            }
        }
    }
}

@Serializable
data class WorkoutSessionSnapshot(
    val status: WorkoutStatus,
    val startedAtEpochMs: Long,
    val accumulatedMovingMs: Long,
    val resumedAtEpochMs: Long?,
    val activityType: WorkoutActivityType = WorkoutActivityType.RUN,
    /** Monotonic start timestamp used for live elapsed-time display. */
    val sessionStartElapsedRealtimeMs: Long = 0L,
) {
    fun elapsedMsAt(nowEpochMs: Long): Long = (nowEpochMs - startedAtEpochMs).coerceAtLeast(0L)

    /**
     * Live elapsed time for display. Prefers the monotonic session start captured when the
     * workout began, so the readout keeps advancing while the watch is awake even if a time-sync
     * steps the wall clock backwards (which freezes an [elapsedMsAt] readout at 0 until the wall
     * clock passes the original start). Snapshots persisted before the monotonic field existed
     * (or restored after a reboot, where the monotonic clock restarted) fall back to wall-clock.
     */
    fun liveElapsedMs(nowElapsedRealtimeMs: Long, nowEpochMs: Long): Long =
        if (sessionStartElapsedRealtimeMs > 0L && nowElapsedRealtimeMs >= sessionStartElapsedRealtimeMs) {
            nowElapsedRealtimeMs - sessionStartElapsedRealtimeMs
        } else {
            elapsedMsAt(nowEpochMs)
        }

    fun movingMsAt(nowEpochMs: Long): Long = accumulatedMovingMs +
        (resumedAtEpochMs?.let { (nowEpochMs - it).coerceAtLeast(0L) } ?: 0L)

    /**
     * True when this workout is still marked ongoing but began before the watch last booted. A
     * reboot kills the service without a STOP, and nothing restarts it — a START_STICKY service is
     * not brought back across a reboot — so the stored session would claim RECORDING forever (the
     * tile said so) and the next Start would resume it, hours later, instead of beginning anew.
     */
    fun isInterruptedByReboot(nowElapsedRealtimeMs: Long, nowEpochMs: Long): Boolean =
        (status == WorkoutStatus.RECORDING || status == WorkoutStatus.PAUSED) &&
            startedAtEpochMs < nowEpochMs - nowElapsedRealtimeMs
}

@Serializable
data class WorkoutTrackEvent(
    val timeEpochMs: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val altitudeMeters: Double? = null,
    val accuracyMeters: Double? = null,
    val heartRateBpm: Int? = null,
    val steps: Int? = null,
    val rawStepCounter: Float? = null,
    val boundary: String? = null,
)

data class WorkoutSensorAvailability(
    val gps: Boolean = false,
    val healthServices: Boolean = false,
    val heartRate: Boolean = false,
    val steps: Boolean = false,
    /**
     * True when the PPG reports it has no skin contact (SENSOR_STATUS_NO_CONTACT) — the watch is off
     * the wrist. This is the #1 real-world cause of a "--" readout, and it is not a bug: the sensor
     * is emitting no samples because there is nothing to measure. Surfaced so the UI can say
     * "NO CONTACT" instead of a bare "--" that looks broken.
     */
    val noContact: Boolean = false,
)

data class WorkoutRecordingSnapshot(
    val session: WorkoutSessionSnapshot? = null,
    val elapsedMs: Long = 0L,
    val movingMs: Long = 0L,
    val heartRateBpm: Int? = null,
    /**
     * Wall-clock time [heartRateBpm] was measured during this service run; null when the value
     * was only replayed from the track file (e.g. after a restart). Lets the UI blank a reading
     * that has gone stale instead of showing it as live indefinitely.
     */
    val heartRateAtEpochMs: Long? = null,
    val distanceMeters: Double = 0.0,
    val paceSecondsPerKm: Long? = null,
    val steps: Int = 0,
    val availability: WorkoutSensorAvailability = WorkoutSensorAvailability(),
    val errorMessage: String? = null,
    val pendingSyncCount: Int = 0,
) {
    val status: WorkoutStatus get() = session?.status ?: WorkoutStatus.IDLE
}

/** A workout stopped sooner than this is an accidental tap: it is dropped, not uploaded. */
const val MIN_WORKOUT_MS = 10_000L

/**
 * True when a workout stopped now is too short to keep. Takes the longer of the wall-clock and
 * monotonic durations, so a time sync that steps the clock back cannot drop a real workout.
 */
fun WorkoutSessionSnapshot.isTooShortToKeep(nowElapsedRealtimeMs: Long, nowEpochMs: Long): Boolean =
    maxOf(elapsedMsAt(nowEpochMs), liveElapsedMs(nowElapsedRealtimeMs, nowEpochMs)) < MIN_WORKOUT_MS

object WorkoutSessionTransitions {
    fun start(
        nowEpochMs: Long,
        activityType: WorkoutActivityType = WorkoutActivityType.RUN,
        nowElapsedRealtimeMs: Long = 0L,
    ) = WorkoutSessionSnapshot(
        status = WorkoutStatus.RECORDING,
        startedAtEpochMs = nowEpochMs,
        accumulatedMovingMs = 0L,
        resumedAtEpochMs = nowEpochMs,
        sessionStartElapsedRealtimeMs = nowElapsedRealtimeMs,
        activityType = activityType,
    )

    fun pause(session: WorkoutSessionSnapshot, nowEpochMs: Long): WorkoutSessionSnapshot? =
        session.takeIf { it.status == WorkoutStatus.RECORDING }?.copy(
            status = WorkoutStatus.PAUSED,
            accumulatedMovingMs = session.movingMsAt(nowEpochMs),
            resumedAtEpochMs = null,
        )

    fun resume(session: WorkoutSessionSnapshot, nowEpochMs: Long): WorkoutSessionSnapshot? =
        session.takeIf { it.status == WorkoutStatus.PAUSED }?.copy(
            status = WorkoutStatus.RECORDING,
            resumedAtEpochMs = nowEpochMs,
        )

    fun stop(session: WorkoutSessionSnapshot, nowEpochMs: Long): WorkoutSessionSnapshot = session.copy(
        status = WorkoutStatus.STOPPED,
        accumulatedMovingMs = session.movingMsAt(nowEpochMs),
        resumedAtEpochMs = null,
    )
}

/**
 * How old a BPM may be and still be shown. The PPG delivers ~1 Hz, so anything older means the
 * readings stopped; a frozen number would be read as live.
 */
const val HEART_RATE_STALE_MS = 15_000L

/**
 * [WorkoutRecordingSnapshot.heartRateBpm] if it was measured within [HEART_RATE_STALE_MS] of
 * [nowEpochMs], else null. A value with no measurement time (replayed from the track after a
 * restart) is never shown as live.
 */
fun WorkoutRecordingSnapshot.liveHeartRateBpm(nowEpochMs: Long): Int? {
    val bpm = heartRateBpm ?: return null
    val measuredAt = heartRateAtEpochMs ?: return null
    return bpm.takeIf { nowEpochMs - measuredAt <= HEART_RATE_STALE_MS }
}

object WorkoutRecordingBus {
    private val mutableState = MutableStateFlow(WorkoutRecordingSnapshot())
    val state: StateFlow<WorkoutRecordingSnapshot> = mutableState

    /**
     * Publishes the live workout. The recording service knows nothing about the sync queue, so the
     * pending count is carried over; it used to be reset to 0 by every tick of a running workout.
     */
    fun publish(snapshot: WorkoutRecordingSnapshot) {
        mutableState.update { snapshot.copy(pendingSyncCount = it.pendingSyncCount) }
    }

    fun publishPendingCount(count: Int) {
        mutableState.update { it.copy(pendingSyncCount = count.coerceAtLeast(0)) }
    }
}

object WorkoutMath {
    /** Fixes with worse accuracy are dropped live. 50 m is lenient for wearable GPS (which often reports 20–40 m); tighter filtering would starve live distance. */
    const val MAX_ACCURACY_METERS = 50.0
    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val MIN_PACE_DISTANCE_METERS = 10.0

    fun isAcceptableAccuracy(accuracyMeters: Double): Boolean =
        accuracyMeters in 0.0..MAX_ACCURACY_METERS

    fun distanceMeters(latitude1: Double, longitude1: Double, latitude2: Double, longitude2: Double): Double {
        val deltaLatitude = Math.toRadians(latitude2 - latitude1)
        val deltaLongitude = Math.toRadians(longitude2 - longitude1)
        val haversine = kotlin.math.sin(deltaLatitude / 2).let { it * it } +
            kotlin.math.cos(Math.toRadians(latitude1)) * kotlin.math.cos(Math.toRadians(latitude2)) *
            kotlin.math.sin(deltaLongitude / 2).let { it * it }
        return 2 * EARTH_RADIUS_METERS * kotlin.math.asin(kotlin.math.sqrt(haversine.coerceIn(0.0, 1.0)))
    }

    /**
     * Wall-clock time of a sensor sample. [eventNanos] is `SensorEvent.timestamp`, on the
     * `elapsedRealtimeNanos` clock; batched or buffered samples arrive late, so the delivery time
     * is not the measurement time. Never in the future, which a clock skew could otherwise give,
     * and never before [notBeforeEpochMs]: an on-change sensor replays its last, pre-workout value
     * on registration, and that sample must not land before the workout's START.
     */
    fun sensorEventEpochMs(eventNanos: Long, nowEpochMs: Long, nowElapsedNanos: Long, notBeforeEpochMs: Long = 0L): Long {
        val ageMs = ((nowElapsedNanos - eventNanos) / 1_000_000L).coerceAtLeast(0L)
        return maxOf(nowEpochMs - ageMs, minOf(notBeforeEpochMs, nowEpochMs))
    }

    fun paceSecondsPerKm(movingMs: Long, distanceMeters: Double): Long? {
        if (movingMs <= 0L || distanceMeters < MIN_PACE_DISTANCE_METERS) return null
        return (movingMs / 1000.0 / (distanceMeters / 1000.0)).toLong().coerceAtLeast(0L)
    }
}

class WorkoutMetricsAccumulator {
    private var lastLatitude: Double? = null
    private var lastLongitude: Double? = null
    var heartRateBpm: Int? = null
        private set
    var distanceMeters: Double = 0.0
        private set
    var steps: Int = 0
        private set
    var rawStepCounter: Float? = null
        private set

    fun add(event: WorkoutTrackEvent) {
        event.heartRateBpm?.takeIf { it in 1..300 }?.let { heartRateBpm = it }
        event.steps?.let { steps = maxOf(steps, it) }
        event.rawStepCounter?.let { rawStepCounter = it }

        if (event.boundary != null) {
            clearSegment()
        }

        val latitude = event.latitude
        val longitude = event.longitude
        val accuracy = event.accuracyMeters
        if (latitude == null || longitude == null || accuracy == null ||
            !WorkoutMath.isAcceptableAccuracy(accuracy) || latitude !in -90.0..90.0 || longitude !in -180.0..180.0
        ) return

        val previousLatitude = lastLatitude
        val previousLongitude = lastLongitude
        if (previousLatitude != null && previousLongitude != null) {
            distanceMeters += WorkoutMath.distanceMeters(previousLatitude, previousLongitude, latitude, longitude)
        }
        lastLatitude = latitude
        lastLongitude = longitude
    }

    fun clearSegment() {
        lastLatitude = null
        lastLongitude = null
    }
}