package ro.fitnesshub.server.coach

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ro.fitnesshub.api.CoachFindings
import ro.fitnesshub.coach.CoachPrompt
import ro.fitnesshub.server.UpstreamException

/**
 * [CoachAi] with Google's Gemini API (REST `models.generateContent`, called with Ktor Client).
 * The API key comes from the GEMINI_API_KEY environment variable (see Application.kt) and is only
 * sent in the `x-goog-api-key` header to Google; it is never logged or returned to the app.
 *
 * @param model e.g. "gemini-3.5-flash-lite"; GEMINI_MODEL overrides the default
 * @param engine OkHttp normally; tests pass a MockEngine with made-up Gemini answers
 */
class GeminiCoach(
    private val apiKey: String,
    val model: String = DEFAULT_MODEL,
    engine: HttpClientEngine = OkHttp.create(),
) : CoachAi {

    private val client = HttpClient(engine) {
        expectSuccess = false // statuses are checked below
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; explicitNulls = false })
        }
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            requestTimeoutMillis = 60_000 // the model can take a while to write
        }
    }

    override suspend fun answer(findings: CoachFindings, question: String): String {
        val request = GenerateRequest(
            systemInstruction = Content(parts = listOf(Part(CoachPrompt.RULES))),
            contents = listOf(Content(role = "user", parts = listOf(Part(CoachPrompt.userMessage(findings, question))))),
            generationConfig = GenerationConfig(maxOutputTokens = MAX_OUTPUT_TOKENS),
        )
        val response = try {
            client.post("$BASE_URL/models/$model:generateContent") {
                header("x-goog-api-key", apiKey)
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No connection to Google, timeout, … The message names the problem, never the key.
            throw UpstreamException("Gemini unreachable: ${e::class.simpleName}")
        }
        // 429 = free quota used up, 400 = bad request (e.g. unknown model), 403 = bad key, 5xx = Google's side.
        if (!response.status.isSuccess()) throw UpstreamException("Gemini answered HTTP ${response.status.value}")
        val body = try {
            response.body<GenerateResponse>()
        } catch (e: Exception) {
            throw UpstreamException("Gemini answer couldn't be read")
        }
        return textOf(body)
    }

    companion object {
        const val DEFAULT_MODEL = CoachPrompt.MODEL
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private const val MAX_OUTPUT_TOKENS = 2048 // room for the model's thinking + ~200 words
        private const val MAX_ANSWER_CHARS = 3_000

        /**
         * Checks the answer before it goes to the app: the prompt wasn't blocked, the model finished
         * normally (or only ran out of length) and wrote some text. Its "thought" parts are dropped.
         */
        internal fun textOf(body: GenerateResponse): String {
            body.promptFeedback?.blockReason?.let { throw UpstreamException("Gemini blocked the prompt: $it") }
            val candidate = body.candidates.firstOrNull() ?: throw UpstreamException("Gemini gave no answer")
            if (candidate.finishReason != null && candidate.finishReason !in setOf("STOP", "MAX_TOKENS")) {
                throw UpstreamException("Gemini stopped: ${candidate.finishReason}")
            }
            val text = candidate.content?.parts.orEmpty()
                .filter { it.thought != true }
                .mapNotNull { it.text }
                .joinToString("")
                .trim()
            if (text.isEmpty()) throw UpstreamException("Gemini answer was empty")
            return text.take(MAX_ANSWER_CHARS)
        }
    }
}

// ---- Gemini's JSON (only the fields we use) ----

@Serializable
internal data class GenerateRequest(
    val systemInstruction: Content,
    val contents: List<Content>,
    val generationConfig: GenerationConfig,
)

@Serializable
internal data class Content(val role: String? = null, val parts: List<Part> = emptyList())

@Serializable
internal data class Part(val text: String? = null, val thought: Boolean? = null)

@Serializable
internal data class GenerationConfig(val maxOutputTokens: Int)

@Serializable
internal data class GenerateResponse(
    val candidates: List<Candidate> = emptyList(),
    val promptFeedback: PromptFeedback? = null,
)

@Serializable
internal data class Candidate(val content: Content? = null, val finishReason: String? = null)

@Serializable
internal data class PromptFeedback(val blockReason: String? = null)
