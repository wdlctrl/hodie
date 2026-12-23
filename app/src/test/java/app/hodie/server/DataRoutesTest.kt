package app.hodie.server

import app.hodie.data.books.OpenReadsImporter
import app.hodie.data.habits.LoopImporter
import app.hodie.data.links.DeeprImporter
import app.hodie.data.links.FaviconStore
import app.hodie.data.inbox.InboxService
import app.hodie.data.tasks.TasksOrgImporter
import app.hodie.data.tasks.TestDb
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DataRoutesTest {
    private val t = TestDb()
    private val pairing = PairingManager(t.db.pairedBrowsers())

    @After fun close() = t.close()

    private fun test(block: suspend ApplicationTestBuilder.(cookie: String) -> Unit) = testApplication {
        application {
            panelModule(
                pairing = pairing,
                restore = RestoreManager(NoRestore, File("build/tmp"), CoroutineScope(Dispatchers.Unconfined)),
                exportFileName = { "x.zip" },
                writeExport = {},
                readAsset = { null },
                data = PanelData(
                    t.tasks, InboxService(t.db, t.tasks, t.lists, now = { t.now }), TasksOrgImporter(t.db, now = { t.now }, zone = t.zone),
                    t.habits, LoopImporter(t.db, now = { t.now }), File("build/tmp/import"),
                    t.books, OpenReadsImporter(t.db, t.coversDir, now = { t.now }, zone = { t.zone }),
                    t.links, DeeprImporter(t.db, now = { t.now }, zone = { t.zone }), FaviconStore(File(t.coversDir, "favicons")),
                    lists = t.lists, backup = backup, attachments = t.attachments,
                ),
            )
        }
        val id = obj(client.post("/api/auth/pair").bodyAsText())["id"]!!.jsonPrimitive.content
        pairing.approve(id)
        val set = client.get("/api/auth/pair/$id").headers[HttpHeaders.SetCookie]!!
        block("${PairingManager.COOKIE}=" + set.substringAfter("${PairingManager.COOKIE}=").substringBefore(';'))
    }

    private val backupDir = java.nio.file.Files.createTempDirectory("copias").toFile()
    private val backup = app.hodie.export.AutoBackup(
        t.db,
        folderOf = {
            object : app.hodie.export.BackupFolder {
                override val label = "Backups/hodie"
                override fun names() = backupDir.list().orEmpty().toList()
                override fun create(name: String) = File(backupDir, name).outputStream()
                override fun delete(name: String) { File(backupDir, name).delete() }
            }
        },
        write = { it.write("zip".toByteArray()) }, zone = { t.zone }, now = { t.now },
    )

    @Test fun `backup pelo painel mostra o estado e faz a cópia na hora`() = test { cookie ->
        suspend fun status() = obj(client.get("/api/backup") { header(HttpHeaders.Cookie, cookie) }.bodyAsText())
        suspend fun run() = client.post("/api/backup/run") { header(HttpHeaders.Cookie, cookie) }
        try {
            // Desligado: rodar não cria nada (a pasta só se escolhe no celular).
            assertEquals(HttpStatusCode.OK, run().status)
            assertEquals(0, backupDir.list()!!.size)
            t.db.settings().put(app.hodie.data.db.Setting(app.hodie.data.db.Setting.AUTO_BACKUP_DIR, "content://pasta"))
            assertEquals("Backups/hodie", status().str("folder"))
            assertEquals("0", status().str("copies"))
            assertEquals("1", obj(run().bodyAsText()).str("copies"))
            assertEquals(listOf("hodie-auto-2026-12-03.zip"), backupDir.list()!!.toList())
            assertEquals(t.now.toString(), status().str("lastAutoAt"))
            assertEquals(HttpStatusCode.Unauthorized, client.get("/api/backup").status)
            assertEquals(HttpStatusCode.Unauthorized, client.post("/api/backup/run").status)
        } finally { backupDir.deleteRecursively() }
    }

    private object NoRestore : app.hodie.export.BackupRestorer {
        override suspend fun inspect(zip: File) = throw app.hodie.export.InvalidBackup("x")
        override suspend fun apply(zip: File) {}
    }

    private fun obj(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject
    private fun JsonObject.str(k: String) = this[k]!!.jsonPrimitive.content

    @Test fun `anexo sobe, abre e sai pelo painel`() = test { cookie ->
        val task = t.tasks.create(app.hodie.data.tasks.TaskInput("Boleto"))
        suspend fun up(name: String, type: ContentType) = client.post("/api/tasks/${task.id}/attachments") {
            header(HttpHeaders.Cookie, cookie); url.parameters.append("name", name); contentType(type); setBody("conteúdo".toByteArray())
        }
        val pdf = up("conta março.pdf", ContentType.Application.Pdf)
        assertEquals(HttpStatusCode.Created, pdf.status)
        val id = obj(pdf.bodyAsText()).str("id")
        val got = client.get("/api/attachments/$id") { header(HttpHeaders.Cookie, cookie) }
        assertEquals("conteúdo", got.readRawBytes().decodeToString())
        assertEquals("application/pdf", got.headers[HttpHeaders.ContentType])
        assertEquals("inline; filename*=UTF-8''conta%20mar%C3%A7o.pdf", got.headers[HttpHeaders.ContentDisposition])

        // Página anexada nunca abre dentro do painel: só baixa.
        val html = obj(up("x.html", ContentType.Text.Html).bodyAsText()).str("id")
        val page = client.get("/api/attachments/$html") { header(HttpHeaders.Cookie, cookie) }
        assertEquals("attachment; filename*=UTF-8''x.html", page.headers[HttpHeaders.ContentDisposition])
        assertEquals("application/octet-stream", page.headers[HttpHeaders.ContentType])
        assertEquals("nosniff", page.headers["X-Content-Type-Options"])

        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/attachments/$id").status)
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/attachments/$id") { header(HttpHeaders.Cookie, cookie) }.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/attachments/$id") { header(HttpHeaders.Cookie, cookie) }.status)
    }

    @Test fun dados_exigem_login() = test {
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/today").status)
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/inbox") { contentType(ContentType.Application.Json); setBody("""{"text":"x"}""") }.status)
    }

    @Test fun inbox_hoje_concluir_e_crud() = test { cookie ->
        val cap = client.post("/api/inbox") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json)
            setBody("""{"text":"Pagar luz hoje 16h"}""")
        }
        assertEquals(HttpStatusCode.OK, cap.status)
        val item = obj(cap.bodyAsText())["item"]!!.jsonObject
        assertEquals("task", item.str("module"))
        assertEquals("16:00", item.str("dueTime"))

        val today = obj(client.get("/api/today") { header(HttpHeaders.Cookie, cookie) }.bodyAsText())
        val task = today["today"]!!.jsonArray.single().jsonObject
        assertEquals("Pagar luz", task.str("title"))
        val id = task.str("id")

        val done = client.post("/api/tasks/$id/done") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json); setBody("""{"done":true}""")
        }
        assertEquals(HttpStatusCode.OK, done.status)

        val created = client.post("/api/tasks") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json)
            setBody("""{"title":"Conta de água","dueDate":"2026-12-10","recurrence":"FREQ=MONTHLY;BYMONTHDAY=10","remind":true,"tags":["contas"]}""")
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val newId = obj(created.bodyAsText()).str("id")
        assertEquals("Todo mês, dia 10", obj(created.bodyAsText()).str("recurrenceLabel"))

        val edited = client.put("/api/tasks/$newId") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json); setBody("""{"title":"Conta de água (Sabesp)"}""")
        }
        assertEquals("Conta de água (Sabesp)", obj(edited.bodyAsText()).str("title"))
        assertEquals(HttpStatusCode.NoContent, client.delete("/api/tasks/$newId") { header(HttpHeaders.Cookie, cookie) }.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/tasks/$newId") { header(HttpHeaders.Cookie, cookie) }.status)
    }

    @Test fun erros_viram_400_com_mensagem() = test { cookie ->
        val bad = client.post("/api/tasks") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json); setBody("""{"title":"  "}""")
        }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        assertEquals("A tarefa precisa de um título.", obj(bad.bodyAsText()).str("error"))
        val junk = client.post("/api/tasks") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json); setBody("{")
        }
        assertEquals(HttpStatusCode.BadRequest, junk.status)
        val imp = client.post("/api/import/tasks-org") { header(HttpHeaders.Cookie, cookie); setBody("{}") }
        assertEquals(HttpStatusCode.BadRequest, imp.status)
    }

    @Test fun previa_da_inbox() = test { cookie ->
        val r = client.get("/api/inbox/preview?text=l%3A%20Duna") { header(HttpHeaders.Cookie, cookie) }
        assertEquals("book", obj(r.bodyAsText()).str("module"))
        assertEquals(HttpStatusCode.NoContent, client.get("/api/inbox/preview?text=") { header(HttpHeaders.Cookie, cookie) }.status)
    }

    @Test fun habitos_marcar_e_hoje() = test { cookie ->
        val created = client.post("/api/habits") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json)
            setBody("""{"name":"Ler 20 min"}""")
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val id = obj(created.bodyAsText()).str("id")
        val marked = client.put("/api/habits/$id/checks/2026-12-03") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json)
            setBody("""{"status":"done"}""")
        }
        assertEquals("true", obj(marked.bodyAsText()).str("doneToday"))
        val today = obj(client.get("/api/today") { header(HttpHeaders.Cookie, cookie) }.bodyAsText())
        assertEquals(1, today["habits"]!!.jsonArray.size)
        val future = client.put("/api/habits/$id/checks/2026-12-04") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json)
            setBody("""{"status":"done"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, future.status)
        val detail = obj(client.get("/api/habits/$id") { header(HttpHeaders.Cookie, cookie) }.bodyAsText())
        assertEquals(1, detail["streaks"]!!.jsonArray.size)
        val bad = client.post("/api/import/loop") { header(HttpHeaders.Cookie, cookie); setBody("não é sqlite".repeat(20)) }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
    }

    @Test fun livros_status_capa_e_hoje() = test { cookie ->
        val created = client.post("/api/books") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json)
            setBody("""{"title":"Livro de exemplo","author":"Autora"}""")
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val id = obj(created.bodyAsText()).str("id")
        val started = client.post("/api/books/$id/status") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json)
            setBody("""{"status":"reading"}""")
        }
        assertEquals("2026-12-03", obj(started.bodyAsText()).str("startedDate"))
        val today = obj(client.get("/api/today") { header(HttpHeaders.Cookie, cookie) }.bodyAsText())
        assertEquals(1, today["reading"]!!.jsonArray.size)

        assertEquals(HttpStatusCode.NotFound, client.get("/api/books/$id/cover") { header(HttpHeaders.Cookie, cookie) }.status)
        val notImage = client.put("/api/books/$id/cover") { header(HttpHeaders.Cookie, cookie); setBody("texto") }
        assertEquals(HttpStatusCode.BadRequest, notImage.status)
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
        val withCover = client.put("/api/books/$id/cover") { header(HttpHeaders.Cookie, cookie); setBody(jpg) }
        assertEquals(HttpStatusCode.OK, withCover.status)
        val img = client.get("/api/books/$id/cover") { header(HttpHeaders.Cookie, cookie) }
        assertEquals(ContentType.Image.JPEG, img.contentType()?.withoutParameters())
        assertEquals(jpg.toList(), img.readRawBytes().toList())
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/books/$id/cover").status)

        val shelf = obj(client.get("/api/books") { header(HttpHeaders.Cookie, cookie) }.bodyAsText())
        assertEquals(1, shelf["reading"]!!.jsonArray.size)
        val bad = client.post("/api/import/openreads") { header(HttpHeaders.Cookie, cookie); setBody("não é zip") }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
    }

    @Test fun links_criar_arquivar_e_hoje() = test { cookie ->
        val created = client.post("/api/links") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json)
            setBody("""{"url":"example.com/post?utm_source=x","tags":["ler"]}""")
        }
        assertEquals(HttpStatusCode.Created, created.status)
        val link = obj(created.bodyAsText())
        assertEquals("https://example.com/post", link.str("url"))
        val id = link.str("id")
        val today = obj(client.get("/api/today") { header(HttpHeaders.Cookie, cookie) }.bodyAsText())
        assertEquals(1, today["links"]!!.jsonArray.size)
        val archived = client.post("/api/links/$id/archive") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json)
            setBody("""{"archived":true}""")
        }
        assertEquals("archived", obj(archived.bodyAsText()).str("status"))
        val board = obj(client.get("/api/links") { header(HttpHeaders.Cookie, cookie) }.bodyAsText())
        assertEquals(1, board["archived"]!!.jsonArray.size)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/favicons/example.com") { header(HttpHeaders.Cookie, cookie) }.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/api/favicons/..%2Fx") { header(HttpHeaders.Cookie, cookie) }.status)
        val bad = client.post("/api/import/deepr") { header(HttpHeaders.Cookie, cookie); setBody("a,b\n1,2") }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
    }

    @Test fun listas_pela_api() = test { cookie ->
        suspend fun send(path: String, body: String) = client.post(path) {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json); setBody(body)
        }
        val id = obj(send("/api/tasks", """{"title":"mercado","kind":"list"}""").bodyAsText()).str("id")
        val l = obj(send("/api/lists/$id/items", """{"text":"leite 2, pão"}""").bodyAsText())
        val leite = l["subtasks"]!!.jsonArray[0].jsonObject
        assertEquals("2", leite.str("quantity"))
        send("/api/tasks/${leite.str("id")}/done", """{"done":true}""")
        val c = obj(send("/api/lists/$id/clear", "{}").bodyAsText())
        assertEquals(1, c["subtasks"]!!.jsonArray.size)
        assertEquals("leite", c["history"]!!.jsonArray.single().jsonObject.str("title"))
        assertEquals(HttpStatusCode.OK, send("/api/lists/items/${leite.str("id")}/onlist", """{"on":true}""").status)
        val put = client.put("/api/lists/items/${leite.str("id")}") {
            header(HttpHeaders.Cookie, cookie); contentType(ContentType.Application.Json); setBody("""{"name":"leite","url":"javascript://x"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, put.status)
        assertEquals(HttpStatusCode.NotFound, send("/api/lists/999/items", """{"text":"x"}""").status)
        val lists = obj(client.get("/api/tasks") { header(HttpHeaders.Cookie, cookie) }.bodyAsText())
        assertEquals(2, lists["lists"]!!.jsonArray.single().jsonObject["subtasks"]!!.jsonArray.size)
        assertEquals(0, lists["backlog"]!!.jsonArray.size)
    }
}
