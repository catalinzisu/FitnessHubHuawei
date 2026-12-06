package ro.fitnesshub

import android.app.Application
import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import ro.fitnesshub.data.GymRepository
import ro.fitnesshub.data.HealthRepository
import ro.fitnesshub.data.NetworkMonitor
import ro.fitnesshub.data.coach.CoachConsent
import ro.fitnesshub.data.coach.CoachRepository
import ro.fitnesshub.data.coach.FirebaseCoachAi
import ro.fitnesshub.data.demo.DemoWorkoutSeeder
import ro.fitnesshub.data.auth.AuthRepository
import ro.fitnesshub.data.auth.SignInChoice
import ro.fitnesshub.data.remote.FitnessApi
import ro.fitnesshub.data.db.AppDatabase
import ro.fitnesshub.data.health.HealthConnectSource
import ro.fitnesshub.data.health.SeedDataWriter
import ro.fitnesshub.data.huawei.HuaweiImporter
import ro.fitnesshub.sync.HealthSync
import ro.fitnesshub.sync.ServerSync
import ro.fitnesshub.sync.ServerSyncWorker
import ro.fitnesshub.sync.SyncWorker
import ro.fitnesshub.util.AppLog
import ro.fitnesshub.util.Haptics

class FitnessHubApp : Application() {
    lateinit var container: AppContainer
        private set

    /** Lives as long as the process; for one-off startup work. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        AppLog.i(
            "Startup",
            if (container.firebaseConfigured) {
                "Firebase configured (project ${FirebaseApp.getInstance().options.projectId})"
            } else {
                "Firebase not configured: app/google-services.json is missing, sign-in is off"
            },
        )
        SyncWorker.schedule(this)
        ServerSyncWorker.schedulePeriodic(this)
        appScope.launch {
            // Sync with the server when the app starts signed in, and right after every sign-in.
            container.authRepository.currentUser
                .map { it?.uid }
                .distinctUntilChanged()
                .filterNotNull()
                .collect { ServerSyncWorker.syncSoon(this@FitnessHubApp) }
        }
        appScope.launch {
            try {
                container.gymRepository.ensureExerciseLibrary()
            } catch (e: Exception) {
                AppLog.e("Startup", "Could not load the exercise library", e)
            }
        }
    }
}

/** Manual dependency container. Small enough that Hilt isn't needed yet. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.create(appContext) }
    val healthConnect: HealthConnectSource by lazy { HealthConnectSource(appContext) }
    val healthRepository: HealthRepository by lazy {
        HealthRepository(healthConnect, database.dailySummaryDao())
    }
    val gymRepository: GymRepository by lazy {
        GymRepository(database.gymDao(), appContext, healthConnect, onLocalChange = { ServerSyncWorker.syncSoon(appContext) })
    }
    val healthSync: HealthSync by lazy { HealthSync(healthRepository, gymRepository, appContext) }
    val seedDataWriter: SeedDataWriter by lazy { SeedDataWriter(appContext) }
    val demoWorkoutSeeder: DemoWorkoutSeeder by lazy { DemoWorkoutSeeder(database.gymDao()) }
    val huaweiImporter: HuaweiImporter by lazy { HuaweiImporter(appContext, healthRepository, database.stressDao()) }
    val haptics: Haptics by lazy { Haptics(appContext) }

    /**
     * True when the build included app/google-services.json. Firebase then starts by itself
     * before onCreate; without it, any Firebase call would crash, so callers check this first.
     */
    val firebaseConfigured: Boolean = FirebaseApp.getApps(appContext).isNotEmpty()

    val authRepository: AuthRepository by lazy {
        AuthRepository(if (firebaseConfigured) FirebaseAuth.getInstance() else null)
    }
    val signInChoice: SignInChoice by lazy { SignInChoice(appContext) }

    /** Our Ktor server; the address comes from local.properties through BuildConfig. */
    val fitnessApi: FitnessApi by lazy { FitnessApi(BuildConfig.SERVER_URL, authRepository) }

    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(appContext) }

    val coachRepository: CoachRepository by lazy {
        CoachRepository(
            database.gymDao(),
            database.dailySummaryDao(),
            database.stressDao(),
            fitnessApi,
            // Gemini through Firebase when our server can't be reached (only with Firebase in the build).
            fallbackAi = if (firebaseConfigured) FirebaseCoachAi() else null,
        )
    }
    val coachConsent: CoachConsent by lazy { CoachConsent(appContext) }

    /** Training days and workouts ↔ the server; run by ServerSyncWorker. */
    val serverSync: ServerSync by lazy { ServerSync(fitnessApi, database.gymDao(), authRepository, appContext) }

    /** Decides the first screen when the app starts (see SignInChoice.startsAtSignIn). */
    fun startsAtSignIn(): Boolean = SignInChoice.startsAtSignIn(
        configured = authRepository.isConfigured,
        signedIn = authRepository.currentUserNow() != null,
        continuedWithoutAccount = signInChoice.continuedWithoutAccount,
    )
}
