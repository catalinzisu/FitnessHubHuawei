package ro.fitnesshub.ui.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ro.fitnesshub.FitnessHubApp
import ro.fitnesshub.data.coach.CoachRepository
import ro.fitnesshub.data.coach.SummaryBuilder
import java.time.LocalDate

data class CoachPreviewUiState(
    val loading: Boolean = true,
    val overview: SummaryBuilder.Overview? = null,
    /** The exact JSON the coach would send. */
    val json: String = "",
    /** First day included, e.g. "2026-09-20". */
    val fromDate: String = "",
)

/** Builds the summary once when the screen opens; it survives rotation with the ViewModel. */
class CoachPreviewViewModel(private val repository: CoachRepository) : ViewModel() {

    private val _state = MutableStateFlow(CoachPreviewUiState())
    val state: StateFlow<CoachPreviewUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val summary = repository.summary()
            _state.value = CoachPreviewUiState(
                loading = false,
                overview = SummaryBuilder.overview(summary),
                json = SummaryBuilder.toJson(summary),
                fromDate = SummaryBuilder.firstDay(LocalDate.parse(summary.today)).toString(),
            )
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as FitnessHubApp
                CoachPreviewViewModel(app.container.coachRepository)
            }
        }
    }
}
