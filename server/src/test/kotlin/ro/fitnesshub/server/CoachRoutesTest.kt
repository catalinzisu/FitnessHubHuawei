package ro.fitnesshub.server

import io.ktor.client.call.body
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import ro.fitnesshub.api.CoachFindings
import ro.fitnesshub.api.CoachRequest
import ro.fitnesshub.api.CoachResponse
import ro.fitnesshub.api.DailyValue
import ro.fitnesshub.api.ErrorResponse
import ro.fitnesshub.api.LiftHistory
import ro.fitnesshub.api.LiftSession
import ro.fitnesshub.api.LiftStatus
import ro.fitnesshub.api.SetSummary
import ro.fitnesshub.api.TrainingSummary
import ro.fitnesshub.server.coach.CoachAi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CoachRoutesTest {

    /** Bench at the same weight two weeks apart: a plateau. */
    private val summary = TrainingSummary(
        today = "2026-11-14",
        lifts = listOf(
            LiftHistory(
                "Bench Press", "chest",
                listOf(
                    LiftSession("2026-10-25", listOf(SetSummary(80.0, 6))),
                    LiftSession("2026-11-11", listOf(SetSummary(80.0, 6))),
                ),
            ),
        ),
    )
    private val request = CoachRequest("  Why is my bench stuck?  ", summary)

    /** A fake AI that remembers what it was given. */
    private class RecordingAi : CoachAi {
        var findings: CoachFindings? = null
        var question: String? = null
        override suspend fun answer(findings: CoachFindings, question: String): String {
            this.findings = findings
            this.question = question
            return "Train chest twice a week."
        }
    }

    @Test
    fun analyze_runsTheDetector_andReturnsTheAiAnswer() {
        val ai = RecordingAi()
        apiTest(ai) {
            val response = clientFor("alice").post("/api/coach/analyze") { setBody(request) }

            assertEquals(HttpStatusCode.OK, response.status)
            val body = response.body<CoachResponse>()
            assertEquals("Train chest twice a week.", body.answer)
            assertEquals(LiftStatus.Plateau, body.findings.lifts.single().status)
            // The AI got the detector's findings (not the raw summary) and the trimmed question.
            assertEquals(body.findings, ai.findings)
            assertEquals("Why is my bench stuck?", ai.question)
        }
    }

    @Test
    fun analyze_whenTheAiFails_502() = apiTest(CoachAi { _, _ -> throw UpstreamException("Gemini answered HTTP 429") }) {
        val response = clientFor("alice").post("/api/coach/analyze") { setBody(request) }

        assertEquals(HttpStatusCode.BadGateway, response.status)
        val error = response.body<ErrorResponse>()
        assertEquals("upstream_failed", error.error)
        assertTrue("429" !in error.message) // details stay in the server log
    }

    @Test
    fun analyze_withoutAKey_502() = apiTest {
        val response = clientFor("alice").post("/api/coach/analyze") { setBody(request) }
        assertEquals(HttpStatusCode.BadGateway, response.status)
    }

    @Test
    fun analyze_invalidRequest_400_beforeTheAiIsAsked() {
        val ai = RecordingAi()
        apiTest(ai) {
            val bad = CoachRequest(
                question = " ",
                summary = summary.copy(today = "14.11.2026", sleep = listOf(DailyValue("2026-11-13", 30.0))),
            )
            val response = clientFor("alice").post("/api/coach/analyze") { setBody(bad) }

            assertEquals(HttpStatusCode.BadRequest, response.status)
            val details = response.body<ErrorResponse>().details.orEmpty()
            assertTrue(details.any { it.startsWith("question") }, "$details")
            assertTrue(details.any { it.startsWith("summary.today") }, "$details")
            assertTrue(details.any { it.startsWith("summary.sleep[0].value") }, "$details")
            assertEquals(null, ai.question)
        }
    }
}
