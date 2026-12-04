package app.personalos.data.inbox

import app.personalos.data.db.Capture
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TestDb
import app.personalos.data.tasks.io
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class InboxServiceTest {
    private val t = TestDb()
    private val inbox = InboxService(t.db, t.tasks, now = { t.now })
    private val w get() = t.db.openHelper.writableDatabase

    @After fun close() = t.close()

    private fun count(table: String) = w.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }

    @Test fun tarefa_com_data_vai_para_tasks() {
        val r = io { inbox.capture("Pagar boleto amanhã 10h", Capture.ORIGIN_WEB) }
        assertEquals(InboxItem("task", "Pagar boleto", "2026-12-04", "10:00"), r.item)
        val task = io { t.tasks.get(r.targetId) }!!
        assertEquals("2026-12-04", task.dueDate)
        assertEquals(1, count("captures"))
    }

    @Test fun conta_mensal_com_aviso() {
        val r = io { inbox.capture("t: Pagar CC Inter todo dia 7 avisar", Capture.ORIGIN_APP) }
        assertEquals("Todo mês, dia 7", r.item.recurrenceLabel)
        val task = io { t.tasks.get(r.targetId) }!!
        assertEquals("Pagar CC Inter", task.title)
        assertEquals("2026-12-07", task.dueDate)
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=7", task.recurrence)
        assertEquals(true, task.remind)
    }

    @Test fun cada_modulo() {
        assertEquals("book", io { inbox.capture("l: Duna - Frank Herbert", "app") }.item.module)
        assertEquals("habit", io { inbox.capture("h: Alongar", "app") }.item.module)
        val link = io { inbox.capture("https://www.example.com/a ver depois", "share") }.item
        assertEquals(InboxItem("link", "ver depois", url = "https://www.example.com/a", domain = "example.com"), link)
        assertEquals(1, count("books")); assertEquals(1, count("habits")); assertEquals(1, count("links"))
    }

    @Test fun alterar_move_entre_modulos() {
        val r = io { inbox.capture("Sapiens - Harari", "app") }
        assertEquals("task", r.item.module)
        val moved = io { inbox.move(r.captureId, "book") }
        assertEquals(InboxItem("book", "Sapiens", author = "Harari"), moved.item)
        assertNull(io { t.tasks.get(r.targetId) })
        assertEquals(1, count("books"))
        // E volta.
        assertEquals("task", io { inbox.move(r.captureId, "task") }.item.module)
        assertEquals(0, count("books"))
        try { io { inbox.move(r.captureId, "link") }; fail() } catch (e: BadInput) {}
    }

    @Test fun desfazer_nao_apaga_link_que_ja_existia() {
        val first = io { inbox.capture("https://example.com", "web") }
        t.now += 60_000
        val again = io { inbox.capture("https://example.com", "web") }
        assertEquals(first.targetId, again.targetId)
        io { inbox.undo(again.captureId) }
        assertEquals(1, count("links"))
        io { inbox.undo(first.captureId) }
        assertEquals(0, count("links"))
    }

    @Test fun previa_nao_grava_nada() {
        assertEquals("habit", inbox.preview("h: Ler")!!.module)
        assertNull(inbox.preview("   "))
        assertEquals(0, count("captures"))
    }
}
