package ro.fitnesshub.data.huawei

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class HuaweiImportBuilderTest {

    private val zone = ZoneOffset.UTC
    private val hour = 3_600_000L
    private val minute = 60_000L

    /** Epoch millis of 2026-11-0[day] at [h]:[m] UTC. */
    private fun at(day: Int, h: Int, m: Int = 0) =
        LocalDate.of(2026, 11, day).atTime(h, m).toInstant(ZoneOffset.UTC).toEpochMilli()

    private fun sample(key: String, start: Long, value: String = "", end: Long = start) = HuaweiSample(key, start, end, value)

    // ---- Reader: the JSON layout of the export ----

    @Test
    fun reader_healthDetail_streamsEverySamplePoint() {
        val json = """
            [{"recordId":"a","timeZone":"+0200","samplePoints":[
               {"key":"STRESS","startTime":1,"endTime":2,"unit":"0","value":"{\"stressScore\":45}"},
               {"key":"DATA_POINT_DYNAMIC_HEARTRATE","startTime":3,"endTime":3,"value":"60.0"}]},
             {"recordId":"b","samplePoints":[{"key":"PROFESSIONAL_SLEEP_DEEP","startTime":5,"endTime":9,"value":""}]}]
        """.trimIndent()
        val read = mutableListOf<HuaweiSample>()
        HuaweiExportReader.readHealthDetail(json.byteInputStream()) { read += it }
        assertEquals(
            listOf(
                HuaweiSample("STRESS", 1, 2, """{"stressScore":45}"""),
                HuaweiSample("DATA_POINT_DYNAMIC_HEARTRATE", 3, 3, "60.0"),
                HuaweiSample("PROFESSIONAL_SLEEP_DEEP", 5, 9, ""),
            ),
            read,
        )
    }

    @Test
    fun reader_sportPerMinute_sumsEachMinute() {
        val json = """
            [{"recordDay":20261108,"sportDataUserData":[
               {"startTime":60000,"endTime":120000,"sportBasicInfos":[{"steps":14,"distance":9,"calorie":160,"altitude":0.0}]}]}]
        """.trimIndent()
        val read = mutableListOf<HuaweiMinute>()
        HuaweiExportReader.readSportPerMinute(json.byteInputStream()) { read += it }
        assertEquals(listOf(HuaweiMinute(start = 60_000, steps = 14, distanceMeters = 9.0, calories = 160.0)), read)
    }

    // ---- Builder ----

    @Test
    fun heartRate_isGroupedByDay_andNonsenseIsDropped() {
        val b = HuaweiImportBuilder(zone)
        b.add(sample("DATA_POINT_DYNAMIC_HEARTRATE", at(7, 23), "70.0"))
        b.add(sample("DATA_POINT_DYNAMIC_HEARTRATE", at(8, 1), "60.0"))
        b.add(sample("DATA_POINT_DYNAMIC_HEARTRATE", at(8, 2), "0.0")) // sensor glitch
        b.add(sample("DATA_POINT_DYNAMIC_HEARTRATE", at(8, 3), "not a number"))
        val data = b.build()
        assertEquals(setOf(LocalDate.of(2026, 11, 7), LocalDate.of(2026, 11, 8)), data.heartRate.keys)
        assertEquals(listOf(60.0), data.heartRate.getValue(LocalDate.of(2026, 11, 8)).map { it.value })
    }

    @Test
    fun valuesInsideSmallJson_areRead() {
        val b = HuaweiImportBuilder(zone)
        b.add(sample("STRESS", at(8, 10), """{"stressScore":40}"""))
        b.add(sample("STRESS", at(8, 11), """{"stressScore":61}"""))
        b.add(sample("STRESS", at(8, 12), """{"stressScore":255}""")) // out of range: dropped
        b.add(sample("BLOOD_OXYGEN_SATURATION", at(8, 3), """{"avgSaturation":97.0}"""))
        b.add(sample("WEIGHT_BODYFAT_BROAD", at(8, 7), """{"age":20,"bodyWeight":76.1,"height":168}"""))
        b.add(sample("DATA_POINT_NEW_REST_HEARTRATE", at(8, 8), "64.0"))
        val data = b.build()
        assertEquals(listOf(StressDay(LocalDate.of(2026, 11, 8), average = 51, readings = 2)), data.stressDays)
        assertEquals(97.0, data.oxygenSaturation.single().value, 0.0)
        assertEquals(76.1, data.weightKg.single().value, 0.0)
        assertEquals(64.0, data.restingHeartRate.single().value, 0.0)
    }

    @Test
    fun sleepSegments_makeNights_naps_areSkipped() {
        val b = HuaweiImportBuilder(zone)
        // Night 1: 23:00–07:00 with a 20-minute awake gap in the data.
        b.add(sample("PROFESSIONAL_SLEEP_SHALLOW", at(7, 23), end = at(8, 2)))
        b.add(sample("PROFESSIONAL_SLEEP_DEEP", at(8, 2), end = at(8, 4)))
        b.add(sample("PROFESSIONAL_SLEEP_DREAM", at(8, 4, 20), end = at(8, 7)))
        b.add(sample("PROFESSIONAL_SLEEP_NOON", at(8, 13), end = at(8, 14))) // nap: not a night
        // Night 2, the next evening.
        b.add(sample("PROFESSIONAL_SLEEP_SHALLOW", at(8, 23), end = at(9, 6)))
        val nights = b.build().sleepNights
        assertEquals(2, nights.size)
        assertEquals(at(7, 23), nights[0].start)
        assertEquals(at(8, 7), nights[0].end)
        assertEquals(listOf(SleepStage.Light, SleepStage.Deep, SleepStage.Rem), nights[0].segments.map { it.stage })
        assertEquals(at(8, 23), nights[1].start)
    }

    @Test
    fun minuteSegments_ofTheSameStage_becomeOneStretch() {
        val b = HuaweiImportBuilder(zone)
        // Huawei writes one segment per minute.
        (0 until 3).forEach { b.add(sample("PROFESSIONAL_SLEEP_SHALLOW", at(8, 1, it), end = at(8, 1, it + 1))) }
        (3 until 5).forEach { b.add(sample("PROFESSIONAL_SLEEP_DEEP", at(8, 1, it), end = at(8, 1, it + 1))) }
        b.add(sample("PROFESSIONAL_SLEEP_SHALLOW", at(8, 1, 5), end = at(8, 1, 6)))
        val night = b.build().sleepNights.single()
        assertEquals(
            listOf(
                SleepSegment(at(8, 1, 0), at(8, 1, 3), SleepStage.Light),
                SleepSegment(at(8, 1, 3), at(8, 1, 5), SleepStage.Deep),
                SleepSegment(at(8, 1, 5), at(8, 1, 6), SleepStage.Light),
            ),
            night.segments,
        )
    }

    @Test
    fun minutes_addUpPerHour_caloriesBecomeKcal() {
        val b = HuaweiImportBuilder(zone)
        b.add(HuaweiMinute(at(8, 9, 0), steps = 100, distanceMeters = 70.0, calories = 5_000.0))
        b.add(HuaweiMinute(at(8, 9, 59), steps = 50, distanceMeters = 30.0, calories = 3_000.0))
        b.add(HuaweiMinute(at(8, 10, 0), steps = 10, distanceMeters = 7.0, calories = 500.0))
        b.add(HuaweiMinute(at(8, 11, 0), steps = 0, distanceMeters = 0.0, calories = 0.0)) // nothing: no record
        val hours = b.build().activityHours
        assertEquals(listOf(at(8, 9), at(8, 10)), hours.map { it.start })
        assertEquals(ActivityHour(at(8, 9), steps = 150, distanceMeters = 100.0, kcal = 8.0), hours[0])
        assertTrue(hours.all { it.start % hour == 0L && it.start % minute == 0L })
    }

    @Test
    fun days_coverAnyData_emptyExport_isEmpty() {
        assertTrue(HuaweiImportBuilder(zone).build().isEmpty)
        val b = HuaweiImportBuilder(zone)
        b.add(sample("STRESS", at(6, 10), """{"stressScore":30}"""))
        b.add(sample("DATA_POINT_DYNAMIC_HEARTRATE", at(8, 10), "60.0"))
        assertEquals(setOf(LocalDate.of(2026, 11, 6), LocalDate.of(2026, 11, 8)), b.build().days)
    }
}
