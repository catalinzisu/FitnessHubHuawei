package ro.fitnesshub.sync

import org.junit.Assert.assertEquals
import org.junit.Test
import ro.fitnesshub.sync.ServerSync.Result

class SyncBannerTest {

    @Test
    fun noServerInUse_neverShowsABanner() {
        // Not signed in (or no server address): the app is fully local, so nothing is "waiting".
        for (online in listOf(true, false)) {
            for (last in listOf(null, *Result.entries.toTypedArray())) {
                assertEquals(SyncBanner.None, SyncBanner.of(usesServer = false, online = online, lastSync = last))
            }
        }
    }

    @Test
    fun noNetwork_isOffline_whateverTheLastSyncWas() {
        assertEquals(SyncBanner.Offline, SyncBanner.of(true, online = false, lastSync = null))
        assertEquals(SyncBanner.Offline, SyncBanner.of(true, online = false, lastSync = Result.Done))
        assertEquals(SyncBanner.Offline, SyncBanner.of(true, online = false, lastSync = Result.RetryLater))
    }

    @Test
    fun online_followsTheLastSync() {
        assertEquals(SyncBanner.None, SyncBanner.of(true, online = true, lastSync = null))
        assertEquals(SyncBanner.None, SyncBanner.of(true, online = true, lastSync = Result.Done))
        assertEquals(SyncBanner.ServerUnavailable, SyncBanner.of(true, online = true, lastSync = Result.RetryLater))
        assertEquals(SyncBanner.SyncProblem, SyncBanner.of(true, online = true, lastSync = Result.Failed))
    }
}
