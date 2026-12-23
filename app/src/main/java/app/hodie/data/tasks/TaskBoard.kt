package app.hodie.data.tasks

import app.hodie.data.db.Task
import app.hodie.data.db.TaskAttachment
import app.hodie.data.db.TaskTagRow
import app.hodie.data.links.UrlNorm
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
data class TagView(val id: Long, val name: String, val color: String? = null)

@Serializable
data class TaskView(
    val id: Long,
    val parentId: Long? = null,
    val title: String,
    val notes: String? = null,
    val dueDate: String? = null,
    val dueTime: String? = null,
    val priority: Int = 0,
    val recurrence: String? = null,
    /** "Todo mês, dia 10"; null sem repetição ou com regra fora do subconjunto. */
    val recurrenceLabel: String? = null,
    val remind: Boolean = false,
    val completedAt: Long? = null,
    val overdue: Boolean = false,
    val tags: List<TagView> = emptyList(),
    val subtasks: List<TaskView> = emptyList(),
    /** "project" ou "area" num projeto, "list" numa lista; null numa tarefa. */
    val kind: String? = null,
    val client: String? = null,
    val later: Boolean = false,
    /** Num passo de projeto, o título do projeto. */
    val project: String? = null,
    /** Num passo, a etapa em que ele está (null = antes da primeira etapa). */
    val stageId: Long? = null,
    /** Num projeto, as etapas na ordem (kind "stage"). Os passos ficam em subtasks. */
    val stages: List<TaskView> = emptyList(),
    /** Item de lista: quantidade, endereço e o domínio dele. */
    val quantity: String? = null,
    val url: String? = null,
    val domain: String? = null,
    /** Numa lista, os itens já usados que estão fora dela (viram sugestão). Os da lista ficam em subtasks. */
    val history: List<TaskView> = emptyList(),
    val attachments: List<AttachmentView> = emptyList(),
)

/**
 * As listas da tela Tasks. [today] também traz o que foi concluído hoje e venceu até hoje,
 * para o item riscado não sumir no toque.
 */
@Serializable
data class TaskLists(
    val date: String,
    val overdue: List<TaskView>,
    val today: List<TaskView>,
    val upcoming: List<TaskView>,
    val backlog: List<TaskView>,
    val done: List<TaskView>,
    /** Projetos e áreas (abertos e concluídos), com os passos em subtasks. */
    val projects: List<TaskView> = emptyList(),
    /** Listas de compras, com os itens em subtasks (os marcados no fim) e as sugestões em history. */
    val lists: List<TaskView> = emptyList(),
)

object TaskBoard {
    const val DONE_LIMIT = 200

    private val openOrder = compareBy<Task>(
        { it.dueDate ?: "9999" },
        { it.dueTime == null }, { it.dueTime },
        { -it.priority }, { it.position }, { it.id },
    )

    fun build(
        tasks: List<Task>,
        tagRows: List<TaskTagRow>,
        attachments: List<TaskAttachment>,
        today: LocalDate,
        completedToday: (Long) -> Boolean,
    ): TaskLists {
        val view = Viewer(tasks, tagRows, attachments, today)
        val day = today.toString()
        // Passos de projeto entram nas listas como tarefas; o projeto em si não. Listas de compras e itens ficam de fora.
        val projectIds = tasks.filter { it.parentId == null && it.kind in Task.KINDS }.mapTo(HashSet()) { it.id }
        val top = tasks.filter { (it.parentId == null && it.kind == null) || (it.parentId in projectIds && it.kind != Task.KIND_STAGE) }
        val open = top.filter { it.completedAt == null }.sortedWith(openOrder)
        return TaskLists(
            date = day,
            overdue = open.filter { it.dueDate != null && it.dueDate < day }.map(view::of),
            today = (open.filter { it.dueDate == day } +
                top.filter { it.completedAt != null && it.dueDate != null && it.dueDate <= day && completedToday(it.completedAt) }
                    .sortedWith(openOrder)
                ).map(view::of),
            upcoming = open.filter { it.dueDate != null && it.dueDate > day }.map(view::of),
            backlog = open.filter { it.dueDate == null && it.parentId == null }.map(view::of),
            done = top.filter { it.completedAt != null }
                .sortedByDescending { it.completedAt }
                .take(DONE_LIMIT)
                .map(view::of),
            projects = tasks.filter { it.id in projectIds }
                .sortedWith(compareBy({ it.completedAt != null }, { it.later }, { it.title.lowercase() }))
                .map(view::of),
            lists = tasks.filter { it.parentId == null && it.kind == Task.KIND_LIST }
                .sortedWith(compareBy({ it.position }, { it.id }))
                .map(view::of),
        )
    }

    /** O próximo passo: o primeiro aberto na ordem do projeto. */
    fun nextStep(project: TaskView): TaskView? = project.subtasks.firstOrNull { it.completedAt == null }

    fun single(task: Task, tasks: List<Task>, tagRows: List<TaskTagRow>, attachments: List<TaskAttachment>, today: LocalDate): TaskView =
        Viewer(tasks, tagRows, attachments, today).of(task)

    private class Viewer(tasks: List<Task>, tagRows: List<TaskTagRow>, attachments: List<TaskAttachment>, today: LocalDate) {
        private val files = attachments.groupBy({ it.taskId }, { AttachmentView(it) })
        private val day = today.toString()
        private val children = tasks.filter { it.parentId != null }.groupBy { it.parentId!! }
            .mapValues { (_, cs) -> cs.sortedWith(compareBy({ it.position }, { it.id })) }
        /** Passo → etapa: a última etapa que vem antes dele na ordem do projeto. */
        private val stageOf: Map<Long, Long> = buildMap {
            for (cs in children.values) {
                var stage: Long? = null
                for (c in cs) {
                    if (c.kind == Task.KIND_STAGE) stage = c.id else if (stage != null) put(c.id, stage)
                }
            }
        }
        private val tags = tagRows.groupBy({ it.taskId }) { TagView(it.id, it.name, it.color) }
        private val projects = tasks.filter { it.parentId == null && it.kind in Task.KINDS }.associateBy { it.id }

        /** Num passo de projeto, as tags do projeto valem também (o contexto vem dele). */
        private fun tagsOf(t: Task): List<TagView> {
            val own = tags[t.id].orEmpty()
            val inherited = t.parentId?.let(projects::get)?.let { tags[it.id] }.orEmpty()
            return (own + inherited).distinctBy { it.id }.sortedBy { it.name.lowercase() }
        }

        /** As filhas à vista. Numa lista: os itens por comprar na ordem, depois os marcados (o último marcado primeiro). */
        private fun subtasksOf(t: Task): List<Task> {
            val cs = children[t.id].orEmpty()
            if (t.kind != Task.KIND_LIST) return cs.filter { it.kind != Task.KIND_STAGE }
            val (bought, open) = cs.filter { !it.later }.partition { it.completedAt != null }
            return open + bought.sortedByDescending { it.completedAt }
        }

        fun of(t: Task): TaskView = TaskView(
            id = t.id,
            parentId = t.parentId,
            title = t.title,
            notes = t.notes,
            dueDate = t.dueDate,
            dueTime = t.dueTime,
            priority = t.priority,
            recurrence = t.recurrence,
            recurrenceLabel = Recurrence.parse(t.recurrence)?.label(),
            remind = t.remind,
            completedAt = t.completedAt,
            overdue = t.completedAt == null && t.dueDate != null && t.dueDate < day,
            tags = tagsOf(t),
            subtasks = subtasksOf(t).map(::of),
            kind = t.kind,
            client = t.client,
            later = t.later,
            project = t.parentId?.let(projects::get)?.title,
            stageId = stageOf[t.id],
            stages = children[t.id].orEmpty().filter { it.kind == Task.KIND_STAGE }.map(::of),
            quantity = t.quantity,
            url = t.url,
            domain = t.url?.let(UrlNorm::domainOf),
            history = if (t.kind != Task.KIND_LIST) emptyList()
            else children[t.id].orEmpty().filter { it.later }.sortedBy { it.title.lowercase() }.map(::of),
            attachments = files[t.id].orEmpty(),
        )
    }
}
