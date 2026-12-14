package app.personalos.server

import app.personalos.data.db.PairedBrowser
import app.personalos.data.db.PairedBrowserDao
import app.personalos.export.BackupRestorer
import app.personalos.export.BackupSummary
import app.personalos.export.InvalidBackup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelRoutesTest {

    private class FakeDao : PairedBrowserDao {
        val rows = mutableListOf<PairedBrowser>()
        override suspend fun insert(browser: PairedBrowser): Long {
            rows += browser.copy(id = rows.size + 1L); return rows.size.toLong()
        }
        override suspend fun findActive(hash: String) = rows.firstOrNull { it.tokenHash == hash && it.revokedAt == null }
        override suspend fun touch(id: Long, now: Long) {}
        override suspend fun revoke(id: Long, now: Long) {}
        override fun observeActive(): Flow<List<PairedBrowser>> = flowOf(rows)
    }

    private val pairing = PairingManager(FakeDao())

    private class FakeRestorer : BackupRestorer {
        override suspend fun inspect(zip: File): BackupSummary {
            if (zip.readText() != "zip-valido") throw InvalidBackup("O arquivo não é um .zip.")
            return BackupSummary(exportedAt = null, schemaVersion = 1, counts = mapOf("tasks" to 3))
        }
        override suspend fun apply(zip: File) {}
    }

    @get:Rule val tmp = TemporaryFolder()
    private val restore by lazy { RestoreManager(FakeRestorer(), tmp.root, CoroutineScope(Dispatchers.Unconfined)) }

    private fun panelTest(secure: Boolean = false, block: suspend io.ktor.server.testing.ApplicationTestBuilder.() -> Unit) = testApplication {
        application {
            panelModule(
                pairing = pairing,
                restore = restore,
                exportFileName = { "personal-os-test.zip" },
                writeExport = { it.write("zip".toByteArray()) },
                readAsset = { path -> if (path == "web/index.html") "<html>painel</html>".toByteArray() else null },
                secureCookie = secure,
            )
        }
        block()
    }

    @Test
    fun `em https o cookie da sessão é Secure`() {
        for (secure in listOf(false, true)) panelTest(secure) {
            val id = field(client.post("/api/auth/pair").bodyAsText(), "id")
            pairing.approve(id)
            val cookie = client.get("/api/auth/pair/$id").headers[HttpHeaders.SetCookie]!!
            assertEquals(cookie, secure, cookie.contains("Secure"))
            assertTrue(cookie.contains("HttpOnly"))
        }
    }

    private fun field(body: String, name: String) =
        Json.parseToJsonElement(body).jsonObject.getValue(name).jsonPrimitive.content

    @Test
    fun `pareamento funciona sem login`() = panelTest {
        val start = client.post("/api/auth/pair") { header(HttpHeaders.UserAgent, "Mozilla/5.0 (X11; Linux x86_64) Firefox/140.0") }
        assertEquals(HttpStatusCode.OK, start.status)
        val id = field(start.bodyAsText(), "id")
        assertEquals(6, field(start.bodyAsText(), "code").length)

        val pending = client.get("/api/auth/pair/$id")
        assertEquals("pending", field(pending.bodyAsText(), "status"))

        pairing.approve(id)
        val approved = client.get("/api/auth/pair/$id")
        assertEquals("approved", field(approved.bodyAsText(), "status"))
        val cookie = approved.headers[HttpHeaders.SetCookie]
        assertNotNull(cookie)
        val token = cookie!!.substringAfter("${PairingManager.COOKIE}=").substringBefore(';')

        val status = client.get("/api/status") { header(HttpHeaders.Cookie, "${PairingManager.COOKIE}=$token") }
        assertEquals(HttpStatusCode.OK, status.status)
        assertEquals("personal-os", field(status.bodyAsText(), "app"))
    }

    @Test
    fun `rotas protegidas exigem login`() = panelTest {
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/status").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/export").status)
        val wrong = client.get("/api/export") { header(HttpHeaders.Cookie, "${PairingManager.COOKIE}=invalido") }
        assertEquals(HttpStatusCode.Unauthorized, wrong.status)
    }

    private suspend fun io.ktor.server.testing.ApplicationTestBuilder.pairedCookie(): String {
        val id = field(client.post("/api/auth/pair").bodyAsText(), "id")
        pairing.approve(id)
        val cookie = client.get("/api/auth/pair/$id").headers[HttpHeaders.SetCookie]!!
        return "${PairingManager.COOKIE}=" + cookie.substringAfter("${PairingManager.COOKIE}=").substringBefore(';')
    }

    @Test
    fun `restaurar exige login`() = panelTest {
        assertEquals(HttpStatusCode.Unauthorized, client.post("/api/restore") { setBody("zip-valido") }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/api/restore/qualquer").status)
    }

    @Test
    fun `restaurar valida o arquivo e espera o celular`() = panelTest {
        val cookie = pairedCookie()

        val bad = client.post("/api/restore") { header(HttpHeaders.Cookie, cookie); setBody("lixo") }
        assertEquals(HttpStatusCode.BadRequest, bad.status)
        assertEquals("O arquivo não é um .zip.", field(bad.bodyAsText(), "error"))

        val ok = client.post("/api/restore") { header(HttpHeaders.Cookie, cookie); setBody("zip-valido") }
        assertEquals(HttpStatusCode.OK, ok.status)
        val id = field(ok.bodyAsText(), "id")
        assertTrue(ok.bodyAsText().contains("\"tasks\":3") || ok.bodyAsText().contains("\"tasks\": 3"))

        val poll = client.get("/api/restore/$id") { header(HttpHeaders.Cookie, cookie) }
        assertEquals("pending", field(poll.bodyAsText(), "status"))

        restore.approve(id)
        val done = client.get("/api/restore/$id") { header(HttpHeaders.Cookie, cookie) }
        assertEquals("done", field(done.bodyAsText(), "status"))
    }

    @Test
    fun `painel abre sem login`() = panelTest {
        val res = client.get("/")
        assertEquals(HttpStatusCode.OK, res.status)
        assertTrue(res.bodyAsText().contains("painel"))
    }
}
