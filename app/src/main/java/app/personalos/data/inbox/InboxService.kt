package app.personalos.data.inbox

import androidx.room.withTransaction
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Book
import app.personalos.data.db.Capture
import app.personalos.data.db.Habit
import app.personalos.data.db.Link
import app.personalos.data.inbox.InboxClassifier.Result
import app.personalos.data.links.UrlNorm
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.ListRepository
import app.personalos.data.tasks.TaskInput
import app.personalos.data.tasks.TaskRepository
import kotlinx.serialization.Serializable

/** O que a captura vira (ou viraria, na prévia). Campos vazios conforme o módulo. */
@Serializable
data class InboxItem(
    val module: String,
    val title: String,
    val dueDate: String? = null,
    val dueTime: String? = null,
    val author: String? = null,
    val url: String? = null,
    val domain: String? = null,
    val recurrenceLabel: String? = null,
    val remind: Boolean = false,
    /** Nome da lista que recebe os itens; null na prévia = a lista padrão. */
    val list: String? = null,
)

@Serializable
data class CaptureResult(val captureId: Long, val targetId: Long, val item: InboxItem)

/**
 * Omni-Inbox: classifica o texto, cria o item no módulo e guarda a captura,
 * para o "Alterar" poder mover o item e o "Desfazer" apagar.
 */
class InboxService(
    private val db: AppDatabase,
    private val tasks: TaskRepository,
    private val lists: ListRepository,
    private val now: () -> Long = System::currentTimeMillis,
    /** Um link novo entrou (busca título e ícone em segundo plano). */
    private val onLinkAdded: () -> Unit = {},
) {
    /**
     * Como a lista estava antes de cada captura, para "Alterar" e "Desfazer" devolverem exatamente aquilo
     * (um item pode ter voltado das sugestões ou só mudado de quantidade). Vale enquanto o app está vivo.
     */
    private val listUndo = java.util.Collections.synchronizedMap(object : LinkedHashMap<Long, ListRepository.Undo>() {
        override fun removeEldestEntry(eldest: Map.Entry<Long, ListRepository.Undo>) = size > 50
    })

    fun preview(raw: String): InboxItem? {
        if (raw.isBlank()) return null
        return item(InboxClassifier.classify(raw, tasks.today()))
    }

    suspend fun capture(raw: String, origin: String): CaptureResult {
        val text = raw.trim()
        if (text.isEmpty()) throw BadInput("Nada para capturar.")
        if (text.length > 2000) throw BadInput("Texto longo demais para a Inbox.")
        if (origin !in ORIGINS) throw BadInput("Origem inválida.")
        val result = InboxClassifier.classify(text, tasks.today())
        val made = create(result)
        val targetId = made.id
        val captureId = db.captures().insert(
            Capture(rawText = text, module = moduleOf(result), targetId = targetId, origin = origin, createdAt = now()),
        )
        made.undo?.let { listUndo[captureId] = it }
        return CaptureResult(captureId, targetId, item(result).copy(list = made.list))
    }

    /** "Alterar": apaga o item criado e refaz a captura no módulo escolhido. */
    suspend fun move(captureId: Long, module: String): CaptureResult {
        val dao = db.captures()
        val capture = dao.get(captureId) ?: throw NoSuchElementException()
        if (module == capture.module) return CaptureResult(captureId, capture.targetId, current(capture))
        val result = read(capture.rawText, module)
        // A tarefa é criada fora da transação do Room (o repositório abre a sua); apagar antes é seguro.
        removeTarget(capture)
        val made = create(result)
        dao.retarget(captureId, module, made.id)
        made.undo?.let { listUndo[captureId] = it }
        return CaptureResult(captureId, made.id, item(result).copy(list = made.list))
    }

    /** "Desfazer": tira o item do módulo. A captura fica, como histórico. */
    suspend fun undo(captureId: Long) {
        val capture = db.captures().get(captureId) ?: throw NoSuchElementException()
        removeTarget(capture)
    }

    private suspend fun current(capture: Capture): InboxItem {
        val item = item(read(capture.rawText, capture.module))
        return if (capture.module == Capture.MODULE_LIST) item.copy(list = tasks.get(capture.targetId)?.title) else item
    }

    private fun read(raw: String, module: String): Result = when (module) {
        Capture.MODULE_TASK -> InboxClassifier.parseTask(InboxClassifier.stripPrefix(raw), tasks.today())
        Capture.MODULE_BOOK -> InboxClassifier.bookOf(raw)
        Capture.MODULE_HABIT -> Result.Habit(InboxClassifier.stripPrefix(raw))
        Capture.MODULE_LINK -> InboxClassifier.linkOf(raw) ?: throw BadInput("Não há link nesse texto.")
        Capture.MODULE_LIST -> InboxClassifier.shoppingOf(raw).also {
            if (it.items.isEmpty()) throw BadInput("Nada para pôr na lista.")
        }
        else -> throw BadInput("Módulo desconhecido: $module")
    }

    /** O registro criado; numa lista, também o nome dela e como desfazer. */
    private class Made(val id: Long, val list: String? = null, val undo: ListRepository.Undo? = null)

    private suspend fun create(result: Result): Made = when (result) {
        is Result.Shopping -> lists.capture(result.list, result.items).let { Made(it.listId, it.listName, it.undo) }
        else -> Made(createRecord(result))
    }

    private suspend fun createRecord(result: Result): Long = when (result) {
        is Result.Shopping -> error("lista não é um registro só")
        is Result.Task -> tasks.create(
            TaskInput(
                title = result.title, dueDate = result.dueDate?.toString(), dueTime = result.dueTime?.toString(),
                recurrence = result.recurrence?.format(), remind = result.remind,
            ),
        ).id
        is Result.Book -> {
            val t = now()
            db.captures().insertBook(Book(title = result.title, author = result.author, createdAt = t, updatedAt = t))
        }
        is Result.Habit -> {
            val t = now()
            val dao = db.captures()
            db.withTransaction {
                dao.insertHabit(Habit(name = result.name, position = dao.nextHabitPosition(), createdAt = t, updatedAt = t))
            }
        }
        is Result.Link -> {
            val dao = db.captures()
            val url = UrlNorm.normalize(result.url)
            dao.findLink(url) ?: run {
                val t = now()
                dao.insertLink(
                    Link(url = url, domain = domainOf(url), description = result.note, createdAt = t, updatedAt = t),
                ).also { onLinkAdded() }
            }
        }
    }

    private suspend fun removeTarget(capture: Capture) {
        val dao = db.captures()
        when (capture.module) {
            Capture.MODULE_TASK -> tasks.delete(capture.targetId)
            Capture.MODULE_LIST -> lists.undo(
                listUndo.remove(capture.id) ?: throw BadInput("Não dá mais para desfazer: mude os itens na lista."),
            )
            Capture.MODULE_BOOK -> dao.deleteBook(capture.targetId)
            Capture.MODULE_HABIT -> dao.deleteHabit(capture.targetId)
            Capture.MODULE_LINK -> dao.deleteLink(capture.targetId, since = capture.createdAt)
        }
    }

    companion object {
        private val ORIGINS = setOf(Capture.ORIGIN_APP, Capture.ORIGIN_WEB, Capture.ORIGIN_SHARE)

        fun moduleOf(result: Result) = when (result) {
            is Result.Task -> Capture.MODULE_TASK
            is Result.Book -> Capture.MODULE_BOOK
            is Result.Habit -> Capture.MODULE_HABIT
            is Result.Link -> Capture.MODULE_LINK
            is Result.Shopping -> Capture.MODULE_LIST
        }

        fun item(result: Result) = when (result) {
            is Result.Shopping -> InboxItem(
                Capture.MODULE_LIST, result.items.joinToString(", ") { listOfNotNull(it.name, it.quantity).joinToString(" ") }, list = result.list,
            )
            is Result.Task -> InboxItem(
                Capture.MODULE_TASK, result.title, result.dueDate?.toString(), result.dueTime?.toString(),
                recurrenceLabel = result.recurrence?.label(), remind = result.remind,
            )
            is Result.Book -> InboxItem(Capture.MODULE_BOOK, result.title, author = result.author)
            is Result.Habit -> InboxItem(Capture.MODULE_HABIT, result.name)
            is Result.Link -> InboxItem(Capture.MODULE_LINK, result.note ?: domainOf(result.url), url = result.url, domain = domainOf(result.url))
        }

        fun domainOf(url: String): String = UrlNorm.domainOf(url)
    }
}
