package app.personalos.export

import app.personalos.data.db.Setting
import app.personalos.data.tasks.TestDb
import app.personalos.data.tasks.io
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.OutputStream
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class AutoBackupTest {
    private val t = TestDb()
    private val dir: File = java.nio.file.Files.createTempDirectory("auto").toFile()
    private var fail = false
    private var cipher = false
    private var writes = 0

    private class Dir(val dir: File) : BackupFolder {
        override val label = "Backups/hodie"
        override fun names() = dir.list().orEmpty().toList()
        override fun create(name: String): OutputStream = File(dir, name).outputStream()
        override fun delete(name: String) { File(dir, name).delete() }
    }

    private val backup = AutoBackup(
        t.db, folderOf = { Dir(dir) },
        write = { out -> writes++; out.write("zip".toByteArray()); if (fail) error("disco cheio") },
        encrypted = { cipher }, zone = { t.zone }, now = { t.now },
    )

    @After fun close() { t.close(); dir.deleteRecursively() }

    @Test fun desligado_nao_faz_nada(): Unit = io {
        val s = backup.run()
        assertNull(s.folder)
        assertEquals(0, writes)
        Unit
    }

    @Test fun uma_copia_por_dia_e_guarda_sete(): Unit = io {
        File(dir, "outro.zip").writeText("meu") // não é do automático: fica
        var s = backup.setFolder("content://pasta") // ligar já copia
        assertEquals("Backups/hodie", s.folder)
        assertEquals(t.now, s.lastAutoAt)
        assertEquals(1, writes)

        t.now += 3_600_000
        backup.run()
        assertEquals(1, writes) // já fez hoje

        repeat(9) { t.now += 86_400_000; backup.run() }
        s = backup.status()
        assertEquals(10, writes)
        assertEquals(7, s.copies)
        val names = dir.list()!!.sorted()
        assertEquals("hodie-auto-2026-12-06.zip", names.first())
        assertEquals("hodie-auto-2026-12-12.zip", names[6])
        assertTrue("outro.zip" in names)

        backup.run(force = true) // [fazer agora]: troca a de hoje
        assertEquals(11, writes)
        assertEquals(7, backup.status().copies)
        Unit
    }

    @Test fun falha_guarda_o_erro_e_nao_deixa_arquivo_pela_metade(): Unit = io {
        t.db.settings().put(Setting(Setting.AUTO_BACKUP_DIR, "content://pasta"))
        fail = true
        var s = backup.run()
        assertEquals("disco cheio", s.error)
        assertNull(s.lastAutoAt)
        assertEquals(0, dir.list()!!.size)

        fail = false
        s = backup.run() // ainda devida: tenta de novo
        assertNull(s.error)
        assertEquals(1, s.copies)

        s = backup.setFolder(null)
        assertNull(s.folder)
        Unit
    }

    @Test fun cifrado_muda_o_nome_e_fica_um_por_dia(): Unit = io {
        backup.setFolder("content://pasta")
        cipher = true
        val s = backup.run(force = true)
        assertTrue(s.encrypted)
        assertEquals(listOf("hodie-auto-2026-12-03.zip.age"), dir.list()!!.toList()) // a sem cifra de hoje saiu
        t.now += 86_400_000
        backup.run()
        assertEquals(2, backup.status().copies)
        Unit
    }

    @Test fun horario_e_nomes() {
        val z = ZoneOffset.UTC
        assertEquals(t.at("2026-12-04T03:30"), AutoBackup.nextRun(t.at("2026-12-03T10:00"), z))
        assertEquals(t.at("2026-12-03T03:30"), AutoBackup.nextRun(t.at("2026-12-03T01:00"), z))
        assertTrue(AutoBackup.isDue(t.at("2026-12-02T23:59"), t.at("2026-12-03T00:01"), z))
        assertFalse(AutoBackup.isDue(t.at("2026-12-03T00:01"), t.at("2026-12-03T23:59"), z))
        assertFalse(AutoBackup.isOurs("hodie-auto-2026-12-03.zip.bak"))
        assertEquals(listOf("hodie-auto-2026-12-01.zip"), AutoBackup.toDelete(listOf("x.zip", "hodie-auto-2026-12-02.zip", "hodie-auto-2026-12-01.zip"), keep = 1))
    }
}
