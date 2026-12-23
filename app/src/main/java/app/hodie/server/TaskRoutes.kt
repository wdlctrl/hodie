package app.hodie.server

import app.hodie.data.books.BookInput
import app.hodie.data.books.BookRepository
import app.hodie.data.books.BookView
import app.hodie.data.books.OpenReadsImporter
import app.hodie.data.db.Capture
import app.hodie.data.links.DeeprImporter
import app.hodie.data.links.FaviconStore
import app.hodie.data.links.LinkInput
import app.hodie.data.links.LinkRepository
import app.hodie.data.links.LinkView
import app.hodie.data.habits.HabitInput
import app.hodie.data.habits.HabitRepository
import app.hodie.data.habits.HabitView
import app.hodie.data.habits.LoopImporter
import app.hodie.data.inbox.InboxService
import app.hodie.data.tasks.BadInput
import app.hodie.data.tasks.TaskInput
import app.hodie.data.tasks.TaskRepository
import app.hodie.data.tasks.TaskView
import app.hodie.data.tasks.TasksOrgImporter
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.receive
import io.ktor.http.withCharset
import io.ktor.server.http.content.LocalFileContent
import io.ktor.server.request.receiveStream
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.io.File
import app.hodie.data.tasks.AttachmentRepository

/** O que os módulos expõem ao painel. Cresce a cada módulo (hábitos, livros…). */
class PanelData(
    val tasks: TaskRepository,
    val inbox: InboxService,
    val tasksOrg: TasksOrgImporter,
    val habits: HabitRepository,
    val loop: LoopImporter,
    /** Onde o .db do Loop fica enquanto é lido. */
    val tmpDir: File,
    val books: BookRepository,
    val openReads: OpenReadsImporter,
    val links: LinkRepository,
    val deepr: DeeprImporter,
    val favicons: FaviconStore,
    val ui: app.hodie.data.settings.UiSettings? = null,
    val agenda: app.hodie.data.agenda.AgendaRepository? = null,
    val blocks: app.hodie.data.blocks.BlockRepository? = null,
    val plan: app.hodie.data.blocks.PlanRepository? = null,
    val backup: app.hodie.export.AutoBackup? = null,
    val material: app.hodie.data.tasks.ProjectMaterial? = null,
    val lists: app.hodie.data.tasks.ListRepository? = null,
    val attachments: AttachmentRepository? = null,
)

@Serializable data class AgendaCalendars(val permission: Boolean, val calendars: List<app.hodie.data.agenda.CalendarInfo>)
@Serializable data class HiddenCalendarsRequest(val hidden: List<Long>)

@Serializable data class TodayResponse(
    val date: String,
    val overdue: List<TaskView>,
    val today: List<TaskView>,
    val habits: List<HabitView> = emptyList(),
    val reading: List<BookView> = emptyList(),
    val links: List<LinkView> = emptyList(),
)
@Serializable data class StatusRequest(val status: String)
@Serializable data class RatingRequest(val rating: Double? = null)
@Serializable data class ArchiveRequest(val archived: Boolean = true)
@Serializable data class HiddenRequest(val hidden: Boolean = true)
@Serializable data class CheckRequest(val status: String, val value: Double? = null)
@Serializable data class InboxRequest(val text: String)
@Serializable data class MoveRequest(val module: String)
@Serializable data class DoneRequest(val done: Boolean = true)
@Serializable data class LaterRequest(val later: Boolean = true)
@Serializable data class ListAddRequest(val text: String)
@Serializable data class OnListRequest(val on: Boolean = true)
@Serializable data class MoveStepRequest(val delta: Int)

internal fun Route.dataRoutes(data: PanelData) {
    val tasks = data.tasks

    get("/today") {
        val l = tasks.lists()
        call.respond(TodayResponse(l.date, l.overdue, l.today, data.habits.board().habits.filter { it.showToday }, data.books.shelf().reading, data.links.board().week))
    }

    // ---- Agenda (só leitura, do calendário do Android) ----
    get("/agenda") {
        val agenda = data.agenda ?: return@get call.respond(HttpStatusCode.NotFound)
        call.respond(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { agenda.day() })
    }
    get("/agenda/calendars") {
        val agenda = data.agenda ?: return@get call.respond(HttpStatusCode.NotFound)
        call.respond(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            AgendaCalendars(agenda.day().permission, agenda.calendars())
        })
    }
    put("/agenda/calendars") {
        val agenda = data.agenda ?: return@put call.respond(HttpStatusCode.NotFound)
        agenda.setHidden(call.receive<HiddenCalendarsRequest>().hidden.toSet())
        call.respond(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            AgendaCalendars(true, agenda.calendars())
        })
    }

    // ---- Blocos do dia ----
    get("/blocks") {
        val blocks = data.blocks ?: return@get call.respond(HttpStatusCode.NotFound)
        call.respond(withContext(Dispatchers.IO) { blocks.day() })
    }
    post("/blocks/goal") {
        val blocks = data.blocks ?: return@post call.respond(HttpStatusCode.NotFound)
        val body = call.receive<app.hodie.data.blocks.GoalBump>()
        call.respond(withContext(Dispatchers.IO) { blocks.bump(body) })
    }
    get("/blocks/rules") {
        val blocks = data.blocks ?: return@get call.respond(HttpStatusCode.NotFound)
        call.respond(withContext(Dispatchers.IO) { blocks.settings() })
    }
    put("/blocks/rules/{key}") {
        val blocks = data.blocks ?: return@put call.respond(HttpStatusCode.NotFound)
        val key = call.parameters["key"].orEmpty()
        val body = call.receive<app.hodie.data.blocks.RuleInput>()
        call.respond(withContext(Dispatchers.IO) { blocks.setRule(key, body) })
    }

    // ---- Planejar o dia ----
    get("/plan") {
        val plan = data.plan ?: return@get call.respond(HttpStatusCode.NotFound)
        call.respond(withContext(Dispatchers.IO) { plan.day() })
    }
    post("/plan/task") {
        val plan = data.plan ?: return@post call.respond(HttpStatusCode.NotFound)
        val body = call.receive<app.hodie.data.blocks.PlanTaskRequest>()
        call.respond(withContext(Dispatchers.IO) { plan.task(body) })
    }
    post("/plan/new") {
        val plan = data.plan ?: return@post call.respond(HttpStatusCode.NotFound)
        val body = call.receive<app.hodie.data.blocks.PlanNewTask>()
        call.respond(withContext(Dispatchers.IO) { plan.newTask(body) })
    }
    put("/plan/goal") {
        val plan = data.plan ?: return@put call.respond(HttpStatusCode.NotFound)
        val body = call.receive<app.hodie.data.blocks.PlanGoalRequest>()
        call.respond(withContext(Dispatchers.IO) { plan.goal(body) })
    }
    post("/plan/done") {
        val plan = data.plan ?: return@post call.respond(HttpStatusCode.NotFound)
        val body = call.receive<app.hodie.data.blocks.PlanDone>()
        call.respond(withContext(Dispatchers.IO) { plan.done(body) })
    }

    // ---- Aparência ----
    // Backup automático: a pasta só se escolhe no celular; aqui, ver como está e fazer agora.
    get("/backup") {
        val b = data.backup ?: return@get call.respond(app.hodie.export.BackupStatus())
        call.respond(b.status())
    }
    post("/backup/run") {
        val b = data.backup ?: throw NoSuchElementException()
        call.respond(b.run(force = true))
    }
    get("/settings/ui") { call.respond(data.ui?.prefs?.value ?: app.hodie.data.settings.UiPrefs()) }
    put("/settings/ui") {
        val ui = data.ui ?: return@put call.respond(HttpStatusCode.NotFound)
        call.respond(ui.update(call.receive<app.hodie.data.settings.UiPrefs>()))
    }

    // ---- Inbox ----
    get("/inbox/preview") {
        val item = data.inbox.preview(call.request.queryParameters["text"].orEmpty())
            ?: return@get call.respond(HttpStatusCode.NoContent)
        call.respond(item)
    }
    post("/inbox") {
        call.respond(data.inbox.capture(call.receive<InboxRequest>().text, Capture.ORIGIN_WEB))
    }
    post("/inbox/{id}/move") {
        call.respond(data.inbox.move(call.id(), call.receive<MoveRequest>().module))
    }
    delete("/inbox/{id}") {
        data.inbox.undo(call.id())
        call.respond(HttpStatusCode.NoContent)
    }

    // ---- Tasks ----
    get("/tasks") { call.respond(tasks.lists()) }
    get("/tasks/tags") { call.respond(tasks.tags()) }
    get("/tasks/{id}") { call.respond(tasks.get(call.id()) ?: throw NoSuchElementException()) }
    post("/tasks") { call.respond(HttpStatusCode.Created, tasks.create(call.receive<TaskInput>())) }
    put("/tasks/{id}") {
        call.respond(tasks.update(call.id(), call.receive<TaskInput>()) ?: throw NoSuchElementException())
    }
    post("/tasks/{id}/done") {
        call.respond(tasks.setDone(call.id(), call.receive<DoneRequest>().done) ?: throw NoSuchElementException())
    }
    post("/tasks/{id}/later") {
        call.respond(tasks.setLater(call.id(), call.receive<LaterRequest>().later) ?: throw NoSuchElementException())
    }
    delete("/tasks/{id}") {
        if (!tasks.delete(call.id())) throw NoSuchElementException()
        call.respond(HttpStatusCode.NoContent)
    }
    post("/tasks/{id}/move") {
        if (!tasks.move(call.id(), call.receive<MoveStepRequest>().delta)) throw NoSuchElementException()
        call.respond(tasks.lists())
    }

    // ---- Anexos ---- (o corpo é o arquivo; o nome vai em ?name=)
    post("/tasks/{id}/attachments") {
        val files = data.attachments ?: throw NoSuchElementException()
        val name = call.request.queryParameters["name"].orEmpty()
        val added = call.receiveStream().use { files.add(call.id(), name, call.request.headers[HttpHeaders.ContentType], it) }
        call.respond(HttpStatusCode.Created, added)
    }
    get("/attachments/{id}") {
        val (a, file) = data.attachments?.open(call.id()) ?: throw NoSuchElementException()
        // Abrir no navegador só o que não roda script: um .html ou .svg anexado teria acesso ao painel.
        val inline = a.mime in INLINE
        val name = java.net.URLEncoder.encode(a.name, "UTF-8").replace("+", "%20")
        call.response.header(HttpHeaders.ContentDisposition, "${if (inline) "inline" else "attachment"}; filename*=UTF-8''$name")
        call.response.header("X-Content-Type-Options", "nosniff")
        call.response.header(HttpHeaders.CacheControl, "private, no-cache")
        val type = if (!inline) ContentType.Application.OctetStream else ContentType.parse(a.mime).let { if (it.match(ContentType.Text.Plain)) it.withCharset(Charsets.UTF_8) else it }
        call.respond(LocalFileContent(file, type))
    }
    delete("/attachments/{id}") {
        if (data.attachments?.delete(call.id()) != true) throw NoSuchElementException()
        call.respond(HttpStatusCode.NoContent)
    }

    // ---- Listas ---- (criar, renomear e apagar a lista, e marcar ou apagar um item, são os de /tasks)
    post("/lists/{id}/items") {
        val lists = data.lists ?: throw NoSuchElementException()
        lists.add(call.id(), call.receive<ListAddRequest>().text)
        call.respond(tasks.get(call.id()) ?: throw NoSuchElementException())
    }
    post("/lists/{id}/clear") {
        val lists = data.lists ?: throw NoSuchElementException()
        lists.clearBought(call.id())
        call.respond(tasks.get(call.id()) ?: throw NoSuchElementException())
    }
    put("/lists/items/{id}") {
        val lists = data.lists ?: throw NoSuchElementException()
        lists.edit(call.id(), call.receive<app.hodie.data.tasks.ItemInput>())
        call.respond(tasks.get(call.id()) ?: throw NoSuchElementException())
    }
    post("/lists/items/{id}/onlist") {
        val lists = data.lists ?: throw NoSuchElementException()
        lists.setOnList(call.id(), call.receive<OnListRequest>().on)
        call.respond(tasks.get(call.id()) ?: throw NoSuchElementException())
    }

    // ---- Material do projeto ----
    get("/tasks/{id}/material") {
        val m = data.material ?: throw NoSuchElementException()
        call.respond(m.get(call.id()))
    }
    post("/tasks/{id}/material/links") {
        val m = data.material ?: throw NoSuchElementException()
        call.respond(m.addLink(call.id(), call.receive<app.hodie.data.tasks.MaterialLinkRequest>()))
    }
    delete("/tasks/{id}/material/links/{item}") {
        val m = data.material ?: throw NoSuchElementException()
        call.respond(m.removeLink(call.id(), call.item()))
    }
    post("/tasks/{id}/material/books") {
        val m = data.material ?: throw NoSuchElementException()
        call.respond(m.addBook(call.id(), call.receive<app.hodie.data.tasks.MaterialBookRequest>()))
    }
    delete("/tasks/{id}/material/books/{item}") {
        val m = data.material ?: throw NoSuchElementException()
        call.respond(m.removeBook(call.id(), call.item()))
    }

    // ---- Hábitos ----
    val habits = data.habits
    get("/habits") { call.respond(habits.board()) }
    get("/habits/{id}") {
        call.respond(habits.detail(call.id()) ?: throw NoSuchElementException())
    }
    post("/habits") { call.respond(HttpStatusCode.Created, habits.create(call.receive<HabitInput>())) }
    put("/habits/{id}") {
        call.respond(habits.update(call.id(), call.receive<HabitInput>()) ?: throw NoSuchElementException())
    }
    post("/habits/{id}/archive") {
        call.respond(habits.setArchived(call.id(), call.receive<ArchiveRequest>().archived) ?: throw NoSuchElementException())
    }
    post("/habits/{id}/hidden") {
        call.respond(habits.setHidden(call.id(), call.receive<HiddenRequest>().hidden) ?: throw NoSuchElementException())
    }
    delete("/habits/{id}") {
        if (!habits.delete(call.id())) throw NoSuchElementException()
        call.respond(HttpStatusCode.NoContent)
    }
    put("/habits/{id}/checks/{date}") {
        val body = call.receive<CheckRequest>()
        call.respond(habits.mark(call.id(), call.date(), body.status, body.value) ?: throw NoSuchElementException())
    }
    delete("/habits/{id}/checks/{date}") {
        call.respond(habits.mark(call.id(), call.date(), null) ?: throw NoSuchElementException())
    }

    // ---- Livros ----
    val books = data.books
    get("/books") { call.respond(books.shelf()) }
    get("/books/tags") { call.respond(books.tags()) }
    get("/books/{id}") { call.respond(books.get(call.id()) ?: throw NoSuchElementException()) }
    post("/books") { call.respond(HttpStatusCode.Created, books.create(call.receive<BookInput>())) }
    put("/books/{id}") {
        call.respond(books.update(call.id(), call.receive<BookInput>()) ?: throw NoSuchElementException())
    }
    delete("/books/{id}") {
        if (!books.delete(call.id())) throw NoSuchElementException()
        call.respond(HttpStatusCode.NoContent)
    }
    post("/books/{id}/status") {
        call.respond(books.setStatus(call.id(), call.receive<StatusRequest>().status) ?: throw NoSuchElementException())
    }
    put("/books/{id}/rating") {
        call.respond(books.setRating(call.id(), call.receive<RatingRequest>().rating) ?: throw NoSuchElementException())
    }
    get("/books/{id}/cover") {
        val f = books.cover(call.id()) ?: throw NoSuchElementException()
        // O endereço leva ?v=<versão>: pode guardar à vontade.
        call.response.header(HttpHeaders.CacheControl, "private, max-age=31536000, immutable")
        val bytes = withContext(Dispatchers.IO) { f.readBytes() }
        call.respondBytes(bytes, ContentType.parse(BookRepository.contentType(f.name)))
    }
    put("/books/{id}/cover") {
        val bytes = withContext(Dispatchers.IO) { call.receiveBytes(limit = BookRepository.MAX_COVER) }
        call.respond(withContext(Dispatchers.IO) { books.setCover(call.id(), bytes) } ?: throw NoSuchElementException())
    }
    delete("/books/{id}/cover") {
        call.respond(books.removeCover(call.id()) ?: throw NoSuchElementException())
    }

    // ---- Links ----
    val links = data.links
    get("/links") { call.respond(links.board()) }
    get("/links/tags") { call.respond(links.tags()) }
    get("/links/{id}") { call.respond(links.get(call.id()) ?: throw NoSuchElementException()) }
    post("/links") { call.respond(HttpStatusCode.Created, links.create(call.receive<LinkInput>())) }
    put("/links/{id}") {
        call.respond(links.update(call.id(), call.receive<LinkInput>()) ?: throw NoSuchElementException())
    }
    post("/links/{id}/archive") {
        call.respond(links.setArchived(call.id(), call.receive<ArchiveRequest>().archived) ?: throw NoSuchElementException())
    }
    delete("/links/{id}") {
        if (!links.delete(call.id())) throw NoSuchElementException()
        call.respond(HttpStatusCode.NoContent)
    }
    get("/favicons/{domain}") {
        val f = data.favicons.file(call.parameters["domain"].orEmpty()) ?: throw NoSuchElementException()
        call.response.header(HttpHeaders.CacheControl, "private, max-age=604800")
        val bytes = withContext(Dispatchers.IO) { f.readBytes() }
        call.respondBytes(bytes, ContentType.parse(FaviconStore.contentType(f)))
    }

    // ---- Importação ----
    post("/import/tasks-org") {
        val json = withContext(Dispatchers.IO) { call.receiveText(limit = 50_000_000) }
        call.respond(data.tasksOrg.import(json, tasks))
    }
    post("/import/loop") {
        val bytes = withContext(Dispatchers.IO) { call.receiveBytes(limit = 50_000_000) }
        call.respond(withContext(Dispatchers.IO) { data.loop.import(bytes, data.tmpDir) })
    }
    post("/import/deepr") {
        val text = withContext(Dispatchers.IO) { call.receiveText(limit = 20_000_000) }
        call.respond(data.deepr.import(text))
    }
    post("/import/openreads") {
        val bytes = withContext(Dispatchers.IO) { call.receiveBytes(limit = 100_000_000) }
        call.respond(withContext(Dispatchers.IO) { data.openReads.import(bytes) })
    }
}

private val INLINE = setOf("image/png", "image/jpeg", "image/gif", "image/webp", "application/pdf", "text/plain")

private fun ApplicationCall.id(): Long =
    parameters["id"]?.toLongOrNull() ?: throw BadInput("id inválido")

private fun ApplicationCall.item(): Long =
    parameters["item"]?.toLongOrNull() ?: throw BadInput("id inválido")

private fun ApplicationCall.date(): String = parameters["date"] ?: throw BadInput("data inválida")

private suspend fun ApplicationCall.receiveText(limit: Int): String = receiveBytes(limit).toString(Charsets.UTF_8)

private suspend fun ApplicationCall.receiveBytes(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    receiveStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (out.size() + n > limit) throw BadInput("Arquivo grande demais (máx. ${limit / 1_000_000} MB).")
            out.write(buffer, 0, n)
        }
    }
    return out.toByteArray()
}
