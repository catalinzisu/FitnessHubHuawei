package ro.fitnesshub.server

import io.ktor.server.application.Application
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import org.slf4j.LoggerFactory
import ro.fitnesshub.server.coach.CoachAi
import ro.fitnesshub.server.coach.GeminiCoach
import ro.fitnesshub.server.db.AppDatabase

/**
 * Entry point of `./gradlew :server:run`. Settings come from environment variables:
 * FIREBASE_PROJECT_ID (required; `run` also reads it from local.properties), PORT (default 8080),
 * DB_URL (default: a file in server/db/), GEMINI_API_KEY (optional; `run` reads it from the
 * git-ignored .env file; without it the AI coach answers 502) and GEMINI_MODEL (optional).
 */
fun main() {
    val projectId = System.getenv("FIREBASE_PROJECT_ID")?.takeIf { it.isNotBlank() }
        ?: error(
            "FIREBASE_PROJECT_ID is not set. Put firebase.projectId=<your project id> in local.properties " +
                "or set the environment variable (see server/README.md).",
        )
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    val database = AppDatabase(System.getenv("DB_URL") ?: AppDatabase.DEFAULT_URL)
    val firebase = FirebaseAuthConfig.forProject(projectId)
    val log = LoggerFactory.getLogger("Startup")
    val coachAi = System.getenv("GEMINI_API_KEY")?.takeIf { it.isNotBlank() }
        ?.let { key -> GeminiCoach(key, model = System.getenv("GEMINI_MODEL")?.takeIf { it.isNotBlank() } ?: GeminiCoach.DEFAULT_MODEL) }
        ?.also { log.info("AI coach: Gemini model ${it.model}") } // the model, never the key
        ?: CoachAi.NotConfigured.also { log.warn("GEMINI_API_KEY is not set: the AI coach will answer 502") }
    // 0.0.0.0 = every network interface; the app reaches it through `adb reverse tcp:8080 tcp:8080`.
    embeddedServer(Netty, port = port, host = "0.0.0.0") { module(database, firebase, coachAi) }.start(wait = true)
}

/**
 * Sets up the whole server. Tests call this same function inside `testApplication`
 * (with an in-memory database, their own token keys and a fake AI), so they run the production code.
 */
fun Application.module(database: AppDatabase, firebase: FirebaseAuthConfig, coachAi: CoachAi = CoachAi.NotConfigured) {
    configureSerialization()
    configureValidation()
    configureLogging()
    configureErrors()
    configureAuthentication(firebase)
    configureRouting(database, coachAi)
}
