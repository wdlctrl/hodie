package app.personalos.server

import app.personalos.data.db.PairedBrowser
import app.personalos.data.db.PairedBrowserDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PairingManagerTest {

    private class FakeDao : PairedBrowserDao {
        val rows = mutableListOf<PairedBrowser>()
        override suspend fun insert(browser: PairedBrowser): Long {
            rows += browser.copy(id = rows.size + 1L); return rows.size.toLong()
        }
        override suspend fun findActive(hash: String) = rows.firstOrNull { it.tokenHash == hash && it.revokedAt == null }
        override suspend fun touch(id: Long, now: Long) {
            rows.replaceAll { if (it.id == id) it.copy(lastSeenAt = now) else it }
        }
        override suspend fun revoke(id: Long, now: Long) {
            rows.replaceAll { if (it.id == id) it.copy(revokedAt = now) else it }
        }
        override fun observeActive(): Flow<List<PairedBrowser>> = flowOf(rows)
    }

    private val day = 24 * 3600 * 1000L
    private var now = 100 * day
    private val dao = FakeDao()
    private val pairing = PairingManager(dao) { now }

    private fun browser(lastSeenAt: Long) = dao.rows.add(
        PairedBrowser(id = 1, name = "Firefox", tokenHash = PairingManager.hash("t"), createdAt = 0, lastSeenAt = lastSeenAt),
    )

    @Test
    fun `navegador usado recentemente continua pareado e é atualizado`() = runTest {
        browser(lastSeenAt = now - 89 * day)
        assertNotNull(pairing.authenticate("t"))
        assertEquals(now, dao.rows.single().lastSeenAt)
    }

    @Test
    fun `navegador sem uso há mais de 90 dias é revogado`() = runTest {
        browser(lastSeenAt = now - 91 * day)
        assertNull(pairing.authenticate("t"))
        assertEquals(now, dao.rows.single().revokedAt)
        assertNull(pairing.authenticate("t"))
    }
}
