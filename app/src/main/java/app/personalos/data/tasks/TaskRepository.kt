package app.personalos.data.tasks

import androidx.room.withTransaction
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Tag
import app.personalos.data.db.Task
import app.personalos.data.db.TaskTag
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeParseException

/** Entrada inválida vinda do formulário ou do painel; vira 400 com a mensagem. */
class BadInput(message: String) : Exception(message)

@Serializable
data class TaskInput(
    val title: String,
    val notes: String? = null,
    val dueDate: String? = null,
    val dueTime: String? = null,
    val priority: Int = 0,
    val recurrence: String? = null,
    val remind: Boolean = false,
    val tags: List<String> = emptyList(),
    val parentId: Long? = null,
    /** "task", "project" ou "area". null = não muda (numa tarefa nova, tarefa). */
    val kind: String? = null,
    /** Cliente do projeto. null = não muda; "" apaga. */
    val client: String? = null,
    /** Projeto para depois. null = não muda. */
    val later: Boolean? = null,
)

@Serializable
data class CompleteResult(val task: TaskView, val next: TaskView? = null)

class TaskRepository(
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    /** Chamado depois de cada mudança (reagenda os avisos). */
    private val onChanged: () -> Unit = {},
) {
    private val dao get() = db.tasks()

    fun today(): LocalDate = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate()

    private fun isToday(epochMs: Long) =
        Instant.ofEpochMilli(epochMs).atZone(zone()).toLocalDate() == today()

    suspend fun lists(): TaskLists = TaskBoard.build(dao.all(), dao.tagRows(), today(), ::isToday)

    fun observeLists(): Flow<TaskLists> =
        combine(dao.observeAll(), dao.observeTagRows()) { tasks, tags ->
            TaskBoard.build(tasks, tags, today(), ::isToday)
        }

    suspend fun get(id: Long): TaskView? {
        val task = dao.get(id) ?: return null
        return TaskBoard.single(task, dao.all(), dao.tagRows(), today())
    }

    suspend fun tags(): List<TagView> = db.tags().all().map { TagView(it.id, it.name, it.color) }

    suspend fun create(input: TaskInput): TaskView {
        val clean = validate(input)
        val id = db.withTransaction {
            if (clean.parentId != null) {
                val parent = dao.get(clean.parentId) ?: throw BadInput("Tarefa mãe não existe.")
                if (parent.parentId != null) throw BadInput("Subtarefa não pode ter subtarefas.")
            }
            val t = now()
            val id = dao.insert(
                Task(
                    parentId = clean.parentId,
                    title = clean.title,
                    notes = clean.notes,
                    dueDate = clean.dueDate,
                    dueTime = clean.dueTime,
                    priority = clean.priority,
                    recurrence = clean.recurrence,
                    remind = clean.remind,
                    position = dao.nextPosition(clean.parentId),
                    createdAt = t,
                    updatedAt = t,
                    kind = projectKind(clean.kind, clean.parentId),
                    client = clean.client?.ifEmpty { null },
                    later = clean.later ?: false,
                ),
            )
            setTags(id, clean.tags)
            id
        }
        onChanged()
        return get(id)!!
    }

    suspend fun update(id: Long, input: TaskInput): TaskView? {
        val clean = validate(input)
        db.withTransaction {
            val old = dao.get(id) ?: return@withTransaction null
            val kind = if (clean.kind == null) old.kind else projectKind(clean.kind, old.parentId)
            dao.update(
                old.copy(
                    kind = kind,
                    client = if (kind == null) null else if (clean.client == null) old.client else clean.client.ifEmpty { null },
                    later = kind != null && (clean.later ?: old.later),
                    title = clean.title,
                    notes = clean.notes,
                    dueDate = clean.dueDate,
                    dueTime = clean.dueTime,
                    priority = clean.priority,
                    recurrence = clean.recurrence,
                    remind = clean.remind,
                    updatedAt = now(),
                ),
            )
            setTags(id, clean.tags)
        } ?: return null
        onChanged()
        return get(id)
    }

    /** Projeto para depois (sai dos ativos) ou de volta. */
    suspend fun setLater(id: Long, later: Boolean): TaskView? {
        val old = dao.get(id) ?: return null
        if (old.kind == null) throw BadInput("Só projeto pode ficar para depois.")
        if (old.later != later) dao.update(old.copy(later = later, updatedAt = now()))
        return get(id)
    }

    /** "task"/null vira tarefa; projeto e área só no primeiro nível. */
    private fun projectKind(kind: String?, parentId: Long?): String? = when (kind) {
        null, "", "task" -> null
        !in Task.KINDS -> throw BadInput("Tipo inválido: $kind")
        else -> if (parentId != null) throw BadInput("Subtarefa não pode virar projeto.") else kind
    }

    /** Muda só a data (o planejar: hoje, amanhã, de volta à lista). Sem data, sai a hora também. */
    suspend fun setDue(id: Long, date: String?): Boolean {
        val old = dao.get(id) ?: return false
        if (old.dueDate == date) return true
        dao.update(old.copy(dueDate = date, dueTime = if (date == null) null else old.dueTime, updatedAt = now()))
        onChanged()
        return true
    }

    /**
     * Concluir uma tarefa repetida cria a próxima, com título, notas, prioridade, tags e aviso.
     * Diária e semanal pulam para depois de hoje (não nascem atrasadas);
     * mensal e anual avançam uma vez a partir do vencimento, para a conta atrasada não sumir.
     */
    suspend fun setDone(id: Long, done: Boolean): CompleteResult? {
        val nextId = db.withTransaction {
            val task = dao.get(id) ?: return@withTransaction null
            if (done == (task.completedAt != null)) return@withTransaction 0L
            val t = now()
            dao.update(task.copy(completedAt = if (done) t else null, updatedAt = t))
            if (!done) return@withTransaction 0L
            val rule = Recurrence.parse(task.recurrence) ?: return@withTransaction 0L
            val today = today()
            var next = rule.next(task.dueDate?.let(LocalDate::parse) ?: today)
            if (rule.freq == Recurrence.Freq.DAILY || rule.freq == Recurrence.Freq.WEEKLY) {
                while (!next.isAfter(today)) next = rule.next(next)
            }
            val newId = dao.insert(
                task.copy(
                    id = 0,
                    dueDate = next.toString(),
                    completedAt = null,
                    createdAt = t,
                    updatedAt = t,
                    source = null,
                    sourceId = null,
                ),
            )
            dao.tagRows().filter { it.taskId == id }.forEach { dao.addTag(TaskTag(newId, it.id)) }
            newId
        } ?: return null
        onChanged()
        return CompleteResult(task = get(id)!!, next = if (nextId > 0) get(nextId) else null)
    }

    suspend fun delete(id: Long): Boolean {
        val gone = dao.delete(id) > 0
        if (gone) onChanged()
        return gone
    }

    private suspend fun setTags(taskId: Long, names: List<String>) {
        dao.clearTags(taskId)
        for (name in names) dao.addTag(TaskTag(taskId, tagId(name)))
    }

    /** Acha a tag pelo nome (sem diferenciar maiúsculas) ou cria. */
    suspend fun tagId(name: String, color: String? = null): Long {
        val tags = db.tags()
        val found = tags.find(name)
        if (found != null) {
            if (color != null) tags.fillColor(found.id, color)
            return found.id
        }
        return tags.insert(Tag(name = name, color = color))
    }

    private fun validate(input: TaskInput): TaskInput {
        val title = input.title.trim()
        if (title.isEmpty()) throw BadInput("A tarefa precisa de um título.")
        if (title.length > 500) throw BadInput("Título longo demais.")
        val date = input.dueDate?.takeIf { it.isNotBlank() }?.let {
            try { LocalDate.parse(it) } catch (_: DateTimeParseException) { throw BadInput("Data inválida: $it") }
        }
        val time = input.dueTime?.takeIf { it.isNotBlank() }?.let {
            try { LocalTime.parse(it.trim().padStart(5, '0')) } catch (_: DateTimeParseException) { throw BadInput("Hora inválida: $it") }
        }
        if (input.priority !in 0..4) throw BadInput("Prioridade vai de 0 a 4.")
        val rule = input.recurrence?.takeIf { it.isNotBlank() }?.let {
            Recurrence.parse(it) ?: throw BadInput("Repetição não suportada: $it")
        }
        // Hora ou repetição sem data: a data é hoje.
        val effectiveDate = date ?: if (time != null || rule != null) today() else null
        return TaskInput(
            title = title,
            notes = input.notes?.trim()?.ifEmpty { null },
            dueDate = effectiveDate?.toString(),
            dueTime = time?.let { "%02d:%02d".format(it.hour, it.minute) },
            priority = input.priority,
            recurrence = rule?.format(),
            remind = input.remind && effectiveDate != null,
            tags = input.tags.map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() },
            parentId = input.parentId,
            kind = input.kind?.trim(),
            client = input.client?.trim(),
            later = input.later,
        )
    }
}
