package ro.fitnesshub.data.huawei

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

/** A value at one moment (epoch millis), e.g. a heart-rate reading. */
data class TimedValue(val time: Long, val value: Double)

enum class SleepStage { Light, Deep, Rem, Awake }

data class SleepSegment(val start: Long, val end: Long, val stage: SleepStage)

/** One night: segments less than an hour apart belong to the same night. */
data class SleepNight(val start: Long, val end: Long, val segments: List<SleepSegment>)

/** Steps, metres and kcal in one clock hour starting at [start]. */
data class ActivityHour(val start: Long, val steps: Long, val distanceMeters: Double, val kcal: Double)

/** Average Huawei stress score (1–99) of one day. */
data class StressDay(val date: LocalDate, val average: Int, val readings: Int)

/** Everything the import writes, already grouped the way Health Connect stores it. */
data class HuaweiImportData(
    /** Heart-rate readings per day (one Health Connect record per day). */
    val heartRate: Map<LocalDate, List<TimedValue>>,
    val restingHeartRate: List<TimedValue>,
    val sleepNights: List<SleepNight>,
    val activityHours: List<ActivityHour>,
    val oxygenSaturation: List<TimedValue>,
    val weightKg: List<TimedValue>,
    val stressDays: List<StressDay>,
) {
    /** Every day that has any data, for refreshing the daily totals afterwards. */
    val days: Set<LocalDate> get() = heartRate.keys + stressDays.map { it.date }

    val isEmpty: Boolean
        get() = heartRate.isEmpty() && restingHeartRate.isEmpty() && sleepNights.isEmpty() &&
            activityHours.isEmpty() && stressDays.isEmpty()
}

/**
 * Collects readings from the export files and turns them into [HuaweiImportData]. Pure Kotlin:
 * no files, no Health Connect, so it is unit-tested (HuaweiImportBuilderTest).
 * Readings outside sensible ranges (a heart rate of 0, a stress score of 255…) are dropped.
 *
 * Huawei keys used (see "Health detail data-Data Field Description.xlsx" in the export):
 *  DATA_POINT_DYNAMIC_HEARTRATE "60.0" · DATA_POINT_NEW_REST_HEARTRATE "64.0" · STRESS {"stressScore":45}
 *  PROFESSIONAL_SLEEP_SHALLOW / _DEEP / _DREAM (REM) / _WAKE (time ranges; naps "_NOON" are skipped)
 *  BLOOD_OXYGEN_SATURATION {"avgSaturation":98.0} · WEIGHT_BODYFAT_BROAD {"bodyWeight":76.1,…}
 */
class HuaweiImportBuilder(private val zone: ZoneId) {

    private val heartRate = mutableListOf<TimedValue>()
    private val restingHeartRate = mutableListOf<TimedValue>()
    private val stress = mutableListOf<TimedValue>()
    private val oxygen = mutableListOf<TimedValue>()
    private val weight = mutableListOf<TimedValue>()
    private val sleep = mutableListOf<SleepSegment>()

    /** Steps, metres and small calories per clock hour (key = the hour's start, epoch millis). */
    private val hours = sortedMapOf<Long, DoubleArray>()

    fun add(sample: HuaweiSample) {
        when (sample.key) {
            "DATA_POINT_DYNAMIC_HEARTRATE" -> addIn(heartRate, sample.start, sample.value.toDoubleOrNull(), 25.0..250.0)
            "DATA_POINT_NEW_REST_HEARTRATE" -> addIn(restingHeartRate, sample.start, sample.value.toDoubleOrNull(), 25.0..200.0)
            "STRESS" -> addIn(stress, sample.start, number(sample.value, "stressScore"), 1.0..99.0)
            "BLOOD_OXYGEN_SATURATION" -> addIn(oxygen, sample.start, number(sample.value, "avgSaturation"), 70.0..100.0)
            "WEIGHT_BODYFAT_BROAD" -> addIn(weight, sample.start, number(sample.value, "bodyWeight"), 20.0..300.0)
            "PROFESSIONAL_SLEEP_SHALLOW" -> addSleep(sample, SleepStage.Light)
            "PROFESSIONAL_SLEEP_DEEP" -> addSleep(sample, SleepStage.Deep)
            "PROFESSIONAL_SLEEP_DREAM" -> addSleep(sample, SleepStage.Rem)
            "PROFESSIONAL_SLEEP_WAKE" -> addSleep(sample, SleepStage.Awake)
        }
    }

    fun add(minute: HuaweiMinute) {
        if (minute.steps <= 0 && minute.distanceMeters <= 0 && minute.calories <= 0) return
        val hour = minute.start - Math.floorMod(minute.start, HOUR_MS)
        val totals = hours.getOrPut(hour) { DoubleArray(3) }
        totals[0] += minute.steps.toDouble()
        totals[1] += minute.distanceMeters
        totals[2] += minute.calories
    }

    fun build(): HuaweiImportData = HuaweiImportData(
        heartRate = heartRate.sortedBy { it.time }.groupBy { dateOf(it.time) },
        restingHeartRate = restingHeartRate.sortedBy { it.time },
        sleepNights = nights(),
        activityHours = hours.map { (start, t) -> ActivityHour(start, t[0].toLong(), t[1], t[2] / 1000) },
        oxygenSaturation = oxygen.sortedBy { it.time },
        weightKg = weight.sortedBy { it.time },
        stressDays = stress.groupBy { dateOf(it.time) }.toSortedMap().map { (date, values) ->
            StressDay(date, values.map { it.value }.average().roundToInt(), values.size)
        },
    )

    /**
     * Sleep segments in time order; a gap of an hour or more starts a new night. Huawei stores one
     * segment per minute, so touching segments of the same stage are joined into one stretch.
     */
    private fun nights(): List<SleepNight> {
        val result = mutableListOf<SleepNight>()
        var current = mutableListOf<SleepSegment>()
        for (segment in sleep.sortedBy { it.start }.distinct()) {
            val last = current.lastOrNull()
            when {
                last == null -> current += segment
                segment.start - current.maxOf { it.end } >= HOUR_MS -> {
                    result += SleepNight(current.first().start, current.maxOf { it.end }, current)
                    current = mutableListOf(segment)
                }
                segment.stage == last.stage && segment.start <= last.end ->
                    current[current.lastIndex] = last.copy(end = maxOf(last.end, segment.end))
                else -> current += segment
            }
        }
        if (current.isNotEmpty()) result += SleepNight(current.first().start, current.maxOf { it.end }, current)
        return result
    }

    private fun addSleep(sample: HuaweiSample, stage: SleepStage) {
        if (sample.end > sample.start) sleep += SleepSegment(sample.start, sample.end, stage)
    }

    private fun addIn(list: MutableList<TimedValue>, time: Long, value: Double?, allowed: ClosedFloatingPointRange<Double>) {
        if (value != null && value in allowed && time > 0) list += TimedValue(time, value)
    }

    private fun dateOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    private companion object {
        const val HOUR_MS = 3_600_000L

        /** The number after "name": in a small JSON text such as {"stressScore":45}; null if missing. */
        fun number(json: String, name: String): Double? =
            Regex("\"$name\"\\s*:\\s*(-?[0-9.]+)").find(json)?.groupValues?.get(1)?.toDoubleOrNull()
    }
}
