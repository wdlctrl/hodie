package app.personalos.server

import app.personalos.export.BackupRestorer
import app.personalos.export.BackupSummary
import app.personalos.export.InvalidBackup
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class RestoreManagerTest {

    @get:Rule val tmp = TemporaryFolder()

    private class FakeRestorer : BackupRestorer {
        val applied = mutableListOf<String>()
        var failApply: String? = null
        override suspend fun inspect(zip: File): BackupSummary {
            if (zip.readText() != "ok") throw InvalidBackup("arquivo inválido")
            return BackupSummary(exportedAt = "2026-12-03T10:00:00Z", schemaVersion = 1, counts = mapOf("tasks" to 2))
        }
        override suspend fun apply(zip: File) {
            failApply?.let { throw IllegalStateException(it) }
            applied += zip.readText()
        }
    }

    private var now = 1_000L
    private val restorer = FakeRestorer()

    private fun TestScope.manager() = RestoreManager(
        restorer = restorer,
        workDir = tmp.root,
        scope = this,
        clock = { now },
        io = StandardTestDispatcher(testScheduler),
    )

    private fun uploads() = tmp.root.listFiles().orEmpty().toList()

    @Test
    fun `aprovado restaura e apaga o upload`() = runTest {
        val m = manager()
        val req = m.submit("Firefox") { it.writeText("ok") }
        assertEquals(RestoreManager.Status.PENDING, req.status)
        assertEquals(req, m.pending.value)

        m.approve(req.id)
        assertNull(m.pending.value)
        advanceUntilIdle()

        assertEquals(RestoreManager.Status.DONE, m.poll(req.id)?.status)
        assertEquals(listOf("ok"), restorer.applied)
        assertTrue(uploads().isEmpty())
    }

    @Test
    fun `backup cifrado só segue depois da chave certa no celular`() = runTest {
        val k = app.personalos.export.BackupCrypto.generate()
        val m = manager()
        val req = m.submit("Firefox") { f ->
            app.personalos.export.BackupCrypto.encrypt(f.outputStream(), k.publicKey).use { it.write("ok".toByteArray()) }
        }
        assertTrue(req.encrypted)
        assertNull(req.summary)
        m.approve(req.id) // trancado: aprovar não faz nada
        advanceUntilIdle()
        assertEquals(RestoreManager.Status.PENDING, m.poll(req.id)?.status)

        val error = m.unlock(req.id, app.personalos.export.BackupCrypto.generate().secretKey)
        assertTrue(error!!.contains("não abre"))
        assertTrue(m.pending.value!!.encrypted)

        assertNull(m.unlock(req.id, k.secretKey))
        val open = m.pending.value!!
        assertFalse(open.encrypted)
        assertEquals(2, open.summary!!.counts["tasks"])
        m.approve(req.id)
        advanceUntilIdle()
        assertEquals(RestoreManager.Status.DONE, m.poll(req.id)?.status)
        assertEquals(listOf("ok"), restorer.applied)
        assertTrue(uploads().isEmpty())
    }

    @Test
    fun `recusado não restaura`() = runTest {
        val m = manager()
        val req = m.submit("Firefox") { it.writeText("ok") }
        m.deny(req.id)
        m.approve(req.id) // aprovação depois de recusar não vale
        advanceUntilIdle()
        assertEquals(RestoreManager.Status.DENIED, m.poll(req.id)?.status)
        assertTrue(restorer.applied.isEmpty())
        assertTrue(uploads().isEmpty())
    }

    @Test
    fun `arquivo inválido não vira pedido`() = runTest {
        val m = manager()
        val e = runCatching { m.submit("Firefox") { it.writeText("lixo") } }.exceptionOrNull()
        assertTrue(e is InvalidBackup)
        assertEquals("arquivo inválido", e?.message)
        assertNull(m.pending.value)
        assertTrue(uploads().isEmpty())
    }

    @Test
    fun `pedido expira e não pode mais ser aprovado`() = runTest {
        val m = manager()
        val req = m.submit("Firefox") { it.writeText("ok") }
        now += RestoreManager.TTL_MS + 1
        m.approve(req.id)
        advanceUntilIdle()
        assertEquals(RestoreManager.Status.EXPIRED, m.poll(req.id)?.status)
        assertTrue(restorer.applied.isEmpty())
        assertTrue(uploads().isEmpty())
    }

    @Test
    fun `falha na restauração chega ao navegador`() = runTest {
        restorer.failApply = "disco cheio"
        val m = manager()
        val req = m.submit("Firefox") { it.writeText("ok") }
        m.approve(req.id)
        advanceUntilIdle()
        val polled = m.poll(req.id)!!
        assertEquals(RestoreManager.Status.FAILED, polled.status)
        assertEquals("disco cheio", polled.error)
    }

    @Test
    fun `envio novo descarta o pendente`() = runTest {
        val m = manager()
        val first = m.submit("Firefox") { it.writeText("ok") }
        val second = m.submit("Chrome") { it.writeText("ok") }
        assertFalse(first.file.exists())
        assertNull(m.poll(first.id))
        assertEquals(second, m.pending.value)
    }
}
