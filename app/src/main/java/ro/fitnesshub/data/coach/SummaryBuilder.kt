package ro.fitnesshub.data.coach

import kotlinx.serialization.json.Json
import ro.fitnesshub.api.DailyValue
import ro.fitnesshub.api.LiftHistory
import ro.fitnesshub.api.LiftSession
import ro.fitnesshub.api.SetSummary
import ro.fitnesshub.api.TrainingSummary
import ro.fitnesshub.data.db.CoachSetRow
import ro.fitnesshub.data.db.DailySummaryEntity
import ro.fitnesshub.data.db.StressDayEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToLong

/**
 * Turns this phone's data into the anonymous [TrainingSummary] the AI coach gets (plan section 7).
 * Pure, so it is unit-tested (SummaryBuilderTest).
 *
 * What goes in: for the last [WEEKS] weeks, each exercise's name and muscle, and per training day
 * the weight and reps of its working sets; hours slept per night; resting heart rate per day;
 * average stress score per day (from a HUAWEI Health import).
 * What stays out: name, email, account, exact times (only the day), warm-ups, RPE, notes, steps,
 * calories, raw heart-rate samples, location.
 */
object SummaryBuilder {

    /** How far back the summary goes; the detector looks at most 8 weeks back. */
    const val WEEKS = 8L

    /** The first day included: 8 weeks = 56 days, today included. */
    fun firstDay(today: LocalDate): LocalDate = today.minusWeeks(WEEKS).plusDays(1)

    fun build(
        today: LocalDate,
        zone: ZoneId,
        sets: List<CoachSetRow>,
        days: List<DailySummaryEntity>,
        stress: List<StressDayEntity> = emptyList(),
    ): TrainingSummary {
        val first = firstDay(today)
        fun included(date: LocalDate) = !date.isBefore(first) && !date.isAfter(today)

        val lifts = sets
            .groupBy { it.exerciseName }
            .map { (exercise, rows) ->
                // Two workouts on the same day count as one training day for that exercise.
                val sessions = rows
                    .groupBy { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() }
                    .filterKeys(::included)
                    .toSortedMap()
                    .map { (date, daySets) -> LiftSession(date.toString(), daySets.map { SetSummary(it.weightKg, it.reps) }) }
                LiftHistory(exercise = exercise, muscle = rows.first().primaryMuscle, sessions = sessions)
            }
            .filter { it.sessions.isNotEmpty() }
            .sortedBy { it.exercise }

        val recentDays = days.filter { included(LocalDate.parse(it.date)) }.sortedBy { it.date }
        return TrainingSummary(
            today = today.toString(),
            lifts = lifts,
            sleep = recentDays.mapNotNull { day ->
                day.sleepMinutes?.takeIf { it > 0 }?.let { DailyValue(day.date, (it / 6.0).roundToLong() / 10.0) } // hours, 1 decimal
            },
            restingHr = recentDays.mapNotNull { day -> day.restingHr?.let { DailyValue(day.date, it.toDouble()) } },
            stress = stress
                .filter { included(LocalDate.parse(it.date)) }
                .sortedBy { it.date }
                .map { DailyValue(it.date, it.averageScore.toDouble()) },
        )
    }

    /** The counts the preview screen shows in words. */
    data class Overview(
        val exercises: Int,
        val trainingDays: Int,
        val workingSets: Int,
        val sleepNights: Int,
        val restingHrDays: Int,
        val stressDays: Int = 0,
    ) {
        val isEmpty: Boolean get() = exercises == 0
    }

    fun overview(summary: TrainingSummary) = Overview(
        exercises = summary.lifts.size,
        trainingDays = summary.lifts.flatMap { lift -> lift.sessions.map { it.date } }.distinct().size,
        workingSets = summary.lifts.sumOf { lift -> lift.sessions.sumOf { it.sets.size } },
        sleepNights = summary.sleep.size,
        restingHrDays = summary.restingHr.size,
        stressDays = summary.stress.size,
    )

    private val prettyJson = Json { prettyPrint = true }

    /** The summary exactly as it is sent, formatted for reading. */
    fun toJson(summary: TrainingSummary): String = prettyJson.encodeToString(TrainingSummary.serializer(), summary)
}
