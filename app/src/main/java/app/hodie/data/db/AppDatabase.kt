package app.hodie.data.db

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
        // v8: material do projeto (project_links, project_books); saem as tabelas do Gym.
        AutoMigration(from = 7, to = 8, spec = AppDatabase.V7toV8::class),
        // v9: listas (tasks.quantity, url).
        AutoMigration(from = 8, to = 9),
        // v10: anexos (task_attachments).
        AutoMigration(from = 9, to = 10),
    ],
    entities = [
        Capture::class,
        Task::class, Tag::class, TaskTag::class, TaskAttachment::class,
        Habit::class, HabitCheck::class,
        Book::class, BookTag::class,
        Link::class, LinkTag::class,
        ProjectLink::class, ProjectBook::class,
        PairedBrowser::class, Setting::class,
        BlockRule::class, BlockGoal::class, GoalProgress::class, DayPlan::class, PlanTask::class,
    ],
)
abstract class AppDatabase : RoomDatabase() {
    @DeleteColumn(tableName = "books", columnName = "current_page")
    @DeleteTable(tableName = "reading_sessions")
    class V2toV3 : AutoMigrationSpec

    @DeleteTable(tableName = "workout_sets")
    @DeleteTable(tableName = "workouts")
    @DeleteTable(tableName = "routine_exercises")
    @DeleteTable(tableName = "routines")
    @DeleteTable(tableName = "exercises")
    class V7toV8 : AutoMigrationSpec

    abstract fun pairedBrowsers(): PairedBrowserDao
    abstract fun settings(): SettingDao
    abstract fun tasks(): TaskDao
    abstract fun attachments(): AttachmentDao
    abstract fun tags(): TagDao
    abstract fun captures(): CaptureDao
    abstract fun habits(): HabitDao
    abstract fun books(): BookDao
    abstract fun links(): LinkDao
    abstract fun blocks(): BlockDao
    abstract fun material(): MaterialDao

    companion object {
        const val VERSION = 10
        const val FILE_NAME = "hodie.db"

        /** Tabelas que não entram no export JSON (segredos ou metadados internos). */
        val EXPORT_EXCLUDED = setOf(
            "paired_browsers", "android_metadata", "room_master_table", "sqlite_sequence",
        )

        /** [factory]: a do SQLCipher quando o banco está cifrado ([DbSecurity.prepare]); null = SQLite do Android. */
        fun build(context: Context, factory: androidx.sqlite.db.SupportSQLiteOpenHelper.Factory? = null): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, FILE_NAME)
                .apply { if (factory != null) openHelperFactory(factory) }
                .build()
    }
}
