package ro.fitnesshub.data.coach

import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.content
import kotlinx.coroutines.CancellationException
import ro.fitnesshub.api.CoachFindings
import ro.fitnesshub.coach.CoachPrompt
import ro.fitnesshub.util.AppLog

/** Writes the coach's explanation of the detector's findings. A fake one is used in tests. */
fun interface CoachAi {
    /** The AI's answer, or null when it couldn't be reached. */
    suspend fun answer(findings: CoachFindings, question: String): String?
}

/**
 * Asks Gemini straight from the phone through Firebase AI Logic, when our server can't be reached
 * (e.g. away from the laptop). There is no API key in the app: Firebase uses the app's own Firebase
 * project. Gemini gets the same rules and message as from the server (CoachPrompt, :shared),
 * so only the detector's findings and the question, nothing that says who asks.
 */
class FirebaseCoachAi : CoachAi {

    // Created on first use; "googleAI" = the Gemini Developer API (free on the Spark plan).
    private val model by lazy {
        Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = CoachPrompt.MODEL,
            systemInstruction = content { text(CoachPrompt.RULES) },
        )
    }

    override suspend fun answer(findings: CoachFindings, question: String): String? = try {
        model.generateContent(CoachPrompt.userMessage(findings, question)).text?.trim()?.takeIf { it.isNotEmpty() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // E.g. no internet, AI Logic not enabled in the Firebase console, or the daily quota used up.
        // Firebase's message (e.g. "model not found", "quota exceeded") holds no data about the user.
        AppLog.w(TAG, "Firebase AI failed: ${e::class.simpleName}: ${e.message?.take(300)}")
        null
    }

    private companion object {
        const val TAG = "Coach"
    }
}
