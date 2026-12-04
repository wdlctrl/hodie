package app.personalos.data.blocks

import androidx.room.withTransaction
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.BlockRule
import app.personalos.data.db.DayPlan
import app.personalos.data.db.GoalProgress
import app.personalos.data.db.PlanTask
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TagView
import app.personalos.data.tasks.TaskInput
import app.personalos.data.tasks.TaskBoard
import app.personalos.data.tasks.TaskLists
import app.personalos.data.tasks.TaskRepository
import app.personalos.data.tasks.TaskView
import kotlinx.serialization.Serializable
import java.time.LocalDate

/** Um bloco no planejar: metas com o alvo de hoje e as tarefas postas nele. */
@Serializable
data class PlanBlock(
    val start: String,
    val end: String,
    val title: String,
    val kind: String,
    val tag: TagView? = null,
    val goals: List<BlockGoalDay> = emptyList(),
    val tasks: List<TaskView> = emptyList(),
)

/** Tarefa ainda sem lugar no dia. */
@Serializable
data class PlanItem(
    val task: TaskView,
    /** yesterday (estava num bloco antes e não foi feita) · today (para hoje ou atrasada) · context (sem data, do contexto de um bloco de hoje) */
    val group: String,
    /** De ontem: "17:30", ou "" se estava sem bloco. */
    val wasAt: String? = null,
    /** Início do bloco sugerido (o primeiro do contexto da tarefa). */
    val suggest: String? = null,
)

@Serializable
data class PlanDay(
    val date: String,
    val permission: Boolean = true,
    val plannedAt: Long? = null,
    /** Blocos que recebem tarefas: execução e estudo que ainda não passaram. */
    val blocks: List<PlanBlock> = emptyList(),
    /** "07:00 oração", só para ver o dia. */
    val routine: List<String> = emptyList(),
    val pending: List<PlanItem> = emptyList(),
    /** Ficam para hoje, sem bloco. */
    val loose: List<TaskView> = emptyList(),
)

@Serializable
data class PlanTaskRequest(
    val taskId: Long,
    /** block · today · tomorrow · backlog · unplan */
    val action: String,
    val start: String? = null,
)

@Serializable
data class PlanGoalRequest(val goalId: Long, val start: String, val target: Int)

@Serializable
data class PlanNewTask(val title: String, val start: String)

@Serializable
data class PlanDone(val planned: Boolean = true)

/** Monta o planejar. Puro: testável sem Android. */
object PlanBuilder {
    fun build(
        day: BlocksDay,
        lists: TaskLists,
        today: List<PlanTask>,
        /** Postas em bloco nos dias anteriores, a mais recente primeiro. */
        before: List<PlanTask>,
    ): PlanDay {
        val open = (lists.overdue + lists.today + lists.upcoming + lists.backlog).filter { it.completedAt == null }
        val byId = open.associateBy { it.id }
        val assignable = day.blocks.filter {
            it.state != "past" && (it.kind == BlockRule.KIND_WORK || it.kind == BlockRule.KIND_STUDY)
        }
        val placed = today.associate { it.taskId to it.start }
        fun suggest(t: TaskView): String? {
            val ids = t.tags.mapTo(HashSet()) { it.id }
            return assignable.firstOrNull { it.tag != null && it.tag.id in ids }?.start
        }
        val yesterday = before.distinctBy { it.taskId }
            .filter { it.taskId !in placed }
            .mapNotNull { p -> byId[p.taskId]?.let { PlanItem(it, "yesterday", p.start, suggest(it)) } }
        val seen = yesterday.mapTo(HashSet()) { it.task.id } + placed.keys
        val dueNow = (lists.overdue + lists.today).filter { it.completedAt == null && it.id !in seen }
            .map { PlanItem(it, "today", suggest = suggest(it)) }
        val contextTags = assignable.mapNotNull { it.tag?.id }.toSet()
        // Sem data, do contexto: as soltas e o próximo passo de cada projeto ativo.
        val nextSteps = lists.projects.filter { it.completedAt == null && !it.later }
            .mapNotNull(TaskBoard::nextStep).filter { it.dueDate == null }
        val context = (lists.backlog + nextSteps).filter { it.id !in seen && it.tags.any { t -> t.id in contextTags } }
            .map { PlanItem(it, "context", suggest = suggest(it)) }

        val all = (lists.overdue + lists.today + lists.upcoming + lists.backlog).associateBy { it.id }
        val inBlock = today.filter { it.start.isNotEmpty() }.groupBy { it.start }
        return PlanDay(
            date = day.date,
            permission = day.permission,
            plannedAt = day.plannedAt,
            blocks = assignable.map { b ->
                PlanBlock(
                    b.start, b.end, b.title, b.kind, b.tag, b.goals,
                    inBlock[b.start].orEmpty().mapNotNull { all[it.taskId] },
                )
            },
            routine = day.blocks.filter { it.kind == BlockRule.KIND_ROUTINE || it.kind == BlockRule.KIND_PLAN }
                .map { "${it.start} ${it.title.lowercase()}" },
            pending = yesterday + dueNow + context,
            loose = today.filter { it.start.isEmpty() }.mapNotNull { all[it.taskId] },
        )
    }
}

/** O modo planejar: põe tarefas nos blocos de hoje, acerta o alvo das metas e fecha o dia planejado. */
class PlanRepository(
    private val db: AppDatabase,
    private val blocks: BlockRepository,
    private val tasks: TaskRepository,
    private val today: () -> LocalDate,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.blocks()

    suspend fun day(): PlanDay {
        val d = blocks.day()
        val date = d.date
        val since = LocalDate.parse(date).minusDays(7).toString()
        return PlanBuilder.build(d, tasks.lists(), dao.planTasks(date), dao.planTasksBefore(date, since))
    }

    suspend fun task(r: PlanTaskRequest): PlanDay {
        val date = today()
        val day = date.toString()
        val t = tasks.get(r.taskId) ?: throw NoSuchElementException()
        // Pôr para hoje (em bloco ou não) traz a data para hoje se ela era depois ou não existia.
        suspend fun bringToday() { if (t.dueDate == null || t.dueDate > day) tasks.setDue(t.id, day) }
        db.withTransaction {
            dao.clearPlanTask(t.id, day)
            when (r.action) {
                "block" -> {
                    val start = r.start ?: throw BadInput("Falta o bloco.")
                    if (!HM.matches(start)) throw BadInput("Horário inválido.")
                    dao.putPlanTask(PlanTask(day, t.id, start, dao.nextPlanPosition(day, start)))
                }
                "today" -> dao.putPlanTask(PlanTask(day, t.id, "", dao.nextPlanPosition(day, "")))
                "tomorrow", "backlog", "unplan" -> Unit
                else -> throw BadInput("Ação inválida.")
            }
        }
        when (r.action) {
            "block", "today" -> bringToday()
            "tomorrow" -> tasks.setDue(t.id, date.plusDays(1).toString())
            "backlog" -> tasks.setDue(t.id, null)
        }
        blocks.touch()
        return day()
    }

    /** Nova tarefa direto num bloco, com a tag do contexto dele. */
    suspend fun newTask(r: PlanNewTask): PlanDay {
        val d = day()
        val b = d.blocks.firstOrNull { it.start == r.start } ?: throw BadInput("Bloco não encontrado.")
        val t = tasks.create(TaskInput(r.title, dueDate = d.date, tags = listOfNotNull(b.tag?.name)))
        return task(PlanTaskRequest(t.id, "block", r.start))
    }

    suspend fun goal(r: PlanGoalRequest): PlanDay {
        if (r.target !in 1..99) throw BadInput("O alvo precisa ficar entre 1 e 99.")
        if (!HM.matches(r.start)) throw BadInput("Horário inválido.")
        dao.goal(r.goalId) ?: throw NoSuchElementException()
        val day = today().toString()
        val old = dao.progress(r.goalId, day, r.start)
        dao.putProgress(GoalProgress(r.goalId, day, r.start, old?.count ?: 0, r.target))
        blocks.touch()
        return day()
    }

    suspend fun done(r: PlanDone): PlanDay {
        dao.putPlan(DayPlan(today().toString(), if (r.planned) now() else null))
        blocks.touch()
        return day()
    }

    private companion object {
        val HM = Regex("\\d{2}:\\d{2}")
    }
}
