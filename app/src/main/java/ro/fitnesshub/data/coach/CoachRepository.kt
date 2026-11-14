package ro.fitnesshub.data.coach

import ro.fitnesshub.api.TrainingSummary
import ro.fitnesshub.data.db.DailySummaryDao
import ro.fitnesshub.data.db.GymDao
import java.time.Clock
import java.time.LocalDate

/** The AI coach's data on the phone. Only reads Room: workouts, and the daily sleep / resting HR cache. */
class CoachRepository(
    private val gymDao: GymDao,
    private val dailySummaryDao: DailySummaryDao,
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
        )
    }
}
