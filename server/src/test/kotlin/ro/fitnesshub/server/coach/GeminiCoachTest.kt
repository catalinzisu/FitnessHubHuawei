package ro.fitnesshub.server.coach

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.runBlocking
import ro.fitnesshub.api.CoachFindings
import ro.fitnesshub.api.LiftFindings
import ro.fitnesshub.api.LiftStatus
import ro.fitnesshub.coach.CoachPrompt
import ro.fitnesshub.server.UpstreamException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The Gemini client against made-up Gemini answers (MockEngine): no network, no real key. */
class GeminiCoachTest {

    private val findings = CoachFindings(
        lifts = listOf(
            LiftFindings("Bench Press", "chest", LiftStatus.Plateau, 93.5, 93.5, 0.0, 1.0, 1.0, 3.0, "6"),
        ),
        dataMissing = listOf("sleep"),
    )

    private val json = headersOf(HttpHeaders.ContentType, "application/json")

    /** Runs one question against a fake Gemini that answers with [handler]. */
    private fun ask(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): String = runBlocking {
        GeminiCoach("test-key", model = "test-model", engine = MockEngine(handler)).answer(findings, "Why is my bench stuck?")
    }

    @Test
    fun sendsKeyModelRulesAndFindings_returnsTheText() {
        var seen: HttpRequestData? = null
        val answer = ask { request ->
            seen = request
            respond(
                """{"candidates":[{"content":{"role":"model","parts":[
                    {"text":"thinking...","thought":true},{"text":"Train chest "},{"text":"twice a week."}]},
                    "finishReason":"STOP"}]}""",
                HttpStatusCode.OK, json,
            )
        }
        assertEquals("Train chest twice a week.", answer) // the "thought" part is dropped

        val request = seen!!
        assertEquals("/v1beta/models/test-model:generateContent", request.url.encodedPath)
        assertEquals("test-key", request.headers["x-goog-api-key"])
        assertTrue("key" !in request.url.toString()) // the key is never in the URL
        val body = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
        assertTrue("You are a gym coach" in body)
        assertTrue("Bench Press" in body && "Plateau" in body)
        assertTrue("Why is my bench stuck?" in body)
    }

    @Test
    fun quotaUsedUp_isAnUpstreamError() {
        val error = assertFailsWith<UpstreamException> {
            ask { respond("""{"error":{"code":429}}""", HttpStatusCode.TooManyRequests, json) }
        }
        assertEquals("Gemini answered HTTP 429", error.message)
    }

    @Test
    fun blockedOrUnfinishedOrEmptyAnswers_areRejected() {
        assertFailsWith<UpstreamException> {
            ask { respond("""{"promptFeedback":{"blockReason":"SAFETY"}}""", HttpStatusCode.OK, json) }
        }
        assertFailsWith<UpstreamException> {
            ask { respond("""{"candidates":[{"content":{"parts":[{"text":"x"}]},"finishReason":"SAFETY"}]}""", HttpStatusCode.OK, json) }
        }
        assertFailsWith<UpstreamException> {
            ask { respond("""{"candidates":[{"content":{"parts":[{"text":"  "}]},"finishReason":"STOP"}]}""", HttpStatusCode.OK, json) }
        }
        assertFailsWith<UpstreamException> {
            ask { respond("not json", HttpStatusCode.OK, json) }
        }
    }

    @Test
    fun cutOffByLength_isStillAnAnswer() {
        val answer = ask {
            respond("""{"candidates":[{"content":{"parts":[{"text":"Train chest"}]},"finishReason":"MAX_TOKENS"}]}""", HttpStatusCode.OK, json)
        }
        assertEquals("Train chest", answer)
    }

    @Test
    fun prompt_hasFindingsGlossaryAndQuestion() {
        val message = CoachPrompt.userMessage(findings, "  Why?  ")
        assertTrue(message.startsWith("Findings:\n{"))
        assertTrue("\"dataMissing\":[\"sleep\"]" in message)
        assertTrue("Field guide" in message)
        assertTrue(message.endsWith("Question: Why?"))
        assertTrue("medical advice" in CoachPrompt.RULES)
    }
}
