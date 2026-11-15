package ro.fitnesshub.api

import kotlinx.serialization.Serializable

// The AI coach's data (plan section 7). The phone builds a [TrainingSummary] from its own database
// and Health Connect; the plateau detector (ro.fitnesshub.coach.PlateauDetector) turns it into
// [CoachFindings]: the facts the coach explains. The detector runs on the phone (offline answer)
// and on the server (before asking Gemini), so these classes live here, shared by both.
//
// Privacy: no names, no account, no exact times. Days are plain dates ("2026-11-12"), and only
// what the detector needs is included. The phone shows the user this exact data before sending it.

// ---- Detector input ----

/** Up to ~8 weeks of training and recovery, as of [today]. */
@Serializable
data class TrainingSummary(
    /** The day the summary was made, e.g. "2026-11-14"; every window is counted back from it. */
    val today: String,
    val lifts: List<LiftHistory>,
    /** One entry per night with sleep data; empty when the watch doesn't record sleep. */
    val sleep: List<DailyValue> = emptyList(),
    /** Resting heart rate per day, in bpm; empty when unknown. */
    val restingHr: List<DailyValue> = emptyList(),
    /** Average stress score per day (Huawei's 1–99 scale); empty when the watch doesn't measure it. */
    val stress: List<DailyValue> = emptyList(),
)

/** One exercise's history. Only working sets (no warm-ups). */
@Serializable
data class LiftHistory(
    val exercise: String,
    /** Main muscle, same names as the exercise library ("chest", "quads", …). */
    val muscle: String,
    val sessions: List<LiftSession>,
)

@Serializable
data class LiftSession(val date: String, val sets: List<SetSummary>)

@Serializable
data class SetSummary(val weightKg: Double, val reps: Int)

/** A number for one day: sleep in hours, or resting heart rate in bpm. */
@Serializable
data class DailyValue(val date: String, val value: Double)

// ---- Detector output ----

enum class LiftStatus {
    /** Estimated 1RM up by at least 1 % in the last two weeks compared to the two before. */
    Progressing,

    /** Less than 1 % up, but not clearly down. */
    Plateau,

    /** Down by more than 2.5 %. */
    Regressing,

    /** Not trained in both two-week windows (or too few sessions) to compare. */
    NotEnoughData,
}

/** Possible reasons a lift is stuck, each from a simple, explainable rule (see PlateauDetector). */
enum class Cause {
    /** The muscle was trained less than ~1.5 times a week. */
    LowFrequency,

    /** Fewer than 6 working sets a week for the muscle. */
    LowVolume,

    /** More than 25 working sets a week for the muscle: maybe too much to recover from. */
    HighVolume,

    /** Every set in the last 8 weeks was within a 3-rep span (e.g. always 5–7). */
    SameRepRange,

    /** Less than 7 h of sleep on average, or most nights under 7 h. */
    ShortSleep,

    /** Resting heart rate 3+ bpm above the four weeks before (fatigue, stress or illness). */
    RestingHrUp,

    /** Stress averaging 60+ ("medium" or higher on Huawei's scale), or up 10+ points on the four weeks before. */
    HighStress,
}

/** What the detector found for one exercise. Numbers are rounded: the coach doesn't need more. */
@Serializable
data class LiftFindings(
    val exercise: String,
    val muscle: String,
    val status: LiftStatus,
    /** Best estimated 1RM in days 15–28 before today (kg, to 0.5). */
    val e1RmBeforeKg: Double? = null,
    /** Best estimated 1RM in the last 14 days (kg, to 0.5). */
    val e1RmNowKg: Double? = null,
    /** Change between the two, in percent (1 decimal). */
    val changePercent: Double? = null,
    /** Sessions of this exercise per week, last 4 weeks. */
    val sessionsPerWeek: Double,
    /** Days per week the muscle was trained (by any exercise), last 4 weeks. */
    val muscleDaysPerWeek: Double,
    /** Working sets per week for the muscle (all its exercises), last 4 weeks. */
    val muscleSetsPerWeek: Double,
    /** Reps used in the last 8 weeks, e.g. "5–8"; null if no sets. */
    val repRange: String? = null,
    /** Likely reasons, only for a Plateau or Regressing lift. */
    val causes: List<Cause> = emptyList(),
)

@Serializable
data class CoachFindings(
    /** Stuck lifts first, then the others. */
    val lifts: List<LiftFindings>,
    /** Average sleep over the last 4 weeks (hours, 1 decimal); null without sleep data. */
    val avgSleepHours: Double? = null,
    val nightsUnder7h: Int? = null,
    /** Resting HR, last 4 weeks minus the 4 before (bpm, 1 decimal); null without enough data. */
    val restingHrChangeBpm: Double? = null,
    /** Average daily stress score over the last 4 weeks (1 decimal); null without enough data. */
    val avgStress: Double? = null,
    /** Stress, last 4 weeks minus the 4 before (points, 1 decimal); null without enough data. */
    val stressChange: Double? = null,
    /** What wasn't available, e.g. "sleep", so the coach doesn't guess about it. */
    val dataMissing: List<String> = emptyList(),
)

// ---- POST /api/coach/analyze ----

/** Longest question the coach accepts; the app's text field and the server's validation both use it. */
const val COACH_MAX_QUESTION = 300

/** What the app sends: the user's question and the summary shown on the "What will be sent" screen. */
@Serializable
data class CoachRequest(
    /** E.g. "Why is my bench stuck?"; at most 300 characters. */
    val question: String,
    val summary: TrainingSummary,
)

/** The server's answer: the detector's facts and the AI's explanation of them. */
@Serializable
data class CoachResponse(
    /** Plain text written by the AI from [findings]; may be wrong, and is not medical advice. */
    val answer: String,
    val findings: CoachFindings,
)
