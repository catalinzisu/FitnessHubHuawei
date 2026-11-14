package ro.fitnesshub.ui.coach

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ro.fitnesshub.FitnessHubApp
import ro.fitnesshub.R
import ro.fitnesshub.api.COACH_MAX_QUESTION
import ro.fitnesshub.api.LiftStatus
import ro.fitnesshub.data.coach.CoachConsent
import ro.fitnesshub.data.coach.CoachRepository
import ro.fitnesshub.data.coach.CoachResult

data class CoachUiState(
    /** The "ask your own question" field. */
    val question: String = "",
    @param:StringRes val questionError: Int? = null,
    /** A question is on its way to the server. */
    val asking: Boolean = false,
    /** The latest answer (AI or offline findings); null before the first question. */
    val result: CoachResult? = null,
    /** The first stuck lift the phone's own detector found, for the "Why is my … stuck?" chip. */
    val stuckLift: String? = null,
    /** The user turned on AI explanations (opt-in); off → the opt-in card is shown and nothing is sent. */
    val aiEnabled: Boolean = false,
)

/** The Coach tab. One question at a time; the answer stays on screen across rotation (ViewModel). */
class CoachViewModel(
    private val repository: CoachRepository,
    private val consent: CoachConsent,
) : ViewModel() {

    private val _state = MutableStateFlow(CoachUiState())
    val state: StateFlow<CoachUiState> = _state.asStateFlow()

    init {
        // Follows the switch here and in Settings.
        viewModelScope.launch {
            consent.enabled.collect { enabled -> _state.update { it.copy(aiEnabled = enabled) } }
        }
        // Offline and fast: only to offer a quick question about the user's own stuck lift.
        viewModelScope.launch {
            val findings = repository.localFindings()
            val stuck = findings.lifts.firstOrNull { it.status == LiftStatus.Regressing || it.status == LiftStatus.Plateau }
            _state.update { it.copy(stuckLift = stuck?.exercise) }
        }
    }

    fun onQuestionChange(text: String) {
        _state.update { it.copy(question = text.take(COACH_MAX_QUESTION), questionError = null) }
    }

    /** Asks the typed question. */
    fun askTyped() = ask(_state.value.question)

    /** Asks [question] (a quick question or the typed one). Ignored while another one is running. */
    fun ask(question: String) {
        val text = question.trim()
        if (text.isEmpty()) {
            _state.update { it.copy(questionError = R.string.coach_question_required) }
            return
        }
        if (_state.value.asking) return
        _state.update { it.copy(asking = true, questionError = null) }
        viewModelScope.launch {
            val result = repository.ask(text, useAi = consent.enabled.value)
            _state.update { it.copy(asking = false, result = result, question = "") }
        }
    }

    /** The opt-in card's "Turn on" button. */
    fun enableAi() = consent.setEnabled(true)

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as FitnessHubApp
                CoachViewModel(app.container.coachRepository, app.container.coachConsent)
            }
        }
    }
}
