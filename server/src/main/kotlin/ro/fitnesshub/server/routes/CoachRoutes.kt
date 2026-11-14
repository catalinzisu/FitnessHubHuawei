package ro.fitnesshub.server.routes

import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.post
import ro.fitnesshub.api.CoachRequest
import ro.fitnesshub.api.CoachResponse
import ro.fitnesshub.coach.PlateauDetector
import ro.fitnesshub.server.coach.CoachAi
import ro.fitnesshub.server.db.UserRepository

/**
 * The AI coach. Business logic in two steps (plan section 7):
 *  1. the plateau detector finds the facts in the summary (plain rules, :shared module);
 *  2. the AI explains those facts and answers the question.
 * Nothing is stored, and the question and summary are not logged.
 */
fun Route.coachRoutes(users: UserRepository, ai: CoachAi) {
    // POST /api/coach/analyze  body: CoachRequest (checked by Validation.coach) → CoachResponse
    // 502 when the AI fails; the app then shows the detector's findings on its own.
    post("/coach/analyze") {
        call.currentUser(users)
        val request = call.receive<CoachRequest>()
        val findings = PlateauDetector.analyze(request.summary)
        val answer = ai.answer(findings, request.question.trim())
        call.respond(CoachResponse(answer = answer, findings = findings))
    }
}
