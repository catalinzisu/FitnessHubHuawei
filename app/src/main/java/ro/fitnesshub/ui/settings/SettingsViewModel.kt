package ro.fitnesshub.ui.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ro.fitnesshub.FitnessHubApp
import ro.fitnesshub.R
import ro.fitnesshub.data.HealthRepository
import ro.fitnesshub.data.auth.AuthRepository
import ro.fitnesshub.data.auth.SignInChoice
import ro.fitnesshub.data.coach.CoachConsent
import ro.fitnesshub.data.demo.DemoWorkoutSeeder
import ro.fitnesshub.data.health.HealthConnectSource
import ro.fitnesshub.data.health.HealthPermissions
import ro.fitnesshub.data.health.SeedDataWriter
import ro.fitnesshub.data.huawei.HuaweiImportState
import ro.fitnesshub.data.huawei.HuaweiImporter
import ro.fitnesshub.data.remote.ApiError
import ro.fitnesshub.data.remote.ApiResult
import ro.fitnesshub.data.remote.FitnessApi
import ro.fitnesshub.sync.HealthSync
import ro.fitnesshub.ui.common.UiMessage
import ro.fitnesshub.ui.common.toMessage
import ro.fitnesshub.util.AppLog

/** The account row: sign-in missing from the build, signed out, or signed in. */
sealed interface AccountState {
    data object NotConfigured : AccountState
    data object SignedOut : AccountState
    data class SignedIn(val email: String?) : AccountState
}

/** State of an optional Health Connect permission. */
enum class OptionalAccess { Unknown, Unsupported, Off, On }

data class SettingsUiState(
    val working: Boolean = false,
    val message: UiMessage? = null,
    val backgroundSync: OptionalAccess = OptionalAccess.Unknown,
    /** Reading data older than 30 days. */
    val pastData: OptionalAccess = OptionalAccess.Unknown,
    val workoutExport: OptionalAccess = OptionalAccess.Unknown,
    val account: AccountState = AccountState.SignedOut,
    /** AI coach explanations turned on (opt-in). */
    val coachAi: Boolean = false,
    /** Progress or result of the HUAWEI Health import. */
    val huaweiImport: HuaweiImportState = HuaweiImportState.Idle,
    /** One-shot event: just signed out; the app goes back to the sign-in screen. */
    val signedOut: Boolean = false,
)

class SettingsViewModel(
    private val seedDataWriter: SeedDataWriter,
    private val repository: HealthRepository,
    private val healthConnect: HealthConnectSource,
    private val auth: AuthRepository,
    private val signInChoice: SignInChoice,
    private val api: FitnessApi,
    private val coachConsent: CoachConsent,
    private val huaweiImporter: HuaweiImporter,
    private val demoWorkouts: DemoWorkoutSeeder,
    private val healthSync: HealthSync,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        // Follows sign-in and sign-out as they happen, wherever they happen.
        viewModelScope.launch {
            auth.currentUser.collect { user ->
                val account = when {
                    !auth.isConfigured -> AccountState.NotConfigured
                    user == null -> AccountState.SignedOut
                    else -> AccountState.SignedIn(user.email)
                }
                _state.update { it.copy(account = account) }
            }
        }
        viewModelScope.launch {
            huaweiImporter.state.collect { import -> _state.update { it.copy(huaweiImport = import) } }
        }
        // The same switch as the Coach tab's opt-in card.
        viewModelScope.launch {
            coachConsent.enabled.collect { enabled -> _state.update { it.copy(coachAi = enabled) } }
        }
    }

    fun setCoachAi(enabled: Boolean) = coachConsent.setEnabled(enabled)

    /** What tapping "Import HUAWEI Health export" has to do first. */
    enum class ImportStart { PickFolder, AskPermissions, NoHealthConnect }

    suspend fun importStart(): ImportStart = when {
        !healthConnect.isAvailable() -> ImportStart.NoHealthConnect
        huaweiImporter.hasPermissions() -> ImportStart.PickFolder
        else -> ImportStart.AskPermissions
    }

    /** The user picked the export folder: the import runs on its own, the row shows its progress. */
    fun importFrom(folder: Uri) = huaweiImporter.start(folder)

    fun importNotPossible(start: ImportStart) = _state.update {
        it.copy(
            message = UiMessage(
                if (start == ImportStart.NoHealthConnect) R.string.import_no_health_connect else R.string.import_permissions_denied,
            ),
        )
    }

    fun signOut() {
        auth.signOut()
        signInChoice.continuedWithoutAccount = false // offer sign-in again on the next start
        _state.update { it.copy(signedOut = true) }
    }

    fun signedOutHandled() = _state.update { it.copy(signedOut = false) }

    /** Re-reads the optional permissions; called on every resume. */
    fun refresh() {
        viewModelScope.launch {
            val (background, export) = try {
                if (!healthConnect.isAvailable()) {
                    _state.update { it.copy(pastData = OptionalAccess.Unsupported) }
                    OptionalAccess.Unsupported to OptionalAccess.Unsupported
                } else {
                    val granted = healthConnect.grantedPermissions()
                    val background = when {
                        !healthConnect.backgroundReadSupported() -> OptionalAccess.Unsupported
                        HealthPermissions.BACKGROUND in granted -> OptionalAccess.On
                        else -> OptionalAccess.Off
                    }
                    val export = if (HealthPermissions.WRITE_WORKOUTS in granted) OptionalAccess.On else OptionalAccess.Off
                    val pastData = when {
                        !healthConnect.historyReadSupported() -> OptionalAccess.Unsupported
                        HealthPermissions.HISTORY in granted -> OptionalAccess.On
                        else -> OptionalAccess.Off
                    }
                    _state.update { it.copy(pastData = pastData) }
                    background to export
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "Could not read permissions", e)
                OptionalAccess.Unknown to OptionalAccess.Unknown
            }
            _state.update { it.copy(backgroundSync = background, workoutExport = export) }
        }
    }

    /** Reads the last 8 weeks from Health Connect again and says how many days had watch data. */
    fun reloadHistory() = runTool {
        val (withData, total) = healthSync.reloadHistory()
        UiMessage(R.string.history_reloaded, listOf(withData, total))
    }

    fun seedTestData() = runTool {
        if (!seedDataWriter.hasWritePermissions()) {
            UiMessage(R.string.seed_missing_permission)
        } else {
            val count = seedDataWriter.seed()
            repository.syncDay()
            UiMessage(R.string.seed_done, listOf(count))
        }
    }

    /** Debug: 10 weeks of workouts with a bench plateau, for trying the coach. Never uploaded. */
    fun seedDemoWorkouts() = runTool { UiMessage(R.string.demo_done, listOf(demoWorkouts.seed())) }

    fun clearDemoWorkouts() = runTool { UiMessage(R.string.demo_cleared, listOf(demoWorkouts.clear())) }

    fun clearTestData() = runTool {
        if (!seedDataWriter.hasWritePermissions()) {
            UiMessage(R.string.seed_missing_permission)
        } else {
            seedDataWriter.clear()
            repository.syncDay()
            UiMessage(R.string.seed_cleared)
        }
    }

    /**
     * Checks the whole chain: is the server up (GET /health), and does it accept this user's
     * Firebase token (GET /api/profile)? The answer is shown as a message.
     */
    fun testServer() = runTool {
        when (val health = api.health()) {
            is ApiResult.Failure -> health.error.toMessage()
            is ApiResult.Success -> when (val profile = api.profile()) {
                is ApiResult.Success -> UiMessage(R.string.server_check_ok, listOf(health.value.version))
                is ApiResult.Failure ->
                    if (profile.error == ApiError.NotSignedIn) {
                        UiMessage(R.string.server_check_up_signed_out, listOf(health.value.version))
                    } else {
                        profile.error.toMessage()
                    }
            }
        }
    }

    fun messageShown() = _state.update { it.copy(message = null) }

    private fun runTool(block: suspend () -> UiMessage) {
        if (_state.value.working) return
        viewModelScope.launch {
            _state.update { it.copy(working = true, message = null) }
            val message = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e(TAG, "Test data tool failed", e)
                UiMessage(R.string.seed_failed)
            }
            _state.update { it.copy(working = false, message = message) }
        }
    }

    companion object {
        private const val TAG = "Settings"

        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as FitnessHubApp
                SettingsViewModel(
                    app.container.seedDataWriter,
                    app.container.healthRepository,
                    app.container.healthConnect,
                    app.container.authRepository,
                    app.container.signInChoice,
                    app.container.fitnessApi,
                    app.container.coachConsent,
                    app.container.huaweiImporter,
                    app.container.demoWorkoutSeeder,
                    app.container.healthSync,
                )
            }
        }
    }
}
