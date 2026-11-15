package ro.fitnesshub.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

@Database(
    entities = [
        DailySummaryEntity::class,
        ExerciseEntity::class,
        WorkoutTemplateEntity::class,
        TemplateExerciseEntity::class,
        WorkoutSessionEntity::class,
        SessionExerciseEntity::class,
        SetEntryEntity::class,
        PendingDeletionEntity::class,
        StressDayEntity::class,
    ],
    version = 5,
    exportSchema = true,
    autoMigrations = [
        // 2 → 3: server sync columns and the pending_deletion table.
        AutoMigration(from = 2, to = 3, spec = AppDatabase.Migration2To3::class),
        // 3 → 4: the stress_day table (stress from a HUAWEI Health export).
        AutoMigration(from = 3, to = 4),
        // 4 → 5: workout_session.isDemo (demo workouts are never uploaded).
        AutoMigration(from = 4, to = 5),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dailySummaryDao(): DailySummaryDao
    abstract fun gymDao(): GymDao
    abstract fun stressDao(): StressDao

    /**
     * Room writes the ALTER TABLE statements itself (from schemas/2.json and 3.json). This only
     * gives the workouts that already exist a random positive syncId, like new ones get.
     */
    class Migration2To3 : AutoMigrationSpec {
        override fun onPostMigrate(connection: SQLiteConnection) {
            // random() is any 64-bit number; the mask makes it 0..MAX-1, so +1 is always positive.
            connection.execSQL("UPDATE workout_session SET syncId = (random() & 9223372036854775806) + 1")
        }
    }

    companion object {
        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "fitness_hub.db")
                // Version 1 only ever existed on dev builds, so it may be wiped.
                // From version 2 on, gym history is real data: every schema change needs a
                // migration (an @AutoMigration in @Database, or a Migration object here).
                // A missing migration makes Room crash on purpose instead of deleting data.
                .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1)
                .build()
    }
}
