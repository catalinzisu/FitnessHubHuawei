package ro.fitnesshub.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ro.fitnesshub.api.TemplateExerciseDto
import ro.fitnesshub.api.TemplateResponse
import ro.fitnesshub.api.WorkoutResponse
import ro.fitnesshub.api.WorkoutSetDto
import ro.fitnesshub.data.db.SetWithExercise
import ro.fitnesshub.data.db.TemplateExerciseEntity
import ro.fitnesshub.data.db.TemplateExerciseRow
import ro.fitnesshub.data.db.WorkoutSessionEntity
import ro.fitnesshub.data.db.WorkoutTemplateEntity

class SyncPlanTest {

    // ---- Training days ----

    private fun local(id: Long, serverId: Long?, serverUpdatedAt: Long? = 100, edits: Int = 0, synced: Int = 0) =
        WorkoutTemplateEntity(
            id = id,
            name = "Day $id",
            weekdays = "MONDAY",
            serverId = serverId,
            serverUpdatedAt = serverUpdatedAt,
            editVersion = edits,
            syncedVersion = synced,
        )

    private fun remote(id: Long, updatedAt: Long = 100) =
        TemplateResponse(id = id, name = "Server $id", weekdays = listOf("FRIDAY"), exercises = emptyList(), updatedAt = updatedAt)

    @Test
    fun templates_newOnServer_isAdded() {
        val changes = SyncPlan.templateChanges(local = emptyList(), server = listOf(remote(7)), deletedHere = emptySet())
        assertEquals(listOf(7L), changes.add.map { it.id })
        assertTrue(changes.update.isEmpty() && changes.delete.isEmpty())
    }

    @Test
    fun templates_deletedHereButNotYetOnServer_isNotAddedBack() {
        val changes = SyncPlan.templateChanges(local = emptyList(), server = listOf(remote(7)), deletedHere = setOf(7L))
        assertTrue(changes.add.isEmpty())
    }

    @Test
    fun templates_changedOnServer_isUpdated() {
        val changes = SyncPlan.templateChanges(
            local = listOf(local(id = 1, serverId = 7, serverUpdatedAt = 100)),
            server = listOf(remote(7, updatedAt = 200)),
            deletedHere = emptySet(),
        )
        assertEquals(listOf(1L to 7L), changes.update.map { (localId, r) -> localId to r.id })
    }

    @Test
    fun templates_unchangedOnServer_isLeftAlone() {
        val changes = SyncPlan.templateChanges(
            local = listOf(local(id = 1, serverId = 7, serverUpdatedAt = 100)),
            server = listOf(remote(7, updatedAt = 100)),
            deletedHere = emptySet(),
        )
        assertEquals(SyncPlan.TemplateChanges(emptyList(), emptyList(), emptyList()), changes)
    }

    @Test
    fun templates_editedHere_isNeverOverwrittenOrDeleted() {
        val editedHere = listOf(
            local(id = 1, serverId = 7, edits = 3, synced = 2), // changed on both sides
            local(id = 2, serverId = 8, edits = 1, synced = 0), // deleted there, changed here
        )
        val changes = SyncPlan.templateChanges(editedHere, server = listOf(remote(7, updatedAt = 999)), deletedHere = emptySet())
        assertTrue(changes.update.isEmpty())
        assertTrue(changes.delete.isEmpty())
    }

    @Test
    fun templates_goneFromServer_isDeletedHere_butNotOneNeverUploaded() {
        val changes = SyncPlan.templateChanges(
            local = listOf(local(id = 1, serverId = 7), local(id = 2, serverId = null, edits = 1)),
            server = emptyList(),
            deletedHere = emptySet(),
        )
        assertEquals(listOf(1L), changes.delete)
    }

    @Test
    fun templateRequest_splitsWeekdays_andNamesExercises() {
        val row = TemplateExerciseRow(
            item = TemplateExerciseEntity(1, 5, 0, targetSets = 3, targetRepsMin = 6, targetRepsMax = 10, restSeconds = 90),
            exerciseName = "Bench Press",
            primaryMuscle = "chest",
        )
        val request = SyncPlan.templateRequest(local(1, null).copy(weekdays = "MONDAY,THURSDAY"), listOf(row))
        assertEquals(listOf("MONDAY", "THURSDAY"), request.weekdays)
        assertEquals(TemplateExerciseDto("Bench Press", "chest", 3, 6, 10, 90), request.exercises.single())
    }

    @Test
    fun templateRow_fromServer_countsAsSynced() {
        val row = SyncPlan.templateRow(remote(7, updatedAt = 300).copy(weekdays = listOf("MONDAY", "FRIDAY")))
        assertEquals("MONDAY,FRIDAY", row.weekdays)
        assertEquals(7L, row.serverId)
        assertEquals(300L, row.serverUpdatedAt)
        assertTrue(!row.needsUpload)
    }

    @Test
    fun templateExercises_keepOrder_andDropRepeats() {
        val exercise = { name: String -> TemplateExerciseDto(name, "chest", 3, 8, 12, 120) }
        val server = remote(7).copy(exercises = listOf(exercise("B"), exercise("A"), exercise("B")))
        val rows = SyncPlan.templateExercises(server, mapOf("A" to 1L, "B" to 2L))
        assertEquals(listOf(2L, 1L), rows.map { it.exerciseId })
    }

    // ---- Workouts ----

    private fun session(id: Long, syncId: Long, serverId: Long?) =
        WorkoutSessionEntity(id = id, templateId = null, startedAt = 1_000, endedAt = 2_000, serverId = serverId, syncId = syncId)

    private fun serverWorkout(id: Long, clientId: Long, sets: List<WorkoutSetDto> = emptyList()) =
        WorkoutResponse(id = id, clientId = clientId, title = "Push", startedAt = 1_000, endedAt = 2_000, sets = sets)

    @Test
    fun workouts_matchedBySyncId_notById() {
        // Local workout #1 is server workout 50 (same syncId); server workout 51 came from another phone.
        val changes = SyncPlan.workoutChanges(
            local = listOf(session(id = 1, syncId = 111, serverId = null)),
            server = listOf(serverWorkout(50, clientId = 111), serverWorkout(51, clientId = 1)),
            deletedHere = emptySet(),
        )
        assertEquals(listOf(51L), changes.add.map { it.id })
        assertTrue(changes.delete.isEmpty())
    }

    @Test
    fun workouts_goneFromServer_isDeletedHere_deletedHereIsNotAddedBack() {
        val changes = SyncPlan.workoutChanges(
            local = listOf(session(id = 1, syncId = 111, serverId = 50), session(id = 2, syncId = 222, serverId = null)),
            server = listOf(serverWorkout(60, clientId = 333)),
            deletedHere = setOf(60L),
        )
        assertEquals(listOf(1L), changes.delete)
        assertTrue(changes.add.isEmpty())
    }

    @Test
    fun workoutRequest_usesSyncIdAsClientId() {
        val local = session(id = 1, syncId = 987_654_321, serverId = null).copy(avgHr = 130, maxHr = 170, kcal = 300.0)
        val set = SetWithExercise("Squat", "quads", setNumber = 1, weightKg = 100.0, reps = 5, rpe = 8.0, isWarmup = false)
        val request = SyncPlan.workoutRequest(local, "Legs", listOf(set))
        assertEquals(987_654_321L, request.clientId)
        assertEquals("Legs", request.title)
        assertEquals(130, request.avgHr)
        assertEquals(WorkoutSetDto("Squat", "quads", 1, 100.0, 5, 8.0, false), request.sets.single())
    }

    @Test
    fun importedWorkout_keepsServerIds_andGroupsSetsByExercise() {
        val sets = listOf(
            WorkoutSetDto("Squat", "quads", 1, 60.0, 8, isWarmup = true),
            WorkoutSetDto("Squat", "quads", 2, 100.0, 5),
            WorkoutSetDto("Leg Curl", "hamstrings", 1, 40.0, 12),
        )
        val imported = SyncPlan.importedWorkout(serverWorkout(50, clientId = 111, sets), mapOf("Squat" to 3L, "Leg Curl" to 9L), templateId = 4)
        assertEquals(50L, imported.session.serverId)
        assertEquals(111L, imported.session.syncId)
        assertEquals(4L, imported.session.templateId)
        assertEquals(listOf(3L to 0, 9L to 1), imported.exercises.map { it.exerciseId to it.position })
        assertEquals(1, imported.exercises.first().targetSets) // warm-ups don't count
        assertEquals(listOf(3L, 3L, 9L), imported.sets.map { it.exerciseId })
    }
}
