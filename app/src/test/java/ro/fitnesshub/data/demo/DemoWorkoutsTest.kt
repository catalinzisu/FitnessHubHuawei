package ro.fitnesshub.data.demo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.fitnesshub.api.Cause
import ro.fitnesshub.api.LiftStatus
import ro.fitnesshub.coach.PlateauDetector
import ro.fitnesshub.data.coach.SummaryBuilder
import ro.fitnesshub.data.db.CoachSetRow
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.random.Random

class DemoWorkoutsTest {

    private val today = LocalDate.of(2026, 11, 15) // a Sunday
    private val zone = ZoneOffset.UTC
    private val ids = DemoWorkouts.EXERCISES.withIndex().associate { (i, name) -> name to (i + 1).toLong() }
    private val plan = DemoWorkouts.plan(today, zone, ids, Random(1))

    @Test
    fun fourWorkoutsAWeek_forTenWeeks_allBeforeToday_allDemo() {
        assertEquals(40, plan.size)
        assertTrue(plan.all { it.session.isDemo && it.session.endedAt != null && it.session.syncId > 0 })
        val lastDay = plan.maxOf { it.session.startedAt }
        assertTrue(lastDay < today.atStartOfDay(zone).toInstant().toEpochMilli())
    }

    @Test
    fun missingExercises_areLeftOut() {
        val onlyBench = DemoWorkouts.plan(today, zone, mapOf(DemoWorkouts.BENCH to 7L), Random(1))
        assertTrue(onlyBench.flatMap { it.sets }.all { it.exerciseId == 7L })
    }

    /** The point of the demo: the plateau detector must see the bench as stuck and the squat as progressing. */
    @Test
    fun detector_seesBenchStuck_andSquatProgressing() {
        val names = ids.entries.associate { (name, id) -> id to name }
        val muscles = mapOf(
            DemoWorkouts.BENCH to "chest", DemoWorkouts.ROW to "back", DemoWorkouts.OVERHEAD_PRESS to "shoulders",
            DemoWorkouts.SQUAT to "quads", DemoWorkouts.ROMANIAN_DEADLIFT to "hamstrings",
        )
        val rows = plan.flatMap { workout ->
            workout.sets.filter { !it.isWarmup }.map {
                val name = names.getValue(it.exerciseId)
                CoachSetRow(name, muscles.getValue(name), workout.session.startedAt, it.weightKg, it.reps)
            }
        }
        val findings = PlateauDetector.analyze(SummaryBuilder.build(today, zone, rows, emptyList()))
        val bench = findings.lifts.single { it.exercise == DemoWorkouts.BENCH }
        val squat = findings.lifts.single { it.exercise == DemoWorkouts.SQUAT }

        assertEquals(LiftStatus.Plateau, bench.status)
        assertTrue(Cause.SameRepRange in bench.causes)
        assertEquals(LiftStatus.Progressing, squat.status)
    }
}
