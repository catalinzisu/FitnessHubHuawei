package ro.fitnesshub.data.coach

import ro.fitnesshub.api.CoachFindings
import ro.fitnesshub.api.CoachResponse
import ro.fitnesshub.api.TrainingSummary
import ro.fitnesshub.coach.PlateauDetector
import ro.fitnesshub.data.remote.ApiError
import ro.fitnesshub.data.remote.ApiResult

/** What the Coach screen shows after a question: the AI's answer, or the phone's own findings. */
sealed interface CoachResult {
    val question: String
    val findings: CoachFindings

    /** The server answered: Gemini's explanation of the detector's [findings]. */
    data class Ai(override val question: String, val answer: String, override val findings: CoachFindings) : CoachResult

    /** No AI answer: the plateau detector ran on the phone instead, and [reason] says why. */
    data class Offline(override val question: String, override val findings: CoachFindings, val reason: OfflineReason) : CoachResult

    companion object {
        /**
         * The server's answer, or — whatever went wrong — the same detector run on this phone.
         * The coach always answers with facts; only the AI explanation can be missing. Pure (CoachResultTest).
         */
        fun from(question: String, summary: TrainingSummary, result: ApiResult<CoachResponse>): CoachResult = when (result) {
            is ApiResult.Success -> Ai(question, result.value.answer, result.value.findings)
            is ApiResult.Failure -> local(question, summary, OfflineReason.of(result.error))
        }

        /** No server call at all (AI explanations are off): the detector's findings on this phone. */
        fun local(question: String, summary: TrainingSummary, reason: OfflineReason): CoachResult =
            Offline(question, PlateauDetector.analyze(summary), reason)
    }
}

/** Why there is no AI answer, in terms the screen can explain. */
enum class OfflineReason {
    /** The user hasn't turned on AI explanations, so nothing was sent. */
    AiOff,

    /** Not signed in: the server only answers signed-in users. */
    NotSignedIn,

    /** This build has no server address. */
    NoServer,

    /** No connection, the server isn't running, or it didn't answer in time. */
    Unreachable,

    /** The server is up but the AI failed (502: no key, quota used up, …) or the server failed. */
    AiUnavailable,

    /** Anything else (e.g. sign-in rejected, request refused). */
    Other;

    /** Asking again may work (the server or the AI may be back); the other reasons need the user to act. */
    val canRetry: Boolean get() = this == Unreachable || this == AiUnavailable || this == Other

    companion object {
        fun of(error: ApiError): OfflineReason = when (error) {
            ApiError.NotSignedIn -> NotSignedIn
            ApiError.NotConfigured -> NoServer
            ApiError.Offline, ApiError.Timeout -> Unreachable
            is ApiError.Server -> AiUnavailable
            else -> Other
        }
    }
}
