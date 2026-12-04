package app.personalos.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

// Convenções (ver MODELO-DE-DADOS.md):
// - *_at  = instante em epoch ms (UTC)
// - *_date = dia local "AAAA-MM-DD"
// - enums em TEXT; valores nas constantes de cada companion
// - source/source_id = origem de dados importados, únicos juntos

// ---------- Inbox ----------

@Entity(tableName = "captures")
data class Capture(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "raw_text") val rawText: String,
    val module: String,
    @ColumnInfo(name = "target_id") val targetId: Long,
    val origin: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
) {
    companion object {
        const val MODULE_TASK = "task"
        const val MODULE_BOOK = "book"
        const val MODULE_HABIT = "habit"
        const val MODULE_LINK = "link"
        const val ORIGIN_APP = "app"
        const val ORIGIN_WEB = "web"
        const val ORIGIN_SHARE = "share"
    }
}

// ---------- Tasks ----------

@Entity(
    tableName = "tasks",
    foreignKeys = [ForeignKey(
        entity = Task::class, parentColumns = ["id"], childColumns = ["parent_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [
        Index("parent_id"),
        Index("due_date"),
        Index(value = ["source", "source_id"], unique = true),
    ],
)
data class Task(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "parent_id") val parentId: Long? = null,
    val title: String,
    val notes: String? = null,
    @ColumnInfo(name = "due_date") val dueDate: String? = null,
    @ColumnInfo(name = "due_time") val dueTime: String? = null,
    val priority: Int = 0,
    val recurrence: String? = null,
    @ColumnInfo(name = "completed_at") val completedAt: Long? = null,
    val position: Int = 0,
    /** Avisar no dia: notificação em due_time, ou no horário padrão (settings.reminder_time). */
    @ColumnInfo(defaultValue = "0") val remind: Boolean = false,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    val source: String? = null,
    @ColumnInfo(name = "source_id") val sourceId: String? = null,
    /** v7. null = tarefa · "project" (tem fim, mostra progresso) · "area" (contínua, sem %). Só sem parent_id. */
    val kind: String? = null,
    /** v7. Cliente do projeto (agrupa na lista: contexto › cliente › projeto). */
    val client: String? = null,
    /** v7. Projeto para depois: sai dos ativos e o próximo passo não é sugerido. */
    @ColumnInfo(defaultValue = "0") val later: Boolean = false,
) {
    companion object {
        const val KIND_PROJECT = "project"
        const val KIND_AREA = "area"
        val KINDS = setOf(KIND_PROJECT, KIND_AREA)
    }
}

@Entity(tableName = "tags", indices = [Index(value = ["name"], unique = true)])
data class Tag(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val color: String? = null,
)

@Entity(
    tableName = "task_tags",
    primaryKeys = ["task_id", "tag_id"],
    foreignKeys = [
        ForeignKey(entity = Task::class, parentColumns = ["id"], childColumns = ["task_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Tag::class, parentColumns = ["id"], childColumns = ["tag_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tag_id")],
)
data class TaskTag(
    @ColumnInfo(name = "task_id") val taskId: Long,
    @ColumnInfo(name = "tag_id") val tagId: Long,
)

// ---------- Hábitos ----------

@Entity(tableName = "habits", indices = [Index(value = ["source", "source_id"], unique = true)])
data class Habit(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String? = null,
    val kind: String = KIND_BOOLEAN,
    @ColumnInfo(name = "target_value") val targetValue: Double? = null,
    @ColumnInfo(name = "target_unit") val targetUnit: String? = null,
    @ColumnInfo(name = "target_type") val targetType: String? = null,
    @ColumnInfo(name = "freq_num") val freqNum: Int = 1,
    @ColumnInfo(name = "freq_den") val freqDen: Int = 1,
    /** Bitmask seg=1 … dom=64. Null = todos os dias. */
    val weekdays: Int? = null,
    val color: String? = null,
    @ColumnInfo(name = "reminder_time") val reminderTime: String? = null,
    val position: Int = 0,
    @ColumnInfo(name = "archived_at") val archivedAt: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    val source: String? = null,
    @ColumnInfo(name = "source_id") val sourceId: String? = null,
    /** Oculto: continua contando, mas fica fora da Hoje e da lista (atrás de "mostrar"). */
    @ColumnInfo(defaultValue = "0") val hidden: Boolean = false,
) {
    companion object {
        const val KIND_BOOLEAN = "boolean"
        const val KIND_NUMERIC = "numeric"
        const val TARGET_AT_LEAST = "at_least"
        const val TARGET_AT_MOST = "at_most"
    }
}

@Entity(
    tableName = "habit_checks",
    primaryKeys = ["habit_id", "date"],
    foreignKeys = [ForeignKey(
        entity = Habit::class, parentColumns = ["id"], childColumns = ["habit_id"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class HabitCheck(
    @ColumnInfo(name = "habit_id") val habitId: Long,
    val date: String,
    val status: String = STATUS_DONE,
    val value: Double? = null,
) {
    companion object {
        const val STATUS_DONE = "done"
        const val STATUS_SKIP = "skip"
    }
}

// ---------- Livros ----------

@Entity(
    tableName = "books",
    indices = [Index("status"), Index(value = ["source", "source_id"], unique = true)],
)
data class Book(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val subtitle: String? = null,
    val author: String? = null,
    val isbn: String? = null,
    /** `ebook` · `paperback` · `hardcover` */
    val format: String? = null,
    @ColumnInfo(name = "published_year") val publishedYear: Int? = null,
    val pages: Int? = null,
    val status: String = STATUS_QUEUE,
    val rating: Double? = null,
    @ColumnInfo(name = "started_date") val startedDate: String? = null,
    @ColumnInfo(name = "finished_date") val finishedDate: String? = null,
    val notes: String? = null,
    @ColumnInfo(name = "cover_url") val coverUrl: String? = null,
    /** Nome do arquivo em files/covers (vai no export). */
    @ColumnInfo(name = "cover_file") val coverFile: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    val source: String? = null,
    @ColumnInfo(name = "source_id") val sourceId: String? = null,
) {
    companion object {
        const val FORMAT_EBOOK = "ebook"
        const val FORMAT_PAPERBACK = "paperback"
        const val FORMAT_HARDCOVER = "hardcover"
        const val STATUS_READING = "reading"
        const val STATUS_QUEUE = "queue"
        const val STATUS_FINISHED = "finished"
        const val STATUS_ABANDONED = "abandoned"
    }
}

@Entity(
    tableName = "book_tags",
    primaryKeys = ["book_id", "tag_id"],
    foreignKeys = [
        ForeignKey(entity = Book::class, parentColumns = ["id"], childColumns = ["book_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Tag::class, parentColumns = ["id"], childColumns = ["tag_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tag_id")],
)
data class BookTag(
    @ColumnInfo(name = "book_id") val bookId: Long,
    @ColumnInfo(name = "tag_id") val tagId: Long,
)

// ---------- Links ----------

@Entity(
    tableName = "links",
    indices = [
        Index(value = ["url"], unique = true),
        Index("domain"),
        Index("status"),
        Index(value = ["source", "source_id"], unique = true),
    ],
)
data class Link(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String? = null,
    val domain: String,
    val description: String? = null,
    /** Miniatura (og:image ou a importada do Deepr). */
    @ColumnInfo(name = "image_url") val imageUrl: String? = null,
    val status: String = STATUS_UNREAD,
    @ColumnInfo(name = "archived_at") val archivedAt: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    val source: String? = null,
    @ColumnInfo(name = "source_id") val sourceId: String? = null,
) {
    companion object {
        const val STATUS_UNREAD = "unread"
        const val STATUS_ARCHIVED = "archived"
    }
}

@Entity(
    tableName = "link_tags",
    primaryKeys = ["link_id", "tag_id"],
    foreignKeys = [
        ForeignKey(entity = Link::class, parentColumns = ["id"], childColumns = ["link_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Tag::class, parentColumns = ["id"], childColumns = ["tag_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("tag_id")],
)
data class LinkTag(
    @ColumnInfo(name = "link_id") val linkId: Long,
    @ColumnInfo(name = "tag_id") val tagId: Long,
)

// ---------- Gym ----------

@Entity(
    tableName = "exercises",
    indices = [Index(value = ["name"], unique = true), Index(value = ["source", "source_id"], unique = true)],
)
data class Exercise(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "muscle_group") val muscleGroup: String? = null,
    val notes: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    val source: String? = null,
    @ColumnInfo(name = "source_id") val sourceId: String? = null,
)

@Entity(tableName = "routines")
data class Routine(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val position: Int = 0,
    @ColumnInfo(name = "archived_at") val archivedAt: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(
    tableName = "routine_exercises",
    foreignKeys = [
        ForeignKey(entity = Routine::class, parentColumns = ["id"], childColumns = ["routine_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Exercise::class, parentColumns = ["id"], childColumns = ["exercise_id"]),
    ],
    indices = [Index("routine_id"), Index("exercise_id")],
)
data class RoutineExercise(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "routine_id") val routineId: Long,
    @ColumnInfo(name = "exercise_id") val exerciseId: Long,
    val position: Int = 0,
    @ColumnInfo(name = "target_sets") val targetSets: Int,
    /** Texto para aceitar faixa, ex.: "8-12". */
    @ColumnInfo(name = "target_reps") val targetReps: String,
    @ColumnInfo(name = "rest_seconds") val restSeconds: Int,
)

@Entity(
    tableName = "workouts",
    foreignKeys = [ForeignKey(
        entity = Routine::class, parentColumns = ["id"], childColumns = ["routine_id"],
        onDelete = ForeignKey.SET_NULL,
    )],
    indices = [Index("routine_id"), Index("started_at"), Index(value = ["source", "source_id"], unique = true)],
)
data class Workout(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "routine_id") val routineId: Long? = null,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    /** Null = treino em andamento. */
    @ColumnInfo(name = "finished_at") val finishedAt: Long? = null,
    val notes: String? = null,
    val source: String? = null,
    @ColumnInfo(name = "source_id") val sourceId: String? = null,
)

@Entity(
    tableName = "workout_sets",
    foreignKeys = [
        ForeignKey(entity = Workout::class, parentColumns = ["id"], childColumns = ["workout_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Exercise::class, parentColumns = ["id"], childColumns = ["exercise_id"]),
    ],
    indices = [Index("workout_id"), Index(value = ["exercise_id", "done_at"])],
)
data class WorkoutSet(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "workout_id") val workoutId: Long,
    @ColumnInfo(name = "exercise_id") val exerciseId: Long,
    val position: Int = 0,
    @ColumnInfo(name = "weight_kg") val weightKg: Double? = null,
    val reps: Int? = null,
    val rpe: Double? = null,
    @ColumnInfo(name = "is_warmup") val isWarmup: Boolean = false,
    @ColumnInfo(name = "done_at") val doneAt: Long,
)

// ---------- Sistema ----------

@Entity(tableName = "paired_browsers", indices = [Index(value = ["token_hash"], unique = true)])
data class PairedBrowser(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "token_hash") val tokenHash: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "last_seen_at") val lastSeenAt: Long,
    @ColumnInfo(name = "revoked_at") val revokedAt: Long? = null,
)

@Entity(tableName = "settings")
data class Setting(
    @PrimaryKey val key: String,
    val value: String,
) {
    companion object {
        const val LAST_EXPORT_AT = "last_export_at"
        /** "HH:MM" do aviso de tarefas sem hora. Padrão 09:00. */
        const val REMINDER_TIME = "reminder_time"
        /** Cor de destaque: orange, emerald, cyan, violet ou pink. */
        const val ACCENT = "accent"
        /** Ids dos calendários do Android que ficam fora da agenda, separados por vírgula. */
        const val AGENDA_HIDDEN = "agenda_hidden"
        /** Pasta do backup automático (URI de árvore do SAF), quando ligado. */
        const val AUTO_BACKUP_DIR = "auto_backup_dir"
        const val LAST_AUTO_BACKUP_AT = "last_auto_backup_at"
        /** Erro do último backup automático; some quando um dá certo. */
        const val AUTO_BACKUP_ERROR = "auto_backup_error"

        /** Chave pública age ("age1…") dos backups cifrados; sem ela, os backups saem sem cifra. */
        const val BACKUP_PUBLIC_KEY = "backup_public_key"

        /** Ajustes deste aparelho: a restauração mantém os daqui em vez de trazer os do backup. */
        val DEVICE_KEYS = setOf(LAST_EXPORT_AT, AUTO_BACKUP_DIR, LAST_AUTO_BACKUP_AT, AUTO_BACKUP_ERROR, BACKUP_PUBLIC_KEY)
    }
}

// ---------- Blocos do dia ----------

/**
 * Como um evento da agenda vira bloco, pelo nome. Um evento sem regra é rotina.
 * O modelo da semana continua no Google Agenda: aqui só o tipo, o contexto e as metas.
 */
@Entity(
    tableName = "block_rules",
    foreignKeys = [ForeignKey(
        entity = Tag::class, parentColumns = ["id"], childColumns = ["tag_id"],
        onDelete = ForeignKey.SET_NULL,
    )],
    indices = [Index("tag_id")],
)
data class BlockRule(
    /** Nome do evento normalizado (minúsculas, sem acento, espaços simples). */
    @PrimaryKey val key: String,
    /** O nome como aparece na agenda. */
    val name: String,
    val kind: String = KIND_ROUTINE,
    /** Contexto do bloco de execução: as tarefas com esta tag aparecem nele. */
    @ColumnInfo(name = "tag_id") val tagId: Long? = null,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
) {
    companion object {
        const val KIND_ROUTINE = "routine"
        const val KIND_WORK = "work"
        const val KIND_STUDY = "study"
        const val KIND_PLAN = "plan"
        val KINDS = setOf(KIND_ROUTINE, KIND_WORK, KIND_STUDY, KIND_PLAN)
    }
}

/** Meta de contagem de um bloco de execução ("fechar cards", alvo 3). */
@Entity(
    tableName = "block_goals",
    foreignKeys = [ForeignKey(
        entity = BlockRule::class, parentColumns = ["key"], childColumns = ["rule_key"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("rule_key")],
)
data class BlockGoal(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "rule_key") val ruleKey: String,
    val name: String,
    val target: Int,
    val position: Int = 0,
    /** Tirada da regra: some dos blocos, mas o histórico das contagens fica. */
    @ColumnInfo(name = "archived_at") val archivedAt: Long? = null,
)

/** Quanto de uma meta foi feito num bloco de um dia (o bloco é o horário de início). */
@Entity(
    tableName = "goal_progress",
    primaryKeys = ["goal_id", "date", "start"],
    foreignKeys = [ForeignKey(
        entity = BlockGoal::class, parentColumns = ["id"], childColumns = ["goal_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("date")],
)
data class GoalProgress(
    @ColumnInfo(name = "goal_id") val goalId: Long,
    val date: String,
    /** "HH:MM" do início do bloco. */
    val start: String,
    val count: Int,
    /** Alvo do dia, se o planejar mudou; null = o da meta. */
    val target: Int? = null,
)

/** O dia planejado: quando foi fechado no modo planejar. */
@Entity(tableName = "day_plans")
data class DayPlan(
    @PrimaryKey val date: String,
    @ColumnInfo(name = "planned_at") val plannedAt: Long? = null,
)

/** Tarefa posta num bloco no planejar (o bloco é o horário de início naquele dia). */
@Entity(
    tableName = "plan_tasks",
    primaryKeys = ["date", "task_id"],
    foreignKeys = [ForeignKey(
        entity = Task::class, parentColumns = ["id"], childColumns = ["task_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("task_id")],
)
data class PlanTask(
    val date: String,
    @ColumnInfo(name = "task_id") val taskId: Long,
    /** "HH:MM" do início do bloco. */
    val start: String,
    val position: Int = 0,
)
