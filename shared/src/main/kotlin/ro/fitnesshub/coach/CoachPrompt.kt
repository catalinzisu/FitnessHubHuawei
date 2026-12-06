package ro.fitnesshub.coach

import kotlinx.serialization.json.Json
import ro.fitnesshub.api.CoachFindings

/**
 * What the AI is told (plan section 7). Pure text building.
 * The AI gets only the detector's findings and the question: never the raw summary, never who asks.
 * Shared, so the server (GeminiCoach) and the app (when the server can't be reached, FirebaseCoachAi)
 * send Gemini exactly the same rules and message.
 */
object CoachPrompt {

    /** The Gemini model both use. The server's GEMINI_MODEL can override it there. */
    const val MODEL = "gemini-3.5-flash-lite"

    /** The coach's rules, sent as Gemini's system instruction. */
    val RULES = """
        You are a gym coach inside a fitness app. Explain possible reasons for the user's training
        progress using ONLY the findings provided, which come from a rule-based plateau detector.
        Mention the specific numbers you rely on. Give 2-4 practical suggestions about training,
        sleep or recovery. Keep the answer under 200 words.
        If something is listed as missing from the data, say so instead of guessing.
        You are not a doctor: do not diagnose and do not give medical advice.
        If the user mentions pain, injury, dizziness, chest pain or feeling unwell, tell them to stop
        training and see a doctor. Otherwise don't add a disclaimer: the app shows one under every answer.
        Never recommend extreme diets, very low calorie intake, drugs, or specific supplement doses.
        Talk to the user directly about their training: never mention the detector, "findings", JSON or
        field names. If there are no lifts, say they need to log a few weeks of workouts first, so there
        is something to compare.
        Write plain text without Markdown (no #, *, or tables); short paragraphs or "- " lists are fine.
        Answer in the language of the question.
    """.trimIndent()

    /** How the findings' fields should be read; part of the message, so the AI doesn't misread them. */
    private val GLOSSARY = """
        Field guide: e1Rm = estimated one-rep max in kg (Epley); "before" = days 15-28 ago, "now" = last 14 days;
        changePercent compares them. Status: Progressing (>= +1 %), Plateau, Regressing (< -2.5 %),
        NotEnoughData. muscleDaysPerWeek and muscleSetsPerWeek count every exercise for that muscle over 4 weeks.
        Causes: LowFrequency (< 1.5 days/week), LowVolume (< 6 sets/week), HighVolume (> 25 sets/week),
        SameRepRange (all sets within 3 reps for 8 weeks), ShortSleep (< 7 h average or most nights),
        RestingHrUp (+3 bpm vs the 4 weeks before), HighStress (average stress 60+ or up 10+ points).
        avgStress is the watch's daily stress score (1-29 relaxed, 30-59 normal, 60-79 medium, 80-99 high);
        stressChange compares the last 4 weeks with the 4 before.
    """.trimIndent()

    private val json = Json { encodeDefaults = false }

    /** The user's turn: findings as compact JSON, the field guide, then the question. */
    fun userMessage(findings: CoachFindings, question: String): String = buildString {
        appendLine("Findings:")
        appendLine(json.encodeToString(CoachFindings.serializer(), findings))
        appendLine()
        appendLine(GLOSSARY)
        appendLine()
        append("Question: ").append(question.trim())
    }
}
