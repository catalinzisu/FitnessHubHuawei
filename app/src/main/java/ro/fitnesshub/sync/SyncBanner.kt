package ro.fitnesshub.sync

/**
 * What to tell the user when the server can't be used: a small warning sign on the Settings tab
 * and the message (with Retry) at the top of Settings. The app works the same either way
 * (everything is saved on the phone); it only says that syncing waits.
 */
enum class SyncBanner {
    None,

    /** The phone has no network. */
    Offline,

    /** Network is fine, but the last sync couldn't reach the server (down, timeout, 5xx). */
    ServerUnavailable,

    /** The last sync failed in a way retrying won't fix by itself (e.g. sign-in rejected). */
    SyncProblem;

    companion object {
        /**
         * Pure, so it is unit-tested (SyncBannerTest).
         * @param usesServer signed in and the build has a server address; otherwise nothing is synced, so nothing to report
         * @param lastSync result of the latest sync in this run of the app, null before the first one
         */
        fun of(usesServer: Boolean, online: Boolean, lastSync: ServerSync.Result?): SyncBanner = when {
            !usesServer -> None
            !online -> Offline
            lastSync == ServerSync.Result.RetryLater -> ServerUnavailable
            lastSync == ServerSync.Result.Failed -> SyncProblem
            else -> None
        }
    }
}
