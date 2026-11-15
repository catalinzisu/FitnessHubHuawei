package ro.fitnesshub.coach

import ro.fitnesshub.api.Cause
import ro.fitnesshub.api.CoachFindings
import ro.fitnesshub.api.DailyValue
import ro.fitnesshub.api.LiftFindings
import ro.fitnesshub.api.LiftHistory
import ro.fitnesshub.api.LiftStatus
import ro.fitnesshub.api.SetSummary
import ro.fitnesshub.api.TrainingSummary
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong

/**
 * Layer 1 of the AI coach (plan section 7): finds the facts with plain rules, no AI.
 * Is a lift stuck? If so, which simple signals could explain it (training frequency, weekly sets,
 * rep range, sleep, resting heart rate, stress)? The AI only explains these facts; it never invents them.
 *
 * Pure function of its input, so it gives the same answer on the phone (offline) and on the server,
 * and it is unit-tested (PlateauDetectorTest). Dates must be ISO days ("2026-11-14").
 *
 * Time windows, counted back from `today` (day 0 = today):
 *  - "now": days 0–13 (last two weeks)      - "before": days 14–27 (the two weeks before)
 *  - "4 weeks": days 0–27                    - "8 weeks": days 0–55
 */
object PlateauDetector {

    // ---- The rules' numbers, in one place ----
    private const val PROGRESS_MIN = 1.0 // % up needed to count as progress
    private const val REGRESS_BELOW = -2.5 // % down that counts as going backwards
    private const val MAX_REPS_FOR_1RM = 12 // Epley is unreliable above this
    private const val MIN_MUSCLE_DAYS_PER_WEEK = 1.5
    private const val MIN_SETS_PER_WEEK = 6.0
    private const val MAX_SETS_PER_WEEK = 25.0
    private const val SAME_REP_SPAN = 2 // max − min reps ≤ 2 → "always the same range"
    private const val MIN_SESSIONS_FOR_REP_RULE = 4
    private const val SLEEP_GOAL_HOURS = 7.0
    private const val MIN_NIGHTS = 10 // fewer nights than this: not enough to judge sleep
    private const val MIN_HR_DAYS = 7 // per 4-week window
    private const val HR_RISE_BPM = 3.0
    private const val MIN_STRESS_DAYS = 10 // per 4-week window
    private const val HIGH_STRESS = 60.0 // Huawei: 1–29 relaxed, 30–59 normal, 60–79 medium, 80–99 high
    private const val STRESS_RISE = 10.0

    fun analyze(summary: TrainingSummary): CoachFindings {
        val today = LocalDate.parse(summary.today)
        val sleep = sleepStats(summary.sleep, today)
        val restingHrChange = restingHrChange(summary.restingHr, today)
        val stress = stressStats(summary.stress, today)
        val recoveryCauses = buildList {
            // The rounded average, the number the user sees: 6.96 h shows as 7.0 h and must not count as short.
            if (sleep != null && (sleep.average.round1() < SLEEP_GOAL_HOURS || sleep.shortNights * 2 > sleep.nights)) {
                add(Cause.ShortSleep)
            }
            if (restingHrChange != null && restingHrChange >= HR_RISE_BPM) add(Cause.RestingHrUp)
            if (stress != null && (stress.average >= HIGH_STRESS || (stress.change ?: 0.0) >= STRESS_RISE)) add(Cause.HighStress)
        }
        val lifts = summary.lifts
            .map { analyzeLift(it, summary.lifts, today, recoveryCauses) }
            .sortedWith(compareBy<LiftFindings> { statusOrder(it.status) }.thenBy { it.exercise })
        return CoachFindings(
            lifts = lifts,
            avgSleepHours = sleep?.average?.round1(),
            nightsUnder7h = sleep?.shortNights,
            restingHrChangeBpm = restingHrChange?.round1(),
            avgStress = stress?.average?.round1(),
            stressChange = stress?.change?.round1(),
            dataMissing = buildList {
                if (sleep == null) add("sleep")
                if (restingHrChange == null) add("resting heart rate")
                if (stress == null) add("stress")
            },
        )
    }

    /** Epley formula: weight × (1 + reps / 30). Null for sets it can't judge (no weight, too many reps). */
    fun estimated1Rm(set: SetSummary): Double? =
        if (set.weightKg > 0 && set.reps in 1..MAX_REPS_FOR_1RM) set.weightKg * (1 + set.reps / 30.0) else null

    // ---- One lift ----

    private fun analyzeLift(
        lift: LiftHistory,
        allLifts: List<LiftHistory>,
        today: LocalDate,
        recoveryCauses: List<Cause>,
    ): LiftFindings {
        // Best estimated 1RM in each window (the best set of the best session).
        val now = lift.bestE1Rm(today, 0..13)
        val before = lift.bestE1Rm(today, 14..27)
        val change = if (now != null && before != null) (now - before) / before * 100 else null
        val status = when {
            change == null -> LiftStatus.NotEnoughData
            change >= PROGRESS_MIN -> LiftStatus.Progressing
            change < REGRESS_BELOW -> LiftStatus.Regressing
            else -> LiftStatus.Plateau
        }

        // Training signals over 4 weeks; the muscle counts every exercise that trains it.
        val sameMuscle = allLifts.filter { it.muscle == lift.muscle }
        val muscleSessions = sameMuscle.flatMap { it.sessionsIn(today, 0..27) }
        val muscleDaysPerWeek = muscleSessions.map { it.date }.distinct().size / 4.0
        val muscleSetsPerWeek = muscleSessions.sumOf { it.sets.size } / 4.0

        val eightWeeks = lift.sessionsIn(today, 0..55)
        val reps = eightWeeks.flatMap { session -> session.sets.map { it.reps } }
        val sameRepRange = eightWeeks.size >= MIN_SESSIONS_FOR_REP_RULE && reps.max() - reps.min() <= SAME_REP_SPAN

        val stuck = status == LiftStatus.Plateau || status == LiftStatus.Regressing
        return LiftFindings(
            exercise = lift.exercise,
            muscle = lift.muscle,
            status = status,
            e1RmBeforeKg = before?.roundHalf(),
            e1RmNowKg = now?.roundHalf(),
            changePercent = change?.round1(),
            sessionsPerWeek = lift.sessionsIn(today, 0..27).size / 4.0,
            muscleDaysPerWeek = muscleDaysPerWeek,
            muscleSetsPerWeek = muscleSetsPerWeek,
            repRange = if (reps.isEmpty()) null else if (reps.min() == reps.max()) "${reps.min()}" else "${reps.min()}–${reps.max()}",
            causes = if (!stuck) {
                emptyList()
            } else {
                buildList {
                    if (muscleDaysPerWeek < MIN_MUSCLE_DAYS_PER_WEEK) add(Cause.LowFrequency)
                    if (muscleSetsPerWeek < MIN_SETS_PER_WEEK) add(Cause.LowVolume)
                    if (muscleSetsPerWeek > MAX_SETS_PER_WEEK) add(Cause.HighVolume)
                    if (sameRepRange) add(Cause.SameRepRange)
                    addAll(recoveryCauses)
                }
            },
        )
    }

    private fun LiftHistory.sessionsIn(today: LocalDate, daysAgo: IntRange) =
        sessions.filter { daysBefore(today, it.date) in daysAgo && it.sets.isNotEmpty() }

    private fun LiftHistory.bestE1Rm(today: LocalDate, daysAgo: IntRange): Double? =
        sessionsIn(today, daysAgo).flatMap { it.sets }.mapNotNull(::estimated1Rm).maxOrNull()

    // ---- Recovery ----

    private class SleepStats(val nights: Int, val average: Double, val shortNights: Int)

    /** Last 4 weeks; null when fewer than [MIN_NIGHTS] nights were recorded. */
    private fun sleepStats(sleep: List<DailyValue>, today: LocalDate): SleepStats? {
        val hours = sleep.filter { daysBefore(today, it.date) in 0..27 }.map { it.value }
        if (hours.size < MIN_NIGHTS) return null
        return SleepStats(hours.size, hours.average(), hours.count { it < SLEEP_GOAL_HOURS })
    }

    private class StressStats(val average: Double, val change: Double?)

    /**
     * Last 4 weeks' average stress, and how it changed on the 4 weeks before (null if those have too
     * few days). Null when the last 4 weeks have fewer than [MIN_STRESS_DAYS] days.
     */
    private fun stressStats(stress: List<DailyValue>, today: LocalDate): StressStats? {
        val recent = stress.filter { daysBefore(today, it.date) in 0..27 }.map { it.value }
        if (recent.size < MIN_STRESS_DAYS) return null
        val earlier = stress.filter { daysBefore(today, it.date) in 28..55 }.map { it.value }
        val change = if (earlier.size >= MIN_STRESS_DAYS) recent.average() - earlier.average() else null
        return StressStats(recent.average(), change)
    }

    /** Average of the last 4 weeks minus average of the 4 before; null without enough days in either. */
    private fun restingHrChange(restingHr: List<DailyValue>, today: LocalDate): Double? {
        val recent = restingHr.filter { daysBefore(today, it.date) in 0..27 }.map { it.value }
        val earlier = restingHr.filter { daysBefore(today, it.date) in 28..55 }.map { it.value }
        if (recent.size < MIN_HR_DAYS || earlier.size < MIN_HR_DAYS) return null
        return recent.average() - earlier.average()
    }

    // ---- Small helpers ----

    /** 0 for today, 1 for yesterday, …; negative for a day after [today]. */
    private fun daysBefore(today: LocalDate, date: String): Int = ChronoUnit.DAYS.between(LocalDate.parse(date), today).toInt()

    private fun statusOrder(status: LiftStatus) = when (status) {
        LiftStatus.Regressing -> 0
        LiftStatus.Plateau -> 1
        LiftStatus.Progressing -> 2
        LiftStatus.NotEnoughData -> 3
    }

    private fun Double.roundHalf(): Double = (this * 2).roundToLong() / 2.0

    private fun Double.round1(): Double = (this * 10).roundToLong() / 10.0
}
