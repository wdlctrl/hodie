package app.personalos.data.db

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.test.core.app.ApplicationProvider
import app.personalos.security.MemoryBox
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DbSecurityTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plainHeader = "SQLite format 3\u0000".toByteArray()

    /** "Cifra" de mentira: troca o cabeçalho, para o [DbFiles.state] ver a diferença. */
    private class FakeConverter : DbConverter {
        var fail = false
        val calls = mutableListOf<String>()
        val keys = mutableListOf<String>()
        override fun factory(passphrase: ByteArray): SupportSQLiteOpenHelper.Factory {
            keys += String(passphrase)
            return SupportSQLiteOpenHelper.Factory { error("não usado") }
        }
        override fun encrypt(db: File, passphrase: ByteArray) {
            calls += "encrypt"; keys += String(passphrase)
            if (fail) error("disco cheio")
            db.writeBytes(ByteArray(32) { 7 })
        }
        override fun decrypt(db: File, passphrase: ByteArray) {
            calls += "decrypt"; keys += String(passphrase)
            db.writeBytes("SQLite format 3\u0000resto".toByteArray())
        }
        override fun plainCopy(db: SupportSQLiteDatabase, target: File, passphrase: ByteArray) {}
    }

    private val prefs = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("test-security", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    private val box = MemoryBox()
    private val conv = FakeConverter()
    private val dbFile get() = File(tmp.root, "personal-os.db")
    private val keyFile get() = File(tmp.root, "no_backup/db-key.bin")
    private fun security() = DbSecurity(dbFile, keyFile, prefs, box, conv)

    @Test
    fun `sem pedido, banco sem cifra fica como está`() {
        dbFile.writeBytes(plainHeader)
        val s = security()
        assertNull(s.prepare())
        assertFalse(s.encrypted)
        assertTrue(conv.calls.isEmpty())
    }

    @Test
    fun `pedido liga a cifra na abertura e a senha fica trancada`() {
        dbFile.writeBytes(plainHeader)
        security().request(true)
        val s = security()
        assertNotNull(s.prepare())
        assertTrue(s.encrypted)
        assertEquals(listOf("encrypt"), conv.calls)
        assertEquals(DbFiles.State.ENCRYPTED, DbFiles.state(dbFile))
        val key = box.read(keyFile)!!
        assertEquals(64, key.size)
        assertFalse(keyFile.readBytes().contentEquals(key)) // gravada cifrada
        // A mesma senha na conversão e na abertura, e de novo na próxima vez.
        assertEquals(setOf(String(key)), conv.keys.toSet())
        security().prepare()
        assertEquals(listOf("encrypt"), conv.calls)
        assertArrayEquals(key, box.read(keyFile))
    }

    @Test
    fun `desligar volta o banco sem cifra e apaga a senha`() {
        dbFile.writeBytes(plainHeader)
        security().request(true); security().prepare()
        security().request(false)
        val s = security()
        assertNull(s.prepare())
        assertFalse(s.encrypted)
        assertEquals(listOf("encrypt", "decrypt"), conv.calls)
        assertEquals(DbFiles.State.PLAIN, DbFiles.state(dbFile))
        assertFalse(keyFile.exists())
    }

    @Test
    fun `falha na conversão não muda nada e desfaz o pedido`() {
        dbFile.writeBytes(plainHeader)
        conv.fail = true
        security().request(true)
        val s = security()
        assertNull(s.prepare())
        assertFalse(s.encrypted)
        assertFalse(s.wanted)
        assertEquals("disco cheio", s.lastError)
        assertEquals(DbFiles.State.PLAIN, DbFiles.state(dbFile))
        // não tenta de novo na próxima abertura
        security().prepare()
        assertEquals(listOf("encrypt"), conv.calls)
        security().request(true)
        assertNull(security().lastError)
    }

    @Test
    fun `instalação nova com pedido já nasce cifrada`() {
        security().request(true)
        val s = security()
        assertNotNull(s.prepare())
        assertTrue(s.encrypted)
        assertTrue(conv.calls.isEmpty())
        assertNotNull(box.read(keyFile))
    }

    @Test
    fun `troca de arquivos leva o WAL junto e não deixa sobra`() {
        dbFile.writeBytes(plainHeader)
        File(dbFile.path + "-wal").writeText("wal antigo")
        File(dbFile.path + "-shm").writeText("shm antigo")
        val fresh = File(tmp.root, "novo.db").apply { writeText("novo") }
        DbFiles.replace(dbFile, fresh)
        assertEquals("novo", dbFile.readText())
        assertFalse(fresh.exists())
        assertEquals(listOf("personal-os.db"), tmp.root.list()!!.sorted())
    }

    @Test
    fun `estado pelo cabeçalho`() {
        assertEquals(DbFiles.State.MISSING, DbFiles.state(dbFile))
        dbFile.writeBytes(ByteArray(0))
        assertEquals(DbFiles.State.MISSING, DbFiles.state(dbFile))
        dbFile.writeBytes(plainHeader + ByteArray(100))
        assertEquals(DbFiles.State.PLAIN, DbFiles.state(dbFile))
        dbFile.writeBytes(ByteArray(100) { 3 })
        assertEquals(DbFiles.State.ENCRYPTED, DbFiles.state(dbFile))
    }
}
