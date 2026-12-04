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
    private val now: () -> Long = System::currentTimeMillis,
    /** Um link novo entrou (busca título e ícone em segundo plano). */
    private val onLinkAdded: () -> Unit = {},
) {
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
        val targetId = create(result)
        val captureId = db.captures().insert(
            Capture(rawText = text, module = moduleOf(result), targetId = targetId, origin = origin, createdAt = now()),
        )
        return CaptureResult(captureId, targetId, item(result))
    }

    /** "Alterar": apaga o item criado e refaz a captura no módulo escolhido. */
    suspend fun move(captureId: Long, module: String): CaptureResult {
        val dao = db.captures()
        val capture = dao.get(captureId) ?: throw NoSuchElementException()
        if (module == capture.module) return CaptureResult(captureId, capture.targetId, item(read(capture.rawText, module)))
        val result = read(capture.rawText, module)
        // A tarefa é criada fora da transação do Room (o repositório abre a sua); apagar antes é seguro.
        removeTarget(capture)
        val targetId = create(result)
        dao.retarget(captureId, module, targetId)
        return CaptureResult(captureId, targetId, item(result))
    }

    /** "Desfazer": tira o item do módulo. A captura fica, como histórico. */
    suspend fun undo(captureId: Long) {
        val capture = db.captures().get(captureId) ?: throw NoSuchElementException()
        removeTarget(capture)
    }

    private fun read(raw: String, module: String): Result = when (module) {
        Capture.MODULE_TASK -> InboxClassifier.parseTask(InboxClassifier.stripPrefix(raw), tasks.today())
        Capture.MODULE_BOOK -> InboxClassifier.bookOf(raw)
        Capture.MODULE_HABIT -> Result.Habit(InboxClassifier.stripPrefix(raw))
        Capture.MODULE_LINK -> InboxClassifier.classify(raw, tasks.today()) as? Result.Link
            ?: throw BadInput("Não há link nesse texto.")
        else -> throw BadInput("Módulo desconhecido: $module")
    }

    private suspend fun create(result: Result): Long = when (result) {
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
        }

        fun item(result: Result) = when (result) {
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
