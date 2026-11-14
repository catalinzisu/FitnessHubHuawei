package ro.fitnesshub.server.coach

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import ro.fitnesshub.api.Cause
import ro.fitnesshub.api.CoachFindings
import ro.fitnesshub.api.LiftFindings
import ro.fitnesshub.api.LiftStatus
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Asks the REAL Gemini one question, to check that the key and model work. Skipped unless
 * GEMINI_API_KEY is set (so CI and normal runs never call Google). To run it:
 *   set -a; . ./.env; set +a; ./gradlew :server:test --tests '*GeminiLiveTest*' -i
 */
class GeminiLiveTest {

    @Test
    fun realGemini_answersAboutAPlateau() {
        val key = System.getenv("GEMINI_API_KEY")
        assumeTrue("GEMINI_API_KEY not set: live test skipped", !key.isNullOrBlank())
        val model = System.getenv("GEMINI_MODEL")?.takeIf { it.isNotBlank() } ?: GeminiCoach.DEFAULT_MODEL

        val findings = CoachFindings(
            lifts = listOf(
                LiftFindings(
                    exercise = "Bench Press", muscle = "chest", status = LiftStatus.Plateau,
                    e1RmBeforeKg = 93.5, e1RmNowKg = 93.5, changePercent = 0.0,
                    sessionsPerWeek = 1.0, muscleDaysPerWeek = 1.0, muscleSetsPerWeek = 4.5, repRange = "5–6",
                    causes = listOf(Cause.LowFrequency, Cause.LowVolume, Cause.SameRepRange, Cause.ShortSleep),
                ),
            ),
            avgSleepHours = 6.2,
            nightsUnder7h = 19,
            dataMissing = listOf("resting heart rate"),
        )
        val answer = runBlocking { GeminiCoach(key!!, model).answer(findings, "Why is my bench stuck?") }

        println("---- Gemini ($model) ----\n$answer\n----")
        assertTrue(answer.length > 50)
    }
}
