package ro.fitnesshub.sync

import android.content.Context
import androidx.core.content.edit
import ro.fitnesshub.data.GymRepository
import ro.fitnesshub.data.HealthRepository
import ro.fitnesshub.util.AppLog
import java.time.LocalDate

/**
 * One sync pass, used both when the app opens and by [SyncWorker] in the background:
 * the last [days] daily summaries, then watch data for recent gym sessions.
 * Plus a one-time load of older days ([loadHistoryIfNeeded]) for a fresh install.
 */
class HealthSync(
    private val health: HealthRepository,
    private val gym: GymRepository,
    context: Context,
) {
    /** Remembers whether the history was loaded (and with which access). */
    private val prefs = context.getSharedPreferences("health_sync", Context.MODE_PRIVATE)

    suspend fun syncRecent(days: Int = RECENT_DAYS) {
        val today = LocalDate.now()
        // Yesterday too: Gadgetbridge may have synced the end of the day only this morning.
        for (offset in 0 until days) health.syncDay(today.minusDays(offset.toLong()))
        gym.attachMissingWatchStats()
    }

    /**
     * Copies the days before the last [RECENT_DAYS] (up to [HISTORY_DAYS] back) from Health Connect
     * into Room, so the dashboard and the coach have weeks of watch data from the first day,
     * not only the days the app happened to be opened.
     *
     * Runs once. It runs a second time if the user later allows "past data": until then Health
     * Connect hides other apps' data older than 30 days, so those days were loaded empty.
     * If it is interrupted (app closed, error), nothing is remembered and it starts again next time.
     *
     * @param onProgress days done and days in total, for the progress text
     * @return true when it loaded something, false when there was nothing to do
     */
    suspend fun loadHistoryIfNeeded(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): Boolean {
        val withHistory = health.canReadHistory()
        val needed = when (prefs.getInt(KEY_HISTORY, NOT_LOADED)) {
            NOT_LOADED -> true
            LOADED_LAST_30_DAYS -> withHistory // now it can see further back
            else -> false
        }
        if (!needed) return false

        val today = LocalDate.now()
        val total = HISTORY_DAYS - RECENT_DAYS
        for (i in 0 until total) {
            health.syncDay(today.minusDays((RECENT_DAYS + i).toLong()))
            onProgress(i + 1, total)
        }
        gym.attachMissingWatchStats()
        prefs.edit { putInt(KEY_HISTORY, if (withHistory) LOADED_ALL else LOADED_LAST_30_DAYS) }
        AppLog.i(TAG, "History loaded: $total days (past data allowed: $withHistory)")
        return true
    }

    /**
     * Settings > Reload watch history: forgets that the history was loaded and loads it again,
     * e.g. after Gadgetbridge sent its older data to Health Connect.
     * @return days that have watch data, and days looked at
     */
    suspend fun reloadHistory(): Pair<Int, Int> {
        prefs.edit { remove(KEY_HISTORY) }
        syncRecent()
        loadHistoryIfNeeded()
        val today = LocalDate.now()
        return health.daysWithData(today.minusDays(HISTORY_DAYS - 1L), today) to HISTORY_DAYS
    }

    companion object {
        private const val TAG = "Sync"

        /** Today and yesterday, synced on every refresh. */
        const val RECENT_DAYS = 2

        /** 8 weeks: as far back as the coach looks (SummaryBuilder.WEEKS). */
        const val HISTORY_DAYS = 56

        private const val KEY_HISTORY = "history_loaded"
        private const val NOT_LOADED = 0
        private const val LOADED_LAST_30_DAYS = 1
        private const val LOADED_ALL = 2
    }
}
