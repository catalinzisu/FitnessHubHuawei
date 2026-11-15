package ro.fitnesshub.server

import ro.fitnesshub.api.COACH_MAX_QUESTION
import ro.fitnesshub.api.CoachRequest
import ro.fitnesshub.api.DailyValue
import ro.fitnesshub.api.MAX_WEEKLY_GOAL
import ro.fitnesshub.api.ProfileDto
import ro.fitnesshub.api.TemplateRequest
import ro.fitnesshub.api.WorkoutRequest
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * Rules for request bodies. The server never trusts the app: anything can send it JSON.
 * Each function returns the list of problems (empty = valid), with the field named in each one,
 * e.g. "exercises[1].repsMax must be between repsMin and 50". The limits match the app's.
 * Pure functions, so they are unit-tested without HTTP (ValidationTest).
 */
object Validation {

    /** Same muscle names as the app's exercise library. */
    val MUSCLES = setOf("chest", "back", "shoulders", "biceps", "triceps", "quads", "hamstrings", "glutes", "calves", "core")

    const val MAX_NAME = 60
    const val MAX_EXERCISE_NAME = 100
    const val MAX_TEMPLATE_EXERCISES = 30
    const val MAX_WORKOUT_SETS = 500
    private const val DAY_MS = 24 * 60 * 60 * 1000L

    fun profile(p: ProfileDto): List<String> = buildList {
        p.displayName?.let { text("displayName", it, MAX_NAME) }
        p.heightCm?.let { range("heightCm", it, 100..250) }
        p.weightKg?.let { range("weightKg", it, 30.0..300.0) }
        p.weeklyGoal?.let { range("weeklyGoal", it, 1..MAX_WEEKLY_GOAL) }
    }

    fun template(t: TemplateRequest): List<String> = buildList {
        text("name", t.name, MAX_NAME)
        val unknownDays = t.weekdays.filter { day -> DayOfWeek.entries.none { it.name == day } }
        if (unknownDays.isNotEmpty()) add("weekdays: unknown day(s) $unknownDays, use e.g. \"MONDAY\"")
        if (t.weekdays.size != t.weekdays.toSet().size) add("weekdays must not repeat a day")
        if (t.exercises.size > MAX_TEMPLATE_EXERCISES) add("exercises: at most $MAX_TEMPLATE_EXERCISES")
        t.exercises.forEachIndexed { i, e ->
            val at = "exercises[$i]"
            text("$at.exerciseName", e.exerciseName, MAX_EXERCISE_NAME)
            muscle("$at.primaryMuscle", e.primaryMuscle)
            range("$at.targetSets", e.targetSets, 1..10)
            range("$at.repsMin", e.repsMin, 1..50)
            if (e.repsMax !in e.repsMin..50) add("$at.repsMax must be between repsMin and 50")
            range("$at.restSeconds", e.restSeconds, 0..600)
        }
    }

    /** [now] is passed in so tests can fix the time. */
    fun workout(w: WorkoutRequest, now: Long = System.currentTimeMillis()): List<String> = buildList {
        if (w.clientId <= 0) add("clientId must be positive")
        w.title?.let { text("title", it, MAX_NAME) }
        if (w.startedAt <= 0) add("startedAt must be a time in epoch milliseconds")
        if (w.endedAt < w.startedAt) add("endedAt must not be before startedAt")
        if (w.endedAt - w.startedAt > DAY_MS) add("a workout can't last more than 24 hours")
        if (w.startedAt > now + DAY_MS) add("startedAt is in the future")
        w.avgHr?.let { range("avgHr", it, 30..250) }
        w.maxHr?.let { range("maxHr", it, 30..250) }
        w.kcal?.let { range("kcal", it, 0.0..10_000.0) }
        if (w.sets.size > MAX_WORKOUT_SETS) add("sets: at most $MAX_WORKOUT_SETS")
        w.sets.forEachIndexed { i, s ->
            val at = "sets[$i]"
            text("$at.exerciseName", s.exerciseName, MAX_EXERCISE_NAME)
            muscle("$at.primaryMuscle", s.primaryMuscle)
            range("$at.setNumber", s.setNumber, 1..1000)
            range("$at.weightKg", s.weightKg, 0.0..1000.0)
            range("$at.reps", s.reps, 1..100)
            s.rpe?.let { if (it !in 1.0..10.0 || it * 2 != Math.rint(it * 2)) add("$at.rpe must be 1–10 in steps of 0.5") }
        }
    }

    const val MAX_COACH_LIFTS = 100
    const val MAX_COACH_SETS = 5_000
    const val MAX_COACH_DAYS = 120
    private const val MAX_COACH_PROBLEMS = 20

    /**
     * The AI coach's request. Dates must be real days (the plateau detector counts with them),
     * and the sizes are capped so nobody can send the AI a huge prompt at our cost.
     * Lists at most [MAX_COACH_PROBLEMS] problems: a broken summary could otherwise give thousands.
     */
    fun coach(r: CoachRequest): List<String> = buildList {
        text("question", r.question, COACH_MAX_QUESTION)
        val s = r.summary
        date("summary.today", s.today)
        if (s.lifts.size > MAX_COACH_LIFTS) add("summary.lifts: at most $MAX_COACH_LIFTS")
        if (s.lifts.sumOf { lift -> lift.sessions.sumOf { it.sets.size } } > MAX_COACH_SETS) {
            add("summary: at most $MAX_COACH_SETS sets in total")
        }
        s.lifts.forEachIndexed { i, lift ->
            val at = "summary.lifts[$i]"
            text("$at.exercise", lift.exercise, MAX_EXERCISE_NAME)
            muscle("$at.muscle", lift.muscle)
            lift.sessions.forEachIndexed { j, session ->
                date("$at.sessions[$j].date", session.date)
                session.sets.forEachIndexed { k, set ->
                    range("$at.sessions[$j].sets[$k].weightKg", set.weightKg, 0.0..1000.0)
                    range("$at.sessions[$j].sets[$k].reps", set.reps, 1..100)
                }
            }
        }
        days("summary.sleep", s.sleep, 0.0..24.0)
        days("summary.restingHr", s.restingHr, 25.0..200.0)
        days("summary.stress", s.stress, 1.0..99.0)
    }.take(MAX_COACH_PROBLEMS)

    // ---- Small helpers that add a message when a rule is broken ----

    private fun MutableList<String>.date(field: String, value: String) {
        try {
            LocalDate.parse(value)
        } catch (e: DateTimeParseException) {
            add("$field must be a day like 2026-11-14")
        }
    }

    private fun MutableList<String>.days(field: String, values: List<DailyValue>, allowed: ClosedFloatingPointRange<Double>) {
        if (values.size > MAX_COACH_DAYS) add("$field: at most $MAX_COACH_DAYS days")
        values.forEachIndexed { i, day ->
            date("$field[$i].date", day.date)
            range("$field[$i].value", day.value, allowed)
        }
    }

    private fun MutableList<String>.text(field: String, value: String, max: Int) {
        val length = value.trim().length
        if (length == 0) add("$field must not be empty")
        if (length > max) add("$field must be at most $max characters")
    }

    private fun MutableList<String>.range(field: String, value: Int, allowed: IntRange) {
        if (value !in allowed) add("$field must be between ${allowed.first} and ${allowed.last}")
    }

    private fun MutableList<String>.range(field: String, value: Double, allowed: ClosedFloatingPointRange<Double>) {
        if (value.isNaN() || value !in allowed) add("$field must be between ${allowed.start} and ${allowed.endInclusive}")
    }

    private fun MutableList<String>.muscle(field: String, value: String) {
        if (value !in MUSCLES) add("$field must be one of $MUSCLES")
    }
}
