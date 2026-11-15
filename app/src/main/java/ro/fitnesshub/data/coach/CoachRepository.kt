package ro.fitnesshub.data.coach

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ro.fitnesshub.api.CoachFindings
import ro.fitnesshub.api.CoachRequest
import ro.fitnesshub.api.TrainingSummary
import ro.fitnesshub.coach.PlateauDetector
import ro.fitnesshub.data.db.DailySummaryDao
import ro.fitnesshub.data.db.GymDao
import ro.fitnesshub.data.db.StressDao
import ro.fitnesshub.data.remote.FitnessApi
import java.time.Clock
import java.time.LocalDate

/**
 * The AI coach's data on the phone. Reads Room (workouts, the daily sleep / resting HR cache, stress)
 * and asks our server, which asks Gemini. Without the server, the plateau detector runs here.
 */
class CoachRepository(
    private val gymDao: GymDao,
    private val dailySummaryDao: DailySummaryDao,
    private val stressDao: StressDao,
    private val api: FitnessApi,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    /** The anonymous summary of the last 8 weeks (see [SummaryBuilder] for what is in it). */
    suspend fun summary(): TrainingSummary {
        val zone = clock.zone
        val today = LocalDate.now(clock)
        val first = SummaryBuilder.firstDay(today)
        val since = first.atStartOfDay(zone).toInstant().toEpochMilli()
        return SummaryBuilder.build(
            today = today,
            zone = zone,
            sets = gymDao.coachSets(since),
            days = dailySummaryDao.range(first.toString(), today.toString()),
            stress = stressDao.range(first.toString(), today.toString()),
        )
    }

    /** The detector's findings on this phone only (no network); used for the quick questions. */
    suspend fun localFindings(): CoachFindings {
        val summary = summary()
        return withContext(Dispatchers.Default) { PlateauDetector.analyze(summary) }
    }

    /**
     * Answers [question]. With [useAi] (the user opted in) the question and summary go to the server;
     * any failure falls back to the detector on the phone. Without it, nothing leaves the phone.
     */
    suspend fun ask(question: String, useAi: Boolean): CoachResult {
        val summary = summary()
        if (!useAi) return withContext(Dispatchers.Default) { CoachResult.local(question, summary, OfflineReason.AiOff) }
        val result = api.analyze(CoachRequest(question, summary))
        return withContext(Dispatchers.Default) { CoachResult.from(question, summary, result) }
    }
}
