import java.util.Properties

// Fitness Hub backend: a Ktor server that runs on the JVM (not on the phone).
// Start it with:  ./gradlew :server:run   (listens on port 8080, or $PORT)
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization) // @Serializable request/response classes
    application // adds the "run" task
}

application {
    mainClass.set("ro.fitnesshub.server.ApplicationKt")
}

// `run` fills in the server's environment variables (see Application.kt) from two files that are
// not in git, unless the variable is already set in the shell:
//  - .env in the project root, for secrets: lines like GEMINI_API_KEY=... (see .env.example);
//  - local.properties, for firebase.projectId → FIREBASE_PROJECT_ID (shared with the app's build).
tasks.named<JavaExec>("run") {
    val dotEnv = rootProject.file(".env")
    if (dotEnv.exists()) {
        dotEnv.readLines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && "=" in it }
            .forEach { line ->
                val name = line.substringBefore("=").trim()
                val value = line.substringAfter("=").trim().removeSurrounding("\"")
                if (System.getenv(name) == null && value.isNotEmpty()) environment(name, value)
            }
    }
    val localProperties = rootProject.file("local.properties")
    if (System.getenv("FIREBASE_PROJECT_ID") == null && localProperties.exists()) {
        val properties = Properties().apply { localProperties.inputStream().use { load(it) } }
        properties.getProperty("firebase.projectId")?.let { environment("FIREBASE_PROJECT_ID", it) }
    }
}

dependencies {
    implementation(project(":shared")) // the API's JSON classes, shared with the app
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.ktor.server.call.logging)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.request.validation)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.auth.jwt) // checks Firebase ID tokens (JWT); brings java-jwt + jwks-rsa
    implementation(libs.exposed.core) // SQL from Kotlin code (tables, queries)
    implementation(libs.exposed.jdbc)
    implementation(libs.h2) // the database itself: a single file, no install needed
    implementation(libs.logback.classic)
    // Calls the Gemini API for the AI coach (same HTTP client as the app).
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)

    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.mock) // made-up Gemini answers for GeminiCoachTest
    testImplementation(libs.kotlin.test.junit)
}
