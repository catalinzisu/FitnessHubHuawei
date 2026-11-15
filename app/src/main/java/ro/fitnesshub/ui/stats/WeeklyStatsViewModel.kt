package ro.fitnesshub.ui.stats

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ro.fitnesshub.FitnessHubApp
import ro.fitnesshub.R
import ro.fitnesshub.api.MAX_WEEKLY_GOAL
import ro.fitnesshub.api.WeeklyStatsResponse
import ro.fitnesshub.data.auth.AuthUser
import ro.fitnesshub.data.remote.ApiError
import ro.fitnesshub.data.remote.ApiResult
import ro.fitnesshub.data.remote.FitnessApi
import ro.fitnesshub.sync.ServerSync
import ro.fitnesshub.ui.common.UiMessage
import ro.fitnesshub.ui.common.toMessage
import java.time.ZoneId

/** The "weekly goal" dialog while it is open. */
data class GoalDialogState(
    /** What the user typed; empty means "no goal". */
    val text: String = "",
    @param:StringRes val error: Int? = null,
    /** The goal is on its way to the server. */
    val saving: Boolean = false,
)

data class WeeklyStatsUiState(
    val loading: Boolean = true,
    /** The server's answer; kept on screen while a refresh runs or fails. */
    val stats: WeeklyStatsResponse? = null,
    /** Nobody is signed in, so there is no server data to show. */
    val notSignedIn: Boolean = false,
    /** Loading failed and there is nothing to show (offline, server down…). */
    val error: UiMessage? = null,
    val goalDialog: GoalDialogState? = null,
    /** One-off snackbar text; the screen calls [WeeklyStatsViewModel.messageShown] after showing it. */
    val message: UiMessage? = null,
)

/**
 * Weekly stats calculated by our server (GET /api/stats/weekly): workouts per week against the
 * weekly goal, volume per muscle and personal records. The goal is part of the user's profile on
 * the server (GET + PUT /api/profile). The server only knows synced workouts, so a sync runs first.
 */
class WeeklyStatsViewModel(
    private val api: FitnessApi,
    private val serverSync: ServerSync,
    currentUser: Flow<AuthUser?>,
    /** The phone's time zone: it decides on which day (and week) a workout counts. */
    private val timeZone: String,
) : ViewModel() {

    private val _state = MutableStateFlow(WeeklyStatsUiState())
    val state: StateFlow<WeeklyStatsUiState> = _state.asStateFlow()

    init {
        // Loads now, and again after signing in or out (e.g. "Sign in" here and coming back).
        viewModelScope.launch {
            currentUser.map { it?.uid }.distinctUntilChanged().collect { load() }
        }
    }

    /** First load, the Refresh button and "Try again". */
    fun load() {
        _state.update { it.copy(loading = true, error = null, notSignedIn = false) }
        viewModelScope.launch {
            // Upload workouts finished since the last sync, so they count. If it fails, the
            // stats call below fails the same way and says why.
            serverSync.sync()
            when (val result = api.weeklyStats(WEEKS, timeZone)) {
                is ApiResult.Success -> _state.update { it.copy(loading = false, stats = result.value) }
                is ApiResult.Failure -> _state.update {
                    when {
                        result.error == ApiError.NotSignedIn -> it.copy(loading = false, notSignedIn = true, stats = null)
                        // Old numbers are still on screen: keep them and just say what went wrong.
                        it.stats != null -> it.copy(loading = false, message = result.error.toMessage())
                        else -> it.copy(loading = false, error = result.error.toMessage())
                    }
                }
            }
        }
    }

    fun openGoalDialog() {
        val current = _state.value.stats?.weeklyGoal
        _state.update { it.copy(goalDialog = GoalDialogState(text = current?.toString().orEmpty())) }
    }

    fun onGoalTextChange(text: String) {
        // Digits only, at most two: anything else could never be a valid goal.
        val digits = text.filter { it.isDigit() }.take(2)
        _state.update { it.copy(goalDialog = it.goalDialog?.copy(text = digits, error = null)) }
    }

    fun dismissGoalDialog() {
        if (_state.value.goalDialog?.saving == true) return // let the request finish
        _state.update { it.copy(goalDialog = null) }
    }

    /** Checks the goal, then saves it on the server. An empty field removes the goal. */
    fun saveGoal() {
        val dialog = _state.value.goalDialog ?: return
        if (dialog.saving) return
        val goal: Int? = if (dialog.text.isBlank()) {
            null
        } else {
            val number = dialog.text.toIntOrNull()
            if (number == null || number !in 1..MAX_WEEKLY_GOAL) {
                _state.update { it.copy(goalDialog = dialog.copy(error = R.string.stats_goal_invalid)) }
                return
            }
            number
        }

        _state.update { it.copy(goalDialog = dialog.copy(saving = true, error = null)) }
        viewModelScope.launch {
            // PUT replaces the whole profile, so read it first and change only the goal.
            val saved = when (val profile = api.profile()) {
                is ApiResult.Success -> api.saveProfile(profile.value.copy(weeklyGoal = goal))
                is ApiResult.Failure -> profile
            }
            when (saved) {
                is ApiResult.Success -> {
                    _state.update { it.copy(goalDialog = null, message = UiMessage(R.string.stats_goal_saved)) }
                    load() // "goal met" is worked out by the server, so ask again
                }
                is ApiResult.Failure -> _state.update {
                    it.copy(goalDialog = it.goalDialog?.copy(saving = false), message = saved.error.toMessage())
                }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    companion object {
        /** How many weeks to show, this week included. */
        const val WEEKS = 4

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as FitnessHubApp
                WeeklyStatsViewModel(
                    api = app.container.fitnessApi,
                    serverSync = app.container.serverSync,
                    currentUser = app.container.authRepository.currentUser,
                    timeZone = ZoneId.systemDefault().id,
                )
            }
        }
    }
}
