package ro.fitnesshub.data.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToLong
import kotlin.reflect.KClass

/**
 * Reads data from Health Connect. Gadgetbridge writes the watch data there,
 * so this class never talks to the watch or to Bluetooth.
 */
class HealthConnectSource(private val context: Context) : HealthDataSource {

    override val name = "Health Connect"

    private val client: HealthConnectClient by lazy { HealthConnectClient.getOrCreate(context) }

    /** One of HealthConnectClient.SDK_AVAILABLE / SDK_UNAVAILABLE / SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED. */
    fun sdkStatus(): Int = HealthConnectClient.getSdkStatus(context)

    override suspend fun isAvailable(): Boolean = sdkStatus() == HealthConnectClient.SDK_AVAILABLE

    suspend fun grantedPermissions(): Set<String> =
        client.permissionController.getGrantedPermissions()

    /** Android 15+ / recent Health Connect versions let apps read while closed (WorkManager sync). */
    fun backgroundReadSupported(): Boolean =
        client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_IN_BACKGROUND) ==
            HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

    fun historyReadSupported(): Boolean =
        client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY) ==
            HealthConnectFeatures.FEATURE_STATUS_AVAILABLE

    suspend fun canReadHistory(): Boolean =
        historyReadSupported() && HealthPermissions.HISTORY in grantedPermissions()

    suspend fun canReadInBackground(): Boolean =
        backgroundReadSupported() && HealthPermission.PERMISSION_READ_HEALTH_DATA_IN_BACKGROUND in grantedPermissions()

    /**
     * Heart rate and active calories recorded by the watch during a gym session.
     * Returns null when neither may be read.
     */
    suspend fun readWorkoutStats(from: Instant, to: Instant): WorkoutStats? {
        val granted = grantedPermissions()
        val metrics = buildSet<AggregateMetric<*>> {
            if (HealthPermission.getReadPermission(HeartRateRecord::class) in granted) {
                add(HeartRateRecord.BPM_AVG)
                add(HeartRateRecord.BPM_MAX)
            }
            if (HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class) in granted) {
                add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
            }
        }
        if (metrics.isEmpty()) return null
        val result = client.aggregate(AggregateRequest(metrics, TimeRangeFilter.between(from, to)))
        return WorkoutStats(
            avgHr = result[HeartRateRecord.BPM_AVG],
            maxHr = result[HeartRateRecord.BPM_MAX],
            activeKcal = result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories,
        )
    }

    suspend fun canWriteWorkouts(): Boolean =
        HealthPermission.getWritePermission(ExerciseSessionRecord::class) in grantedPermissions()

    /**
     * Saves a finished gym session as a strength-training session, so other apps see it.
     * The client id makes a second call update the same record instead of adding a copy.
     */
    suspend fun writeGymSession(sessionId: Long, title: String?, start: Instant, end: Instant) {
        val rules = ZoneId.systemDefault().rules
        client.insertRecords(
            listOf(
                ExerciseSessionRecord(
                    startTime = start,
                    startZoneOffset = rules.getOffset(start),
                    endTime = end,
                    endZoneOffset = rules.getOffset(end),
                    metadata = Metadata.manualEntry(clientRecordId = gymClientId(sessionId), clientRecordVersion = end.toEpochMilli()),
                    exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
                    title = title,
                ),
            ),
        )
    }

    suspend fun deleteGymSession(sessionId: Long) {
        client.deleteRecords(ExerciseSessionRecord::class, emptyList(), listOf(gymClientId(sessionId)))
    }

    private fun gymClientId(sessionId: Long) = "fitnesshub-gym-$sessionId"

    override suspend fun readDailySummary(date: LocalDate): DailySummary? {
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val dayStart = date.atStartOfDay(zone).toInstant()
        if (!dayStart.isBefore(now)) return null
        val dayEnd = minOf(date.plusDays(1).atStartOfDay(zone).toInstant(), now)

        // Aggregating a type without permission throws, so only ask for what is allowed.
        val granted = grantedPermissions()
        fun canRead(type: KClass<out Record>) = HealthPermission.getReadPermission(type) in granted

        val dayMetrics = buildSet<AggregateMetric<*>> {
            if (canRead(StepsRecord::class)) add(StepsRecord.COUNT_TOTAL)
            if (canRead(DistanceRecord::class)) add(DistanceRecord.DISTANCE_TOTAL)
            if (canRead(ActiveCaloriesBurnedRecord::class)) add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
            if (canRead(TotalCaloriesBurnedRecord::class)) add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
            if (canRead(HeartRateRecord::class)) {
                add(HeartRateRecord.BPM_AVG)
                add(HeartRateRecord.BPM_MIN)
                add(HeartRateRecord.BPM_MAX)
            }
            if (canRead(RestingHeartRateRecord::class)) add(RestingHeartRateRecord.BPM_AVG)
        }
        val canReadSleep = canRead(SleepSessionRecord::class)
        if (dayMetrics.isEmpty() && !canReadSleep) return null

        // Health Connect de-duplicates overlapping sources (phone + watch) in aggregates.
        val day = if (dayMetrics.isNotEmpty()) {
            client.aggregate(
                AggregateRequest(
                    metrics = dayMetrics,
                    timeRangeFilter = TimeRangeFilter.between(dayStart, dayEnd),
                ),
            )
        } else {
            null
        }

        // "Last night" = the night that ended on this date.
        val sleep = if (canReadSleep) {
            val nightStart = date.minusDays(1).atTime(18, 0).atZone(zone).toInstant()
            val nightEnd = minOf(date.atTime(18, 0).atZone(zone).toInstant(), now)
            client.aggregate(
                AggregateRequest(
                    metrics = setOf(SleepSessionRecord.SLEEP_DURATION_TOTAL),
                    timeRangeFilter = TimeRangeFilter.between(nightStart, nightEnd),
                ),
            )
        } else {
            null
        }

        // Health Connect's totals can be empty although the records are there (an app missing from
        // its priority list): then add up the records ourselves, from one app (see RawTotals).
        val rawSources = mutableSetOf<String>()
        suspend fun <T : Record> rawTotal(type: KClass<T>, from: Instant, to: Instant, value: (T) -> Double): Double? {
            if (!canRead(type)) return null
            val total = RawTotals.fromOneSource(
                readAll(type, from, to).map { RawTotals.Entry(it.metadata.dataOrigin.packageName, value(it)) },
            ) ?: return null
            rawSources += total.source
            return total.value
        }
        val restingHr = day?.get(RestingHeartRateRecord.BPM_AVG)
            ?: if (canRead(RestingHeartRateRecord::class)) {
                RawTotals.averageFromOneSource(
                    readAll(RestingHeartRateRecord::class, dayStart, dayEnd)
                        .map { RawTotals.Entry(it.metadata.dataOrigin.packageName, it.beatsPerMinute.toDouble()) },
                )?.let { rawSources += it.source; it.value.roundToLong() }
            } else {
                null
            }
        val steps = day?.get(StepsRecord.COUNT_TOTAL)
            ?: rawTotal(StepsRecord::class, dayStart, dayEnd) { it.count.toDouble() }?.toLong()
        val distanceMeters = day?.get(DistanceRecord.DISTANCE_TOTAL)?.inMeters
            ?: rawTotal(DistanceRecord::class, dayStart, dayEnd) { it.distance.inMeters }
        val aggregatedActive = day?.get(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.inKilocalories
        val activeKcal = aggregatedActive
            ?: rawTotal(ActiveCaloriesBurnedRecord::class, dayStart, dayEnd) { it.energy.inKilocalories }
        // Health Connect's total = what the apps in its priority list wrote + its own estimate of the
        // calories burned at rest. If the active calories had to be added up from raw records, its
        // total left the watch out: take the watch's own total, or the estimate + the active calories.
        val aggregatedTotal = day?.get(TotalCaloriesBurnedRecord.ENERGY_TOTAL)?.inKilocalories
        val totalKcal = if (aggregatedActive == null && activeKcal != null) {
            rawTotal(TotalCaloriesBurnedRecord::class, dayStart, dayEnd) { it.energy.inKilocalories }
                ?: aggregatedTotal?.plus(activeKcal)
        } else {
            aggregatedTotal
        }
        val sleepMinutes = sleep?.get(SleepSessionRecord.SLEEP_DURATION_TOTAL)?.toMinutes()
            ?: if (canReadSleep) {
                val nightStart = date.minusDays(1).atTime(18, 0).atZone(zone).toInstant()
                val nightEnd = minOf(date.atTime(18, 0).atZone(zone).toInstant(), now)
                rawTotal(SleepSessionRecord::class, nightStart, nightEnd) { session ->
                    val awake = session.stages.filter { mapStage(it.stage) == SleepStageType.AWAKE }.map { it.startTime to it.endTime }
                    RawTotals.asleepMinutes(session.startTime, session.endTime, awake)
                }?.toLong()
            } else {
                null
            }

        val origins = (day?.dataOrigins.orEmpty() + sleep?.dataOrigins.orEmpty()).map { it.packageName } + rawSources

        return DailySummary(
            date = date,
            steps = steps,
            distanceMeters = distanceMeters,
            activeKcal = activeKcal,
            // Health Connect gives its at-rest estimate even when no app measured any activity that
            // day: without active calories from the watch it would be only that estimate, so show nothing.
            totalKcal = totalKcal?.takeIf { activeKcal != null },
            avgHr = day?.get(HeartRateRecord.BPM_AVG),
            minHr = day?.get(HeartRateRecord.BPM_MIN),
            maxHr = day?.get(HeartRateRecord.BPM_MAX),
            restingHr = restingHr,
            sleepMinutes = sleepMinutes,
            sources = origins.toSet(),
        )
    }

    override suspend fun readHeartRate(from: Instant, to: Instant): List<HeartRateSample> =
        readAll(HeartRateRecord::class, from, to).flatMap { record ->
            val source = record.metadata.dataOrigin.packageName
            record.samples.map { HeartRateSample(it.time, it.beatsPerMinute, source) }
        }

    override suspend fun readSleep(from: Instant, to: Instant): List<SleepSession> =
        readAll(SleepSessionRecord::class, from, to).map { record ->
            SleepSession(
                start = record.startTime,
                end = record.endTime,
                stages = record.stages.map { SleepStage(it.startTime, it.endTime, mapStage(it.stage)) },
                source = record.metadata.dataOrigin.packageName,
            )
        }

    override suspend fun readWorkouts(from: Instant, to: Instant): List<Workout> =
        readAll(ExerciseSessionRecord::class, from, to).map { record ->
            Workout(
                start = record.startTime,
                end = record.endTime,
                title = record.title,
                exerciseType = record.exerciseType,
                source = record.metadata.dataOrigin.packageName,
            )
        }

    /** Reads every page of records of one type in a time range. */
    private suspend fun <T : Record> readAll(type: KClass<T>, from: Instant, to: Instant): List<T> {
        val records = mutableListOf<T>()
        var pageToken: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = type,
                    timeRangeFilter = TimeRangeFilter.between(from, to),
                    pageToken = pageToken,
                ),
            )
            records += response.records
            pageToken = response.pageToken
        } while (pageToken != null)
        return records
    }

    private fun mapStage(stage: Int): SleepStageType = when (stage) {
        SleepSessionRecord.STAGE_TYPE_AWAKE,
        SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED,
        SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> SleepStageType.AWAKE
        SleepSessionRecord.STAGE_TYPE_LIGHT -> SleepStageType.LIGHT
        SleepSessionRecord.STAGE_TYPE_DEEP -> SleepStageType.DEEP
        SleepSessionRecord.STAGE_TYPE_REM -> SleepStageType.REM
        SleepSessionRecord.STAGE_TYPE_SLEEPING -> SleepStageType.SLEEPING
        else -> SleepStageType.UNKNOWN
    }

    companion object {
        const val GADGETBRIDGE_PACKAGE = "nodomain.freeyourgadget.gadgetbridge"
        const val HEALTH_CONNECT_PACKAGE = "com.google.android.apps.healthdata"
    }
}
