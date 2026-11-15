package ro.fitnesshub.data.coach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.fitnesshub.api.CoachFindings
import ro.fitnesshub.api.CoachResponse
import ro.fitnesshub.api.LiftHistory
import ro.fitnesshub.api.LiftSession
import ro.fitnesshub.api.LiftStatus
import ro.fitnesshub.api.SetSummary
import ro.fitnesshub.api.TrainingSummary
import ro.fitnesshub.data.remote.ApiError
import ro.fitnesshub.data.remote.ApiResult

class CoachResultTest {

    /** Bench at the same weight two weeks apart: the detector says Plateau. */
    private val summary = TrainingSummary(
        today = "2026-11-14",
        lifts = listOf(
            LiftHistory(
                "Bench Press", "chest",
                listOf(LiftSession("2026-10-25", listOf(SetSummary(80.0, 6))), LiftSession("2026-11-11", listOf(SetSummary(80.0, 6)))),
            ),
        ),
    )

    @Test
    fun serverAnswer_isShownAsIs() {
        val serverFindings = CoachFindings(emptyList())
        val result = CoachResult.from("Why?", summary, ApiResult.Success(CoachResponse("Sleep more.", serverFindings)))
        assertEquals(CoachResult.Ai("Why?", "Sleep more.", serverFindings), result)
    }

    @Test
    fun anyFailure_fallsBackToTheDetectorOnThePhone() {
        val result = CoachResult.from("Why?", summary, ApiResult.Failure(ApiError.Offline))
        assertTrue(result is CoachResult.Offline)
        assertEquals(OfflineReason.Unreachable, (result as CoachResult.Offline).reason)
        assertEquals(LiftStatus.Plateau, result.findings.lifts.single().status)
        assertEquals("Why?", result.question)
    }

    @Test
    fun aiOff_answersOnThePhone() {
        val result = CoachResult.local("Why?", summary, OfflineReason.AiOff)
        assertEquals(OfflineReason.AiOff, (result as CoachResult.Offline).reason)
        assertEquals(LiftStatus.Plateau, result.findings.lifts.single().status)
    }

    @Test
    fun tryAgain_onlyWhenAskingAgainCanHelp() {
        // The server or the AI may be back next time.
        assertTrue(OfflineReason.Unreachable.canRetry)
        assertTrue(OfflineReason.AiUnavailable.canRetry)
        assertTrue(OfflineReason.Other.canRetry)
        // These need the user to do something first (turn AI on, sign in) or can't change at all.
        assertFalse(OfflineReason.AiOff.canRetry)
        assertFalse(OfflineReason.NotSignedIn.canRetry)
        assertFalse(OfflineReason.NoServer.canRetry)
    }

    @Test
    fun reasons_explainWhatWentWrong() {
        assertEquals(OfflineReason.NotSignedIn, OfflineReason.of(ApiError.NotSignedIn))
        assertEquals(OfflineReason.NoServer, OfflineReason.of(ApiError.NotConfigured))
        assertEquals(OfflineReason.Unreachable, OfflineReason.of(ApiError.Offline))
        assertEquals(OfflineReason.Unreachable, OfflineReason.of(ApiError.Timeout))
        assertEquals(OfflineReason.AiUnavailable, OfflineReason.of(ApiError.Server(502)))
        assertEquals(OfflineReason.Other, OfflineReason.of(ApiError.Unauthorized))
        assertEquals(OfflineReason.Other, OfflineReason.of(ApiError.Invalid(listOf("question must not be empty"))))
    }
}
