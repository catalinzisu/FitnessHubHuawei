package ro.fitnesshub.sync

import ro.fitnesshub.api.TemplateExerciseDto
import ro.fitnesshub.api.TemplateRequest
import ro.fitnesshub.api.TemplateResponse
import ro.fitnesshub.api.WorkoutRequest
import ro.fitnesshub.api.WorkoutResponse
import ro.fitnesshub.api.WorkoutSetDto
import ro.fitnesshub.data.GymRepository
import ro.fitnesshub.data.db.SessionExerciseEntity
import ro.fitnesshub.data.db.SetEntryEntity
import ro.fitnesshub.data.db.SetWithExercise
import ro.fitnesshub.data.db.TemplateExerciseEntity
import ro.fitnesshub.data.db.TemplateExerciseRow
import ro.fitnesshub.data.db.WorkoutSessionEntity
import ro.fitnesshub.data.db.WorkoutTemplateEntity

/**
 * The decisions of [ServerSync], as pure functions: Room rows ↔ the server's JSON, and "what changed
 * on the server?". No database or network here, so all of it is unit-tested (SyncPlanTest).
 */
object SyncPlan {

    // ---- Phone → server ----

    fun templateRequest(template: WorkoutTemplateEntity, exercises: List<TemplateExerciseRow>) = TemplateRequest(
        name = template.name,
        weekdays = template.weekdays.split(',').filter { it.isNotBlank() },
        exercises = exercises.map {
            TemplateExerciseDto(
                exerciseName = it.exerciseName,
                primaryMuscle = it.primaryMuscle,
                targetSets = it.item.targetSets,
                repsMin = it.item.targetRepsMin,
                repsMax = it.item.targetRepsMax,
                restSeconds = it.item.restSeconds,
            )
        },
    )

    /** [title] is the training day's name, if the workout was started from one. */
    fun workoutRequest(session: WorkoutSessionEntity, title: String?, sets: List<SetWithExercise>) = WorkoutRequest(
        clientId = session.syncId,
        title = title,
        startedAt = session.startedAt,
        endedAt = session.endedAt ?: session.startedAt,
        avgHr = session.avgHr?.toInt(),
        maxHr = session.maxHr?.toInt(),
        kcal = session.kcal,
        sets = sets.map {
            WorkoutSetDto(
                exerciseName = it.exerciseName,
                primaryMuscle = it.primaryMuscle,
                setNumber = it.setNumber,
                weightKg = it.weightKg,
                reps = it.reps,
                rpe = it.rpe,
                isWarmup = it.isWarmup,
            )
        },
    )

    // ---- Server → phone: what to change here ----

    /** [update] pairs a local template id with the server's newer version of it. */
    data class TemplateChanges(
        val add: List<TemplateResponse>,
        val update: List<Pair<Long, TemplateResponse>>,
        val delete: List<Long>,
    )

    /**
     * Compares the templates on this phone with the server's list (matched by server id).
     *  - On the server only → made on another device: add it here.
     *  - Newer `updatedAt` on the server → edited on another device: take it, unless edited here too
     *    (then this phone's edit is uploaded and wins).
     *  - Gone from the server → deleted on another device: delete it here, unless edited here.
     * [deletedHere] = server ids deleted on this phone but not on the server yet; they aren't added back.
     */
    fun templateChanges(
        local: List<WorkoutTemplateEntity>,
        server: List<TemplateResponse>,
        deletedHere: Set<Long>,
    ): TemplateChanges {
        val localByServerId = local.filter { it.serverId != null }.associateBy { it.serverId }
        val serverIds = server.map { it.id }.toSet()
        return TemplateChanges(
            add = server.filter { it.id !in localByServerId && it.id !in deletedHere },
            update = server.mapNotNull { remote ->
                val mine = localByServerId[remote.id] ?: return@mapNotNull null
                if (!mine.needsUpload && mine.serverUpdatedAt != remote.updatedAt) mine.id to remote else null
            },
            delete = local.filter { it.serverId != null && it.serverId !in serverIds && !it.needsUpload }.map { it.id },
        )
    }

    data class WorkoutChanges(val add: List<WorkoutResponse>, val delete: List<Long>)

    /**
     * Compares this phone's finished workouts with the server's. A workout is the same one on every
     * device when the server's `clientId` equals our `syncId`. Workouts aren't edited after they end,
     * so they are only added (logged on another device) or deleted (deleted on another device).
     */
    fun workoutChanges(
        local: List<WorkoutSessionEntity>,
        server: List<WorkoutResponse>,
        deletedHere: Set<Long>,
    ): WorkoutChanges {
        val localSyncIds = local.map { it.syncId }.toSet()
        val serverIds = server.map { it.id }.toSet()
        return WorkoutChanges(
            add = server.filter { it.clientId !in localSyncIds && it.id !in deletedHere },
            delete = local.filter { it.serverId != null && it.serverId !in serverIds }.map { it.id },
        )
    }

    // ---- Server → phone: building the Room rows ----

    /** The new template's own row; the server's version counts as already synced. */
    fun templateRow(remote: TemplateResponse) = WorkoutTemplateEntity(
        name = remote.name,
        weekdays = remote.weekdays.joinToString(","),
        serverId = remote.id,
        serverUpdatedAt = remote.updatedAt,
        editVersion = 0,
        syncedVersion = 0,
    )

    /**
     * The server names exercises; Room needs their ids. [exerciseIds] maps every name in [remote] to a
     * local exercise id. An exercise listed twice is kept once (it is the table's primary key).
     */
    fun templateExercises(remote: TemplateResponse, exerciseIds: Map<String, Long>): List<TemplateExerciseEntity> =
        remote.exercises
            .map {
                TemplateExerciseEntity(
                    templateId = 0, // set by the DAO
                    exerciseId = exerciseIds.getValue(it.exerciseName),
                    position = 0, // set by the DAO, in list order
                    targetSets = it.targetSets,
                    targetRepsMin = it.repsMin,
                    targetRepsMax = it.repsMax,
                    restSeconds = it.restSeconds,
                )
            }
            .distinctBy { it.exerciseId }

    data class ImportedWorkout(
        val session: WorkoutSessionEntity,
        val exercises: List<SessionExerciseEntity>,
        val sets: List<SetEntryEntity>,
    )

    /** A workout logged on another device, as rows for this phone. [templateId] = local training day with its title. */
    fun importedWorkout(remote: WorkoutResponse, exerciseIds: Map<String, Long>, templateId: Long?): ImportedWorkout {
        val session = WorkoutSessionEntity(
            templateId = templateId,
            startedAt = remote.startedAt,
            endedAt = remote.endedAt,
            avgHr = remote.avgHr?.toLong(),
            maxHr = remote.maxHr?.toLong(),
            kcal = remote.kcal,
            serverId = remote.id,
            syncId = remote.clientId,
        )
        // groupBy keeps the order in which the exercises were first done.
        val setsByExercise = remote.sets.groupBy { exerciseIds.getValue(it.exerciseName) }
        val exercises = setsByExercise.entries.mapIndexed { index, (exerciseId, sets) ->
            SessionExerciseEntity(
                sessionId = 0, // set by the DAO
                exerciseId = exerciseId,
                position = index,
                targetSets = sets.count { !it.isWarmup }.coerceAtLeast(1),
                targetRepsMin = GymRepository.DEFAULT_REPS_MIN,
                targetRepsMax = GymRepository.DEFAULT_REPS_MAX,
                restSeconds = GymRepository.DEFAULT_REST_SECONDS,
            )
        }
        val sets = remote.sets.map {
            SetEntryEntity(
                sessionId = 0, // set by the DAO
                exerciseId = exerciseIds.getValue(it.exerciseName),
                setNumber = it.setNumber,
                reps = it.reps,
                weightKg = it.weightKg,
                rpe = it.rpe,
                isWarmup = it.isWarmup,
                completedAt = remote.endedAt, // the server doesn't keep the time of each set
            )
        }
        return ImportedWorkout(session, exercises, sets)
    }
}
