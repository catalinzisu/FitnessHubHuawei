package ro.fitnesshub.sync

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ro.fitnesshub.api.TemplateResponse
import ro.fitnesshub.data.auth.AuthRepository
import ro.fitnesshub.data.db.ExerciseEntity
import ro.fitnesshub.data.db.GymDao
import ro.fitnesshub.data.db.PendingDeletionEntity.Companion.KIND_TEMPLATE
import ro.fitnesshub.data.db.PendingDeletionEntity.Companion.KIND_WORKOUT
import ro.fitnesshub.data.remote.ApiError
import ro.fitnesshub.data.remote.ApiResult
import ro.fitnesshub.data.remote.FitnessApi
import ro.fitnesshub.util.AppLog

/**
 * Keeps training days and finished workouts the same on this phone and on our server, so the
 * user sees the same data on every device they sign in on. Run by [ServerSyncWorker].
 *
 * The phone stays the main copy (offline-first): every screen reads Room, never the server.
 * A sync pass, in this order:
 *  1. Deletions made here (the pending_deletion table) are sent to the server.
 *  2. Training days changed here (editVersion > syncedVersion) are uploaded.
 *  3. Finished workouts the server doesn't have (serverId = null) are uploaded.
 *  4. The server's training days are downloaded: new / changed / deleted on another device.
 *  5. The server's workouts are downloaded: new / deleted on another device.
 * Pushing before pulling means an edit made here is never overwritten by the older server copy.
 * The first network failure stops the pass; WorkManager runs it again later. Every step can be
 * repeated safely, except creating a training day: if the answer to that POST is lost, the next
 * pass creates it a second time.
 */
class ServerSync(
    private val api: FitnessApi,
    private val dao: GymDao,
    private val auth: AuthRepository,
    context: Context,
) {
    enum class Result {
        /** Everything is up to date. */
        Done,

        /** Nothing to do: nobody is signed in, or this build has no server address. */
        Skipped,

        /** Offline, timeout or server error: try again later. */
        RetryLater,

        /** Retrying won't help (e.g. the server rejects the sign-in); see the log. */
        Failed,
    }

    private val prefs = context.getSharedPreferences("server_sync", Context.MODE_PRIVATE)

    /** Only one pass at a time (the periodic and the one-off worker could start together). */
    private val mutex = Mutex()

    private val _lastResult = MutableStateFlow<Result?>(null)

    /** How the latest pass ended (null before the first one); the offline banner shows it. */
    val lastResult: StateFlow<Result?> = _lastResult.asStateFlow()

    /** One sync pass. Called by [ServerSyncWorker], and by the banner's Retry button. */
    suspend fun sync(): Result = mutex.withLock {
        runPass().also { _lastResult.value = it }
    }

    private suspend fun runPass(): Result {
        if (!api.isConfigured) return Result.Skipped
        val uid = auth.currentUserNow()?.uid ?: return Result.Skipped
        return try {
            forgetOtherAccount(uid)
            pushDeletions()
            pushTemplates()
            pushWorkouts()
            pullTemplates()
            pullWorkouts()
            AppLog.i(TAG, "Server sync done")
            Result.Done
        } catch (e: StopSync) {
            AppLog.i(TAG, "Server sync stopped: ${e.error} -> ${e.result}")
            e.result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.e(TAG, "Server sync failed", e)
            Result.Failed
        }
    }

    /** Server ids are per account: when someone else signs in, the old ones mean nothing. */
    private suspend fun forgetOtherAccount(uid: String) {
        val previous = prefs.getString(KEY_UID, null)
        if (previous == uid) return
        if (previous != null) {
            dao.forgetServerIds()
            AppLog.i(TAG, "Different account: everything on this phone will be uploaded to it")
        }
        prefs.edit { putString(KEY_UID, uid) }
    }

    // ---- 1–3: phone → server ----

    private suspend fun pushDeletions() {
        for (deletion in dao.pendingDeletions()) {
            val result = when (deletion.kind) {
                KIND_TEMPLATE -> api.deleteTemplate(deletion.serverId)
                else -> api.deleteWorkout(deletion.serverId)
            }
            // NotFound: already gone (e.g. deleted on another device too). Done either way.
            if (result is ApiResult.Failure && result.error != ApiError.NotFound) result.orStop()
            dao.removePendingDeletion(deletion.kind, deletion.serverId)
        }
    }

    private suspend fun pushTemplates() {
        for (template in dao.templatesToUpload()) {
            val request = SyncPlan.templateRequest(template, dao.getTemplateExercises(template.id))
            val serverId = template.serverId
            var result = if (serverId == null) api.createTemplate(request) else api.updateTemplate(serverId, request)
            if (result.failedWith<ApiError.NotFound>()) {
                // Deleted on another device but edited here: the edit wins, so it is created again.
                result = api.createTemplate(request)
            }
            if (result.failedWith<ApiError.Invalid>()) {
                AppLog.e(TAG, "Server refused training day #${template.id}: ${(result as ApiResult.Failure).error}")
                continue // the others can still be uploaded
            }
            val saved = result.orStop()
            dao.markTemplateUploaded(template.id, saved.id, saved.updatedAt, template.editVersion)
        }
    }

    private suspend fun pushWorkouts() {
        for (session in dao.sessionsToUpload()) {
            val title = session.templateId?.let { dao.getTemplate(it)?.name }
            val request = SyncPlan.workoutRequest(session, title, dao.setsWithExercise(session.id))
            val result = api.uploadWorkout(request)
            if (result.failedWith<ApiError.Invalid>()) {
                AppLog.e(TAG, "Server refused workout #${session.id}: ${(result as ApiResult.Failure).error}")
                continue
            }
            dao.markSessionUploaded(session.id, result.orStop().id)
        }
    }

    // ---- 4–5: server → phone ----

    private suspend fun pullTemplates() {
        val server = api.templates().orStop()
        val changes = SyncPlan.templateChanges(dao.allTemplates(), server, deletedHere(KIND_TEMPLATE))
        for (remote in changes.add) {
            dao.insertTemplateFromServer(SyncPlan.templateRow(remote), SyncPlan.templateExercises(remote, exerciseIds(remote)))
        }
        for ((localId, remote) in changes.update) {
            dao.updateTemplateFromServer(
                id = localId,
                name = remote.name,
                weekdays = remote.weekdays.joinToString(","),
                serverUpdatedAt = remote.updatedAt,
                exercises = SyncPlan.templateExercises(remote, exerciseIds(remote)),
            )
        }
        changes.delete.forEach { dao.deleteTemplateFromServer(it) }
        logChanges("training days", changes.add.size, changes.update.size, changes.delete.size)
    }

    private suspend fun pullWorkouts() {
        val server = api.workouts().orStop()
        val changes = SyncPlan.workoutChanges(dao.finishedSessions(), server, deletedHere(KIND_WORKOUT))
        val templateIdByName = dao.allTemplates().associate { it.name to it.id }
        for (remote in changes.add) {
            val ids = remote.sets.associate { it.exerciseName to exerciseId(it.exerciseName, it.primaryMuscle) }
            val imported = SyncPlan.importedWorkout(remote, ids, remote.title?.let { templateIdByName[it] })
            dao.insertSessionFromServer(imported.session, imported.exercises, imported.sets)
        }
        changes.delete.forEach { dao.deleteSessionFromServer(it) }
        logChanges("workouts", changes.add.size, 0, changes.delete.size)
    }

    // ---- Helpers ----

    private suspend fun deletedHere(kind: String): Set<Long> =
        dao.pendingDeletions().filter { it.kind == kind }.map { it.serverId }.toSet()

    private suspend fun exerciseIds(remote: TemplateResponse): Map<String, Long> =
        remote.exercises.associate { it.exerciseName to exerciseId(it.exerciseName, it.primaryMuscle) }

    /** The local exercise with this name; one added on another device is created here as a custom exercise. */
    private suspend fun exerciseId(name: String, muscle: String): Long {
        dao.getExerciseByName(name)?.let { return it.id }
        // The server only knows name and muscle; type and equipment are a guess the user can't see wrong.
        val id = dao.insertExercise(
            ExerciseEntity(name = name, type = "compound", primaryMuscle = muscle, equipment = "other", isCustom = true),
        )
        return if (id > 0) id else dao.getExerciseByName(name)!!.id
    }

    private fun logChanges(what: String, added: Int, updated: Int, deleted: Int) {
        if (added + updated + deleted > 0) AppLog.i(TAG, "From server, $what: $added new, $updated changed, $deleted deleted")
    }

    /** Ends the pass early; [result] tells the worker whether to try again. */
    private class StopSync(val error: ApiError, val result: Result) : Exception()

    /** The value, or stop the pass with the right [Result] for this error. */
    private fun <T> ApiResult<T>.orStop(): T = when (this) {
        is ApiResult.Success -> value
        is ApiResult.Failure -> throw StopSync(
            error,
            when (error) {
                ApiError.Offline, ApiError.Timeout, is ApiError.Server -> Result.RetryLater
                ApiError.NotConfigured, ApiError.NotSignedIn -> Result.Skipped
                else -> Result.Failed
            },
        )
    }

    private inline fun <reified E : ApiError> ApiResult<*>.failedWith(): Boolean =
        this is ApiResult.Failure && error is E

    companion object {
        private const val TAG = "ServerSync"
        private const val KEY_UID = "uid"
    }
}
