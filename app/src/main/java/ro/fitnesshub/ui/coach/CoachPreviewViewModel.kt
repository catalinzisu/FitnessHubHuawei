package ro.fitnesshub.ui.coach

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import ro.fitnesshub.FitnessHubApp
import ro.fitnesshub.data.coach.CoachRepository
import ro.fitnesshub.data.coach.SummaryBuilder
import ro.fitnesshub.util.AppLog
import java.time.LocalDate

data class CoachPreviewUiState(
    val loading: Boolean = true,
    val overview: SummaryBuilder.Overview? = null,
    /** The exact JSON the coach would send. */
    val json: String = "",
    /** First day included, e.g. "2026-09-20". */
    val fromDate: String = "",
    /** The summary couldn't be built (e.g. the database couldn't be read); the screen offers to retry. */
    val failed: Boolean = false,
)

/** Builds the summary when the screen opens (and on retry); it survives rotation with the ViewModel. */
class CoachPreviewViewModel(private val repository: CoachRepository) : ViewModel() {

    private val _state = MutableStateFlow(CoachPreviewUiState())
    val state: StateFlow<CoachPreviewUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.value = CoachPreviewUiState(loading = true)
        viewModelScope.launch {
            _state.value = try {
                val summary = repository.summary()
                CoachPreviewUiState(
                    loading = false,
                    overview = SummaryBuilder.overview(summary),
                    json = SummaryBuilder.toJson(summary),
                    fromDate = SummaryBuilder.firstDay(LocalDate.parse(summary.today)).toString(),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e("CoachPreview", "Could not build the summary", e)
                CoachPreviewUiState(loading = false, failed = true)
            }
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
