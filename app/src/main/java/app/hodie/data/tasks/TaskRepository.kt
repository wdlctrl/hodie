package app.hodie.data.tasks

import androidx.room.withTransaction
import app.hodie.data.db.AppDatabase
import app.hodie.data.db.Tag
import app.hodie.data.db.Task
import app.hodie.data.db.TaskTag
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
    /** "task", "project", "area" ou "list" (só ao criar). null = não muda (numa tarefa nova, tarefa). */
    val kind: String? = null,
    /** Cliente do projeto. null = não muda; "" apaga. */
    val client: String? = null,
    /** Projeto para depois. null = não muda. */
    val later: Boolean? = null,
    /** Passo novo: entra no fim desta etapa (em vez do fim do projeto). */
    val stageId: Long? = null,
)

@Serializable
data class CompleteResult(val task: TaskView, val next: TaskView? = null)

class TaskRepository(
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    /** Chamado depois de cada mudança (reagenda os avisos). */
    private val onChanged: () -> Unit = {},
    /** Uma tarefa foi apagada: os arquivos dos anexos dela sobraram. */
    private val onDeleted: () -> Unit = {},
) {
    private val dao get() = db.tasks()

    fun today(): LocalDate = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate()

    private fun isToday(epochMs: Long) =
        Instant.ofEpochMilli(epochMs).atZone(zone()).toLocalDate() == today()

    suspend fun lists(): TaskLists = TaskBoard.build(dao.all(), dao.tagRows(), db.attachments().all(), today(), ::isToday)

    fun observeLists(): Flow<TaskLists> =
        combine(dao.observeAll(), dao.observeTagRows(), db.attachments().observeAll()) { tasks, tags, files ->
            TaskBoard.build(tasks, tags, files, today(), ::isToday)
        }

    suspend fun get(id: Long): TaskView? {
        val task = dao.get(id) ?: return null
        return TaskBoard.single(task, dao.all(), dao.tagRows(), db.attachments().all(), today())
    }

    suspend fun tags(): List<TagView> = db.tags().all().map { TagView(it.id, it.name, it.color) }

    suspend fun create(input: TaskInput): TaskView {
        val clean = validate(input)
        val stage = clean.kind == Task.KIND_STAGE
        val id = db.withTransaction {
            if (clean.parentId != null) {
                val parent = dao.get(clean.parentId) ?: throw BadInput("Tarefa mãe não existe.")
                if (parent.parentId != null) throw BadInput("Subtarefa não pode ter subtarefas.")
                if (parent.kind == Task.KIND_LIST) throw BadInput("Item de lista entra pela própria lista.")
                if (stage && parent.kind == null) throw BadInput("Etapa só dentro de um projeto.")
            } else if (stage) throw BadInput("Etapa só dentro de um projeto.")
            val t = now()
            if (clean.kind == Task.KIND_LIST) {
                if (clean.parentId != null) throw BadInput("Subtarefa não pode virar lista.")
                return@withTransaction dao.insert(
                    Task(title = clean.title, notes = clean.notes, position = dao.nextPosition(null), createdAt = t, updatedAt = t, kind = Task.KIND_LIST),
                )
            }
            val id = dao.insert(
                Task(
                    parentId = clean.parentId,
                    title = clean.title,
                    notes = clean.notes,
                    dueDate = clean.dueDate.takeIf { !stage },
                    dueTime = clean.dueTime.takeIf { !stage },
                    priority = if (stage) 0 else clean.priority,
                    recurrence = clean.recurrence.takeIf { !stage },
                    remind = !stage && clean.remind,
                    position = dao.nextPosition(clean.parentId),
                    createdAt = t,
                    updatedAt = t,
                    kind = if (stage) Task.KIND_STAGE else projectKind(clean.kind, clean.parentId),
                    client = if (stage) null else clean.client?.ifEmpty { null },
                    later = !stage && (clean.later ?: false),
                ),
            )
            if (!stage) setTags(id, clean.tags)
            if (clean.stageId != null && clean.parentId != null) placeInStage(clean.parentId, id, clean.stageId)
            id
        }
        onChanged()
        return get(id)!!
    }

    suspend fun update(id: Long, input: TaskInput): TaskView? {
        val clean = validate(input)
        db.withTransaction {
            val old = dao.get(id) ?: return@withTransaction null
            if (isListItem(old)) throw BadInput("Item de lista se edita na própria lista.")
            // Etapa e lista: só o nome (e a nota) muda.
            if (old.kind == Task.KIND_STAGE || old.kind == Task.KIND_LIST) {
                dao.update(old.copy(title = clean.title, notes = clean.notes, updatedAt = now()))
                return@withTransaction Unit
            }
            val kind = if (clean.kind == null) old.kind else projectKind(clean.kind, old.parentId)
            // Projeto que volta a ser tarefa perde as etapas (os passos ficam).
            if (kind == null && old.kind != null) dao.deleteChildren(id, Task.KIND_STAGE)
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
        if (old.kind !in Task.KINDS) throw BadInput("Só projeto pode ficar para depois.")
        if (old.later != later) dao.update(old.copy(later = later, updatedAt = now()))
        return get(id)
    }

    /**
     * Sobe ([delta] < 0) ou desce um passo ou etapa dentro do projeto, entre os que estão à vista
     * (os passos feitos ficam onde estão). Passar por uma etapa muda o passo de etapa.
     */
    suspend fun move(id: Long, delta: Int): Boolean {
        val moved = db.withTransaction {
            val t = dao.get(id) ?: return@withTransaction null
            val parentId = t.parentId ?: throw BadInput("Só passos e etapas mudam de lugar.")
            val all = dao.children(parentId)
            val visible = all.filter { it.completedAt == null }
            val i = visible.indexOfFirst { it.id == id }
            if (i < 0) throw BadInput("Passo feito não muda de lugar.")
            val j = (i + delta.coerceIn(-1, 1)).coerceIn(0, visible.lastIndex)
            if (i == j) return@withTransaction false
            val order = visible.toMutableList().apply { add(j, removeAt(i)) }
            val it = order.iterator()
            val full = all.map { c -> if (c.completedAt == null) it.next() else c }
            full.forEachIndexed { pos, c -> if (c.position != pos) dao.setPosition(c.id, pos) }
            true
        } ?: return false
        if (moved) onChanged()
        return true
    }

    /** Põe [id] (recém-criado, no fim) logo depois do último item da etapa [stageId]. */
    private suspend fun placeInStage(parentId: Long, id: Long, stageId: Long) {
        val all = dao.children(parentId)
        val s = all.indexOfFirst { it.id == stageId && it.kind == Task.KIND_STAGE }
        if (s < 0) throw BadInput("Etapa não encontrada.")
        var end = s + 1
        while (end < all.size && all[end].kind != Task.KIND_STAGE && all[end].id != id) end++
        val order = all.filter { it.id != id }.toMutableList()
        order.add(minOf(end, order.size), all.first { it.id == id })
        order.forEachIndexed { pos, c -> if (c.position != pos) dao.setPosition(c.id, pos) }
    }

    /** "task"/null vira tarefa; projeto e área só no primeiro nível. */
    private fun projectKind(kind: String?, parentId: Long?): String? = when (kind) {
        null, "", "task" -> null
        Task.KIND_STAGE -> throw BadInput("Etapa não vira outra coisa.")
        Task.KIND_LIST -> throw BadInput("Tarefa ou projeto não vira lista.")
        !in Task.KINDS -> throw BadInput("Tipo inválido: $kind")
        else -> if (parentId != null) throw BadInput("Subtarefa não pode virar projeto.") else kind
    }

    /** Muda só a data (o planejar: hoje, amanhã, de volta à lista). Sem data, sai a hora também. */
    suspend fun setDue(id: Long, date: String?): Boolean {
        val old = dao.get(id) ?: return false
        if (old.kind == Task.KIND_LIST || isListItem(old)) throw BadInput("Lista e item de lista não têm data.")
        if (old.dueDate == date) return true
        dao.update(old.copy(dueDate = date, dueTime = if (date == null) null else old.dueTime, updatedAt = now()))
        onChanged()
        return true
    }

    /**
     * Concluir uma tarefa repetida cria a próxima, com título, notas, prioridade, tags e aviso.
     * Diária e semanal pulam para depois de hoje (não nascem atrasadas);
     * mensal e anual avançam uma vez a partir do vencimento, para a conta atrasada não sumir.
     * Os anexos ficam na concluída (o boleto deste mês não é o do próximo).
     */
    suspend fun setDone(id: Long, done: Boolean): CompleteResult? {
        val nextId = db.withTransaction {
            val task = dao.get(id) ?: return@withTransaction null
            if (task.kind == Task.KIND_STAGE) throw BadInput("Etapa não se conclui: ela fecha quando os passos dela acabam.")
            if (task.kind == Task.KIND_LIST) throw BadInput("Lista não se conclui: marque os itens.")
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
        if (gone) { onChanged(); onDeleted() }
        return gone
    }

    private suspend fun setTags(taskId: Long, names: List<String>) {
        dao.clearTags(taskId)
        for (name in names) dao.addTag(TaskTag(taskId, tagId(name)))
    }

    private suspend fun isListItem(t: Task): Boolean = t.parentId?.let { dao.get(it) }?.kind == Task.KIND_LIST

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
            stageId = input.stageId,
        )
    }
}
