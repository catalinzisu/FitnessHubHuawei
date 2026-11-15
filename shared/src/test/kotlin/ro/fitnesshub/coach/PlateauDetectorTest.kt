package ro.fitnesshub.coach

import ro.fitnesshub.api.Cause
import ro.fitnesshub.api.DailyValue
import ro.fitnesshub.api.LiftFindings
import ro.fitnesshub.api.LiftHistory
import ro.fitnesshub.api.LiftSession
import ro.fitnesshub.api.LiftStatus
import ro.fitnesshub.api.SetSummary
import ro.fitnesshub.api.TrainingSummary
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlateauDetectorTest {

    private val today = LocalDate.of(2026, 11, 14)

    /** The date [n] days before today, as the summary writes it. */
    private fun day(n: Int) = today.minusDays(n.toLong()).toString()

    /** A session [daysAgo] with [count] identical working sets. */
    private fun session(daysAgo: Int, weightKg: Double, reps: Int, count: Int = 3) =
        LiftSession(day(daysAgo), List(count) { SetSummary(weightKg, reps) })

    private fun lift(name: String, muscle: String, vararg sessions: LiftSession) = LiftHistory(name, muscle, sessions.toList())

    private fun analyze(
        vararg lifts: LiftHistory,
        sleep: List<DailyValue> = emptyList(),
        restingHr: List<DailyValue> = emptyList(),
        stress: List<DailyValue> = emptyList(),
    ) = PlateauDetector.analyze(TrainingSummary(today.toString(), lifts.toList(), sleep, restingHr, stress))

    private fun List<LiftFindings>.of(name: String) = single { it.exercise == name }

    /** Chest trained twice a week, 5 sets of 5–8 reps each time: no training-side cause. */
    private fun wellTrainedBench(nowKg: Double) = lift(
        "Bench Press", "chest",
        // "before" (days 14–27)
        session(27, 100.0, 5, 5), session(24, 100.0, 6, 5), session(20, 100.0, 7, 5), session(17, 100.0, 8, 5),
        // "now" (days 0–13)
        session(10, nowKg, 5, 5), session(6, nowKg, 6, 5), session(3, nowKg, 7, 5), session(1, nowKg, 8, 5),
    )

    // ---- Status ----

    @Test
    fun moreThanOnePercentUp_isProgressing_withNoCauses() {
        val bench = analyze(lift("Bench Press", "chest", session(20, 100.0, 5), session(3, 105.0, 5))).lifts.single()
        assertEquals(LiftStatus.Progressing, bench.status)
        assertEquals(5.0, bench.changePercent)
        assertTrue(bench.causes.isEmpty())
    }

    @Test
    fun sameBestAsTwoWeeksAgo_isPlateau_withRoundedNumbers() {
        val bench = analyze(lift("Bench Press", "chest", session(20, 100.0, 5), session(3, 100.0, 5))).lifts.single()
        assertEquals(LiftStatus.Plateau, bench.status)
        // Epley: 100 × (1 + 5/30) = 116.67 → shown to 0.5 kg
        assertEquals(116.5, bench.e1RmNowKg)
        assertEquals(116.5, bench.e1RmBeforeKg)
        assertEquals(0.0, bench.changePercent)
    }

    @Test
    fun clearlyDown_isRegressing() {
        val bench = analyze(lift("Bench Press", "chest", session(20, 100.0, 5), session(3, 95.0, 5))).lifts.single()
        assertEquals(LiftStatus.Regressing, bench.status)
        assertEquals(-5.0, bench.changePercent)
    }

    @Test
    fun missingOneWindow_isNotEnoughData() {
        val onlyRecent = analyze(lift("Bench Press", "chest", session(3, 100.0, 5))).lifts.single()
        assertEquals(LiftStatus.NotEnoughData, onlyRecent.status)
        assertNull(onlyRecent.changePercent)

        // 30 days ago is outside "before" (days 14–27), so it doesn't count either.
        val tooOld = analyze(lift("Bench Press", "chest", session(30, 100.0, 5), session(3, 100.0, 5))).lifts.single()
        assertEquals(LiftStatus.NotEnoughData, tooOld.status)
    }

    @Test
    fun setsAboveTwelveReps_dontGiveA1Rm() {
        val curls = analyze(lift("Curl", "biceps", session(20, 20.0, 15), session(3, 20.0, 15))).lifts.single()
        assertEquals(LiftStatus.NotEnoughData, curls.status)
        assertNull(PlateauDetector.estimated1Rm(SetSummary(20.0, 15)))
        assertNull(PlateauDetector.estimated1Rm(SetSummary(0.0, 5)))
    }

    // ---- Training causes ----

    @Test
    fun onceAWeek_fewSets_sameReps_givesAllThreeTrainingCauses() {
        val bench = analyze(
            lift("Bench Press", "chest", session(24, 100.0, 5), session(17, 100.0, 5), session(10, 100.0, 5), session(3, 100.0, 5)),
        ).lifts.single()
        assertEquals(LiftStatus.Plateau, bench.status)
        assertEquals(1.0, bench.sessionsPerWeek)
        assertEquals(1.0, bench.muscleDaysPerWeek)
        assertEquals(3.0, bench.muscleSetsPerWeek)
        assertEquals("5", bench.repRange)
        assertEquals(listOf(Cause.LowFrequency, Cause.LowVolume, Cause.SameRepRange), bench.causes)
    }

    @Test
    fun otherExercisesForTheSameMuscle_count() {
        val lifts = analyze(
            lift("Bench Press", "chest", session(24, 100.0, 5), session(17, 100.0, 5), session(10, 100.0, 5), session(3, 100.0, 5)),
            lift("Incline Press", "chest", session(22, 70.0, 10), session(15, 70.0, 10), session(8, 70.0, 10), session(1, 70.0, 10)),
            lift("Squat", "quads", session(20, 140.0, 5), session(2, 140.0, 5)),
        ).lifts
        val bench = lifts.of("Bench Press")
        assertEquals(2.0, bench.muscleDaysPerWeek) // 8 different days in 4 weeks
        assertEquals(6.0, bench.muscleSetsPerWeek) // 24 sets in 4 weeks; squat sets don't count
        assertEquals(listOf(Cause.SameRepRange), bench.causes)
    }

    @Test
    fun tooManySets_isHighVolume() {
        val bench = analyze(
            lift(
                "Bench Press", "chest",
                session(24, 100.0, 5, 15), session(20, 100.0, 8, 15), session(13, 100.0, 5, 15),
                session(10, 100.0, 8, 15), session(6, 100.0, 5, 15), session(3, 100.0, 8, 15),
            ),
        ).lifts.single()
        assertEquals(22.5, bench.muscleSetsPerWeek)
        assertTrue(Cause.HighVolume !in bench.causes)

        val more = analyze(
            lift("Bench Press", "chest", *Array(8) { i -> session(i * 3 + 1, 100.0, if (i % 2 == 0) 5 else 8, 15) }),
        ).lifts.single()
        assertEquals(30.0, more.muscleSetsPerWeek)
        assertEquals(listOf(Cause.HighVolume), more.causes)
    }

    @Test
    fun wellTrainedPlateau_hasNoTrainingCause() {
        val bench = analyze(wellTrainedBench(nowKg = 100.0)).lifts.single()
        assertEquals(LiftStatus.Plateau, bench.status)
        assertEquals("5–8", bench.repRange)
        assertTrue(bench.causes.isEmpty())
    }

    // ---- Recovery ----

    @Test
    fun shortSleep_isACauseForStuckLiftsOnly() {
        val nights = (0 until 14).map { DailyValue(day(it), 6.0) }
        val findings = analyze(
            wellTrainedBench(nowKg = 100.0),
            lift("Squat", "quads", session(20, 100.0, 5), session(3, 110.0, 5)),
            sleep = nights,
        )
        assertEquals(6.0, findings.avgSleepHours)
        assertEquals(14, findings.nightsUnder7h)
        assertEquals(listOf(Cause.ShortSleep), findings.lifts.of("Bench Press").causes)
        assertTrue(findings.lifts.of("Squat").causes.isEmpty()) // progressing: nothing to explain
    }

    @Test
    fun sleepThatRoundsToSevenHours_isNotShort() {
        // 13 nights of 7 h and one of 6.5 h: 6.96 h on average, shown as 7.0 h, and only 1 short night.
        val nights = (0 until 13).map { DailyValue(day(it), 7.0) } + DailyValue(day(13), 6.5)
        val findings = analyze(wellTrainedBench(nowKg = 100.0), sleep = nights)
        assertEquals(7.0, findings.avgSleepHours)
        assertTrue(findings.lifts.single().causes.isEmpty())
    }

    @Test
    fun fewNightsOfSleep_isReportedMissing_notJudged() {
        val findings = analyze(wellTrainedBench(nowKg = 100.0), sleep = (0 until 5).map { DailyValue(day(it), 5.0) })
        assertNull(findings.avgSleepHours)
        assertTrue("sleep" in findings.dataMissing)
        assertTrue(findings.lifts.single().causes.isEmpty())
    }

    @Test
    fun restingHeartRateUp_isACause() {
        val hr = (0 until 7).map { DailyValue(day(it), 60.0) } + (30 until 37).map { DailyValue(day(it), 55.0) }
        val findings = analyze(wellTrainedBench(nowKg = 100.0), restingHr = hr)
        assertEquals(5.0, findings.restingHrChangeBpm)
        assertEquals(listOf(Cause.RestingHrUp), findings.lifts.single().causes)
        assertEquals(listOf("sleep", "stress"), findings.dataMissing)
    }

    @Test
    fun highStress_isACause() {
        val stressed = (0 until 14).map { DailyValue(day(it), 65.0) } // "medium" on Huawei's scale
        val findings = analyze(wellTrainedBench(nowKg = 100.0), stress = stressed)
        assertEquals(65.0, findings.avgStress)
        assertNull(findings.stressChange) // nothing to compare with
        assertEquals(listOf(Cause.HighStress), findings.lifts.single().causes)
    }

    @Test
    fun stressRisingByTenPoints_isACause_evenWhenStillNormal() {
        val stress = (0 until 14).map { DailyValue(day(it), 45.0) } + (30 until 44).map { DailyValue(day(it), 30.0) }
        val findings = analyze(wellTrainedBench(nowKg = 100.0), stress = stress)
        assertEquals(15.0, findings.stressChange)
        assertEquals(listOf(Cause.HighStress), findings.lifts.single().causes)
    }

    @Test
    fun normalSteadyStress_isNoCause_fewDaysAreReportedMissing() {
        val steady = (0 until 14).map { DailyValue(day(it), 40.0) } + (30 until 44).map { DailyValue(day(it), 38.0) }
        assertTrue(analyze(wellTrainedBench(nowKg = 100.0), stress = steady).lifts.single().causes.isEmpty())

        val few = analyze(wellTrainedBench(nowKg = 100.0), stress = (0 until 5).map { DailyValue(day(it), 90.0) })
        assertNull(few.avgStress)
        assertTrue("stress" in few.dataMissing)
        assertTrue(few.lifts.single().causes.isEmpty())
    }

    // ---- Order ----

    @Test
    fun stuckLiftsComeFirst() {
        val findings = analyze(
            lift("A Progressing", "back", session(20, 100.0, 5), session(3, 110.0, 5)),
            lift("B New", "back", session(3, 50.0, 5)),
            lift("C Plateau", "chest", session(20, 100.0, 5), session(3, 100.0, 5)),
            lift("D Regressing", "quads", session(20, 100.0, 5), session(3, 90.0, 5)),
        )
        assertEquals(listOf("D Regressing", "C Plateau", "A Progressing", "B New"), findings.lifts.map { it.exercise })
    }
}
