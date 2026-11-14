package ro.fitnesshub.server.coach

import ro.fitnesshub.api.CoachFindings
import ro.fitnesshub.server.UpstreamException

/**
 * Writes the coach's explanation of the detector's findings. [GeminiCoach] does it with Gemini;
 * tests pass a fake, so they never call Google. Failures are thrown as [UpstreamException] (→ 502).
 */
fun interface CoachAi {
    suspend fun answer(findings: CoachFindings, question: String): String

    companion object {
        /** Used when GEMINI_API_KEY isn't set: the server runs, but the coach route answers 502. */
        val NotConfigured = CoachAi { _, _ -> throw UpstreamException("GEMINI_API_KEY is not set") }
    }
}
