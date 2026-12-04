package app.personalos.data.habits

import android.database.sqlite.SQLiteDatabase
import app.personalos.data.db.Habit
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TestDb
import app.personalos.data.tasks.io
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class LoopImporterTest {
    private val t = TestDb()
    private val importer = LoopImporter(t.db, now = { t.now })
    private val tmp = File("build/tmp/loop-test").apply { mkdirs() }

    @After fun close() = t.close()

    private fun ms(d: String) = LocalDate.parse(d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    /** Um backup com o esquema do Loop (user_version 25), com dados de exemplo. */
    private fun loopDb(extra: (SQLiteDatabase) -> Unit = {}): ByteArray {
        val f = File(tmp, "fake-${System.nanoTime()}.db")
        SQLiteDatabase.openOrCreateDatabase(f, null).use { db ->
            db.execSQL("CREATE TABLE Habits ( id integer primary key autoincrement, archived integer, color integer, description text, freq_den integer, freq_num integer, highlight integer, name text, position integer, reminder_hour integer, reminder_min integer , reminder_days integer not null default 127, type integer not null default 0, target_type integer not null default 0, target_value real not null default 0, unit text not null default \"\", question text, uuid text)")
            db.execSQL("CREATE TABLE Repetitions ( id integer primary key autoincrement, habit integer not null references habits(id), timestamp integer not null, value integer not null, notes text)")
            db.execSQL("INSERT INTO Habits VALUES (1, 0, 11, '', 1, 1, 0, 'Ler', 0, NULL, NULL, 127, 0, 0, 0, '', 'Leu hoje?', 'u-ler')")
            db.execSQL("INSERT INTO Habits VALUES (2, 0, 7, '', 1, 1, 0, 'Água', 1, 21, 30, 127, 1, 0, 8, 'copos', '', 'u-agua')")
            db.execSQL("INSERT INTO Habits VALUES (3, 1, 0, '', 7, 3, 0, 'Correr', 2, NULL, NULL, 127, 0, 0, 0, '', NULL, 'u-correr')")
            for ((h, d, v) in listOf(
                Triple(1, "2026-12-01", 2), Triple(1, "2026-12-02", 1), Triple(1, "2026-11-30", 3), Triple(1, "2026-11-29", 0),
                Triple(2, "2026-12-02", 8500), Triple(3, "2026-01-05", 2), Triple(9, "2026-12-01", 2),
            )) db.execSQL("INSERT INTO Repetitions (habit, timestamp, value) VALUES ($h, ${ms(d)}, $v)")
            extra(db)
        }
        return f.readBytes().also { f.delete() }
    }

    @Test fun importa_e_mapeia() {
        val r = io { importer.import(loopDb(), tmp) }
        assertEquals(LoopImportReport(created = 3, updated = 0, archived = 1, checks = 5, skipped = 2), r)
        val habits = io { t.db.habits().all() }
        val ler = habits.first { it.name == "Ler" }
        assertEquals("Leu hoje?", ler.description)
        assertEquals("#1976D2", ler.color)
        assertEquals(ms("2026-11-30"), ler.createdAt)
        val agua = habits.first { it.name == "Água" }
        assertEquals(Habit.KIND_NUMERIC, agua.kind)
        assertEquals(8.0, agua.targetValue!!, 0.0)
        assertEquals("copos", agua.targetUnit)
        assertEquals("21:30", agua.reminderTime)
        assertNull(agua.description)
        val correr = habits.first { it.name == "Correr" }
        assertNotNull(correr.archivedAt)
        assertEquals(3, correr.freqNum); assertEquals(7, correr.freqDen)

        val checks = io { t.db.habits().checks(ler.id) }.associate { it.date to it.status }
        assertEquals(mapOf("2026-12-01" to "done", "2026-12-02" to "done", "2026-11-30" to "skip"), checks)
        assertEquals(8.5, io { t.db.habits().checks(agua.id) }.single().value!!, 0.0)
        assertEquals(2, io { t.habits.get(ler.id) }!!.streak)
    }

    @Test fun reimportar_atualiza_sem_duplicar() {
        io { importer.import(loopDb(), tmp) }
        val ler = io { t.db.habits().all() }.first { it.name == "Ler" }
        io { t.habits.mark(ler.id, "2026-12-03", "done") } // marcado só aqui
        val again = io {
            importer.import(loopDb { it.execSQL("UPDATE Habits SET name = 'Ler 20 min' WHERE id = 1") }, tmp)
        }
        assertEquals(0, again.created)
        assertEquals(3, again.updated)
        val all = io { t.db.habits().all() }
        assertEquals(3, all.size)
        assertEquals("Ler 20 min", all.first { it.id == ler.id }.name)
        assertEquals(4, io { t.db.habits().checks(ler.id) }.size)
    }

    @Test fun arquivo_errado() {
        try { io { importer.import("{}".repeat(100).toByteArray(), tmp) }; fail() } catch (_: BadInput) {}
        val notLoop = File(tmp, "other.db")
        SQLiteDatabase.openOrCreateDatabase(notLoop, null).use { it.execSQL("CREATE TABLE x (a)") }
        try { io { importer.import(notLoop.readBytes(), tmp) }; fail() } catch (_: BadInput) {}
        notLoop.delete()
    }

    /** O backup real em arqivs/ (fora do repositório); pula se não estiver na máquina. Só confere contagens. */
    @Test fun backup_real_do_loop() {
        val file = File("../arqivs/Loop Habits Backup.db")
        assumeTrue(file.exists())
        val r = io { importer.import(file.readBytes(), tmp) }
        assertEquals(7, r.created)
        assertEquals(3, r.archived)
        assertEquals(365, r.checks)
        assertEquals(6, r.skipped)
        assertEquals(7, io { importer.import(file.readBytes(), tmp) }.updated)
        assertEquals(365, io { t.db.habits().allChecks() }.size)
        io { t.habits.board() } // monta sem erro com o histórico real
    }
}
