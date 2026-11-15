package ro.fitnesshub.data.coach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.fitnesshub.api.DailyValue
import ro.fitnesshub.api.SetSummary
import ro.fitnesshub.data.db.CoachSetRow
import ro.fitnesshub.data.db.DailySummaryEntity
import ro.fitnesshub.data.db.StressDayEntity
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class SummaryBuilderTest {

    private val zone: ZoneId = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 11, 14)

    /** Epoch millis of [daysAgo] days before today at [hour]:00 UTC. */
    private fun at(daysAgo: Long, hour: Int = 18) =
        today.minusDays(daysAgo).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private fun set(name: String, muscle: String, daysAgo: Long, kg: Double, reps: Int, hour: Int = 18) =
        CoachSetRow(name, muscle, at(daysAgo, hour), kg, reps)

    private fun day(daysAgo: Long, sleepMinutes: Long? = null, restingHr: Long? = null) = DailySummaryEntity(
        date = today.minusDays(daysAgo).toString(),
        steps = 9000, distanceMeters = null, activeKcal = null, totalKcal = null,
        avgHr = null, minHr = null, maxHr = null, restingHr = restingHr, sleepMinutes = sleepMinutes,
        sources = "com.example.watch", syncedAt = 0,
    )

    @Test
    fun setsAreGroupedByExerciseAndDay_onlyTheDayIsKept() {
        val summary = SummaryBuilder.build(
            today, zone,
            sets = listOf(
                set("Squat", "quads", 3, 100.0, 5),
                set("Bench Press", "chest", 3, 80.0, 8, hour = 9),
                set("Bench Press", "chest", 3, 82.5, 6, hour = 19), // second workout the same day
                set("Bench Press", "chest", 10, 80.0, 6),
            ),
            days = emptyList(),
        )
        assertEquals("2026-11-14", summary.today)
        assertEquals(listOf("Bench Press", "Squat"), summary.lifts.map { it.exercise })
        val bench = summary.lifts.first()
        assertEquals("chest", bench.muscle)
        assertEquals(listOf("2026-11-04", "2026-11-11"), bench.sessions.map { it.date })
        assertEquals(listOf(SetSummary(80.0, 8), SetSummary(82.5, 6)), bench.sessions.last().sets)
    }

    @Test
    fun onlyTheLastEightWeeksAreIncluded() {
        assertEquals(LocalDate.of(2026, 9, 20), SummaryBuilder.firstDay(today)) // 56 days, today included
        val summary = SummaryBuilder.build(
            today, zone,
            sets = listOf(set("Squat", "quads", 55, 100.0, 5), set("Deadlift", "back", 56, 140.0, 5)),
            days = listOf(day(55, sleepMinutes = 420), day(56, sleepMinutes = 420)),
        )
        assertEquals(listOf("Squat"), summary.lifts.map { it.exercise })
        assertEquals(1, summary.sleep.size)
    }

    @Test
    fun sleepInHours_restingHr_andEmptyDaysLeftOut() {
        val summary = SummaryBuilder.build(
            today, zone,
            sets = emptyList(),
            days = listOf(day(2, sleepMinutes = 425, restingHr = 58), day(1, sleepMinutes = 0), day(0)),
        )
        assertEquals(listOf(DailyValue("2026-11-12", 7.1)), summary.sleep) // 425 min = 7.08 h
        assertEquals(listOf(DailyValue("2026-11-12", 58.0)), summary.restingHr)
    }

    @Test
    fun stress_lastEightWeeksOnly_inDateOrder() {
        val summary = SummaryBuilder.build(
            today, zone,
            sets = emptyList(),
            days = emptyList(),
            stress = listOf(
                StressDayEntity(today.minusDays(1).toString(), averageScore = 45, readings = 20),
                StressDayEntity(today.minusDays(3).toString(), averageScore = 38, readings = 31),
                StressDayEntity(today.minusDays(60).toString(), averageScore = 70, readings = 12), // too old
            ),
        )
        assertEquals(listOf(DailyValue("2026-11-11", 38.0), DailyValue("2026-11-13", 45.0)), summary.stress)
        assertEquals(2, SummaryBuilder.overview(summary).stressDays)
    }

    @Test
    fun overview_countsWhatIsSent() {
        val summary = SummaryBuilder.build(
            today, zone,
            sets = listOf(
                set("Bench Press", "chest", 3, 80.0, 8),
                set("Bench Press", "chest", 3, 80.0, 7),
                set("Squat", "quads", 3, 100.0, 5),
                set("Squat", "quads", 5, 100.0, 5),
            ),
            days = listOf(day(1, sleepMinutes = 400, restingHr = 60), day(2, restingHr = 61)),
        )
        val overview = SummaryBuilder.overview(summary)
        assertEquals(SummaryBuilder.Overview(exercises = 2, trainingDays = 2, workingSets = 4, sleepNights = 1, restingHrDays = 2), overview)
        assertFalse(overview.isEmpty)
        assertTrue(SummaryBuilder.overview(SummaryBuilder.build(today, zone, emptyList(), emptyList())).isEmpty)
    }

    @Test
    fun json_hasNoTimesOrSourceApps() {
        val json = SummaryBuilder.toJson(
            SummaryBuilder.build(today, zone, listOf(set("Squat", "quads", 3, 100.0, 5)), listOf(day(1, 400, 60))),
        )
        assertTrue("\"exercise\": \"Squat\"" in json)
        assertFalse(at(3).toString() in json) // no epoch times
        assertFalse("com.example.watch" in json)
        assertFalse("steps" in json)
    }
}
