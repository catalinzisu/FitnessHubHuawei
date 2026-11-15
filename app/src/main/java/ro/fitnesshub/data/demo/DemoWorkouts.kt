package ro.fitnesshub.data.demo

import ro.fitnesshub.data.db.GymDao
import ro.fitnesshub.data.db.SessionExerciseEntity
import ro.fitnesshub.data.db.SetEntryEntity
import ro.fitnesshub.data.db.WorkoutSessionEntity
import ro.fitnesshub.util.AppLog
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.random.Random

/** One generated workout, as the rows Room stores. */
data class DemoWorkout(
    val session: WorkoutSessionEntity,
    val exercises: List<SessionExerciseEntity>,
    val sets: List<SetEntryEntity>,
)

/**
 * Debug tool: 10 weeks of believable training that ends yesterday, to try the progress charts and
 * the AI coach without months of real logging. Upper body on Monday and Thursday, lower body on
 * Tuesday and Friday:
 *  - Bench press goes up 2.5 kg a week for 6 weeks, then is stuck at 82.5 kg for 4 weeks,
 *    always in the 6–8 rep range (a plateau with a cause the detector can name).
 *  - Squat, deadlift, row and overhead press keep progressing.
 * The plan is pure (DemoWorkoutsTest); [DemoWorkoutSeeder] writes it to Room.
 */
object DemoWorkouts {

    const val WEEKS = 10

    const val BENCH = "Barbell Bench Press"
    const val ROW = "Barbell Row"
    const val OVERHEAD_PRESS = "Overhead Press"
    const val SQUAT = "Back Squat"
    const val ROMANIAN_DEADLIFT = "Romanian Deadlift"

    /** All exercise names the plan uses; the seeder looks their ids up in the exercise library. */
    val EXERCISES = listOf(BENCH, ROW, OVERHEAD_PRESS, SQUAT, ROMANIAN_DEADLIFT)

    /** One exercise in a workout: working sets as (weight, reps), plus an optional warm-up set. */
    private data class Planned(val name: String, val sets: List<Pair<Double, Int>>, val warmUp: Pair<Double, Int>? = null)

    /** [exerciseIds] maps each name in [EXERCISES] to its id; [random] only picks the sync ids. */
    fun plan(today: LocalDate, zone: ZoneId, exerciseIds: Map<String, Long>, random: Random = Random.Default): List<DemoWorkout> {
        val firstDay = today.minusWeeks(WEEKS.toLong())
        return (1..WEEKS * 7)
            .map { firstDay.plusDays(it.toLong() - 1) }
            .filter { it.isBefore(today) }
            .mapNotNull { date ->
                val week = (ChronoUnit.DAYS.between(firstDay, date) / 7).toInt() // 0..9
                val exercises = when (date.dayOfWeek) {
                    DayOfWeek.MONDAY, DayOfWeek.THURSDAY -> upperDay(week)
                    DayOfWeek.TUESDAY, DayOfWeek.FRIDAY -> lowerDay(week)
                    else -> return@mapNotNull null
                }
                workout(date, zone, exercises, exerciseIds, random.nextLong(1, Long.MAX_VALUE))
            }
    }

    private fun upperDay(week: Int): List<Planned> {
        // 70 → 82.5 kg over the first 6 weeks, then stuck; reps drop a little once it stalls.
        val bench = if (week < 6) 70.0 + 2.5 * week else 82.5
        val benchReps = if (week < 6) listOf(8, 8, 7) else listOf(7, 6, 6)
        return listOf(
            Planned(BENCH, benchReps.map { bench to it }, warmUp = 40.0 to 10),
            Planned(ROW, List(3) { 60.0 + 2.5 * week to 8 }),
            Planned(OVERHEAD_PRESS, List(3) { 40.0 + 1.25 * week to 8 }),
        )
    }

    private fun lowerDay(week: Int): List<Planned> = listOf(
        Planned(SQUAT, List(3) { 90.0 + 2.5 * week to 5 }, warmUp = 50.0 to 8),
        Planned(ROMANIAN_DEADLIFT, List(3) { 80.0 + 2.5 * week to 8 }),
    )

    private fun workout(
        date: LocalDate,
        zone: ZoneId,
        planned: List<Planned>,
        exerciseIds: Map<String, Long>,
        syncId: Long,
    ): DemoWorkout {
        val start = date.atTime(LocalTime.of(18, 0)).atZone(zone).toInstant().toEpochMilli()
        val end = start + 65 * 60_000L
        val present = planned.filter { it.name in exerciseIds }
        val exercises = present.mapIndexed { index, p ->
            SessionExerciseEntity(
                sessionId = 0, // set when inserted
                exerciseId = exerciseIds.getValue(p.name),
                position = index,
                targetSets = p.sets.size,
                targetRepsMin = p.sets.minOf { it.second },
                targetRepsMax = p.sets.maxOf { it.second },
                restSeconds = 150,
            )
        }
        val sets = present.flatMap { p ->
            val id = exerciseIds.getValue(p.name)
            val all = listOfNotNull(p.warmUp?.let { Triple(it.first, it.second, true) }) +
                p.sets.map { Triple(it.first, it.second, false) }
            all.mapIndexed { index, (weight, reps, warmUp) ->
                SetEntryEntity(
                    sessionId = 0,
                    exerciseId = id,
                    setNumber = index + 1,
                    reps = reps,
                    weightKg = weight,
                    isWarmup = warmUp,
                    completedAt = start + (index + 1) * 3 * 60_000L,
                )
            }
        }
        val session = WorkoutSessionEntity(templateId = null, startedAt = start, endedAt = end, syncId = syncId, isDemo = true)
        return DemoWorkout(session, exercises, sets)
    }
}

/** Writes or removes the demo workouts (Settings › Developer tools). */
class DemoWorkoutSeeder(private val dao: GymDao) {

    /** Replaces earlier demo workouts with a fresh plan ending yesterday. Returns how many were written. */
    suspend fun seed(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Int {
        clear()
        val ids = DemoWorkouts.EXERCISES.mapNotNull { name -> dao.getExerciseByName(name)?.let { name to it.id } }.toMap()
        val workouts = DemoWorkouts.plan(today, zone, ids)
        workouts.forEach { dao.insertFinishedSession(it.session, it.exercises, it.sets) }
        AppLog.i(TAG, "Seeded ${workouts.size} demo workouts with ${ids.size} exercises")
        return workouts.size
    }

    suspend fun clear(): Int = dao.deleteDemoSessions().also { AppLog.i(TAG, "Removed $it demo workouts") }

    private companion object {
        const val TAG = "Demo"
    }
}
