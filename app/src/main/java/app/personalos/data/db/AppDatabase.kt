package app.personalos.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.DeleteColumn
import androidx.room.DeleteTable
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec

@Database(
    version = AppDatabase.VERSION,
    exportSchema = true,
    autoMigrations = [
        // v2: subtitle, format, published_year, cover_file em books; image_url em links; book_tags.
        AutoMigration(from = 1, to = 2),
        // v3: remind em tasks; sai o acompanhamento de leitura (current_page, reading_sessions).
        AutoMigration(from = 2, to = 3, spec = AppDatabase.V2toV3::class),
        // v4: hidden em habits (hábitos ocultos).
        AutoMigration(from = 3, to = 4),
        // v5: blocos do dia (block_rules, block_goals, goal_progress).
        AutoMigration(from = 4, to = 5),
        // v6: planejar o dia (day_plans, plan_tasks).
        AutoMigration(from = 5, to = 6),
        // v7: projetos (tasks.kind, client, later)
        AutoMigration(from = 6, to = 7),
    ],
    entities = [
        Capture::class,
        Task::class, Tag::class, TaskTag::class,
        Habit::class, HabitCheck::class,
        Book::class, BookTag::class,
        Link::class, LinkTag::class,
        Exercise::class, Routine::class, RoutineExercise::class, Workout::class, WorkoutSet::class,
        PairedBrowser::class, Setting::class,
        BlockRule::class, BlockGoal::class, GoalProgress::class, DayPlan::class, PlanTask::class,
    ],
)
abstract class AppDatabase : RoomDatabase() {
    @DeleteColumn(tableName = "books", columnName = "current_page")
    @DeleteTable(tableName = "reading_sessions")
    class V2toV3 : AutoMigrationSpec

    abstract fun pairedBrowsers(): PairedBrowserDao
    abstract fun settings(): SettingDao
    abstract fun tasks(): TaskDao
    abstract fun tags(): TagDao
    abstract fun captures(): CaptureDao
    abstract fun habits(): HabitDao
    abstract fun books(): BookDao
    abstract fun links(): LinkDao
    abstract fun blocks(): BlockDao

    companion object {
        const val VERSION = 7
        const val FILE_NAME = "personal-os.db"

        /** Tabelas que não entram no export JSON (segredos ou metadados internos). */
        val EXPORT_EXCLUDED = setOf(
            "paired_browsers", "android_metadata", "room_master_table", "sqlite_sequence",
        )

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, FILE_NAME)
                .build()
    }
}
