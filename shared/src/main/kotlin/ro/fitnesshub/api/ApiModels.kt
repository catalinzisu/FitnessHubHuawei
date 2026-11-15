package ro.fitnesshub.api

import kotlinx.serialization.Serializable

// The JSON the app and the server exchange. This module is shared by both, so the two sides
// always agree on field names and types: change a class here and both are rebuilt with it.
//
// Requests and responses are separate
// classes where the server adds fields (id, updatedAt) the app must not choose itself.
// Times are epoch milliseconds.

// ---- Profile ----

/** GET and PUT /api/profile. Every field is optional; a new user gets an empty profile. */
@Serializable
data class ProfileDto(
    val displayName: String? = null,
    val heightCm: Int? = null,
    val weightKg: Double? = null,
    /** Workouts per week the user aims for: 1 to [MAX_WEEKLY_GOAL]. */
    val weeklyGoal: Int? = null,
)

/** The highest weekly goal: two workouts a day. The app and the server check the same limit. */
const val MAX_WEEKLY_GOAL = 14

// ---- Training days (templates) ----

@Serializable
data class TemplateExerciseDto(
    val exerciseName: String,
    val primaryMuscle: String,
    val targetSets: Int,
    val repsMin: Int,
    val repsMax: Int,
    val restSeconds: Int,
)

/** Body of POST /api/templates and PUT /api/templates/{id}. */
@Serializable
data class TemplateRequest(
    val name: String,
    /** Day names such as "MONDAY". */
    val weekdays: List<String> = emptyList(),
    val exercises: List<TemplateExerciseDto> = emptyList(),
)

@Serializable
data class TemplateResponse(
    val id: Long,
    val name: String,
    val weekdays: List<String>,
    val exercises: List<TemplateExerciseDto>,
    val updatedAt: Long,
)

// ---- Workouts ----

@Serializable
data class WorkoutSetDto(
    val exerciseName: String,
    val primaryMuscle: String,
    val setNumber: Int,
    val weightKg: Double,
    val reps: Int,
    val rpe: Double? = null,
    val isWarmup: Boolean = false,
)

/** Body of POST /api/workouts: one finished workout from the app. */
@Serializable
data class WorkoutRequest(
    /** The workout's id in the app's database. Sending the same one again doesn't create a copy. */
    val clientId: Long,
    val title: String? = null,
    val startedAt: Long,
    val endedAt: Long,
    val avgHr: Int? = null,
    val maxHr: Int? = null,
    val kcal: Double? = null,
    val sets: List<WorkoutSetDto> = emptyList(),
)

@Serializable
data class WorkoutResponse(
    val id: Long,
    val clientId: Long,
    val title: String? = null,
    val startedAt: Long,
    val endedAt: Long,
    val avgHr: Int? = null,
    val maxHr: Int? = null,
    val kcal: Double? = null,
    val sets: List<WorkoutSetDto> = emptyList(),
)

// ---- Weekly stats ----

/** GET /api/stats/weekly: one entry per calendar week (Monday to Sunday), oldest first. */
@Serializable
data class WeeklyStatsResponse(
    /** Workouts per week the user aims for (from the profile), if set. */
    val weeklyGoal: Int? = null,
    val weeks: List<WeekStats>,
)

@Serializable
data class WeekStats(
    /** The Monday that starts the week, e.g. "2026-11-09". */
    val weekStart: String,
    val workouts: Int,
    /** Null when the user has no weekly goal. */
    val goalMet: Boolean? = null,
    /** Sum of weight × reps over working sets (warm-ups don't count). */
    val totalVolumeKg: Double,
    /** Volume per main muscle, biggest first. */
    val volumeByMuscle: List<MuscleVolume>,
    /** New personal records set this week, at most one per exercise. */
    val personalRecords: List<PersonalRecord>,
)

@Serializable
data class MuscleVolume(val muscle: String, val volumeKg: Double, val workingSets: Int)

@Serializable
data class PersonalRecord(
    val exerciseName: String,
    val weightKg: Double,
    val reps: Int,
    /** Estimated one-rep max (Epley); null above 12 reps, where the formula isn't reliable. */
    val estimated1RmKg: Double? = null,
    /** Day of the workout, e.g. "2026-11-12". */
    val date: String,
)

// ---- Server status and errors ----

/** Body of `GET /health`. */
@Serializable
data class HealthResponse(val status: String, val version: String, val database: String)

/**
 * Body of every error response. [error] is a fixed code the app can check; [message] is for people;
 * [details] lists every broken rule when validation fails.
 */
@Serializable
data class ErrorResponse(val error: String, val message: String, val details: List<String>? = null)
