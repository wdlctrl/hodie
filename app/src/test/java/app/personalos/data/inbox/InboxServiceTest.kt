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
    private val inbox = InboxService(t.db, t.tasks, t.lists, now = { t.now })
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

    private fun open(listId: Long) = io { t.tasks.get(listId) }!!.subtasks.filter { it.completedAt == null }.map { it.title to it.quantity }

    @Test fun lista_padrao_e_lista_com_nome() {
        val r = io { inbox.capture("c: leite 2, pão, café", "app") }
        assertEquals(InboxItem("list", "leite 2, pão, café", list = "mercado"), r.item)
        assertEquals(listOf("leite" to "2", "pão" to null, "café" to null), open(r.targetId))
        val f = io { inbox.capture("c Farmácia: dipirona https://loja.example.com/d", "web") }
        assertEquals("Farmácia", f.item.list)
        // Não virou link: a URL é do item.
        assertEquals(0, count("links"))
        assertEquals("https://loja.example.com/d", io { t.tasks.get(f.targetId) }!!.subtasks.single().url)
        // Renomear a padrão não faz nascer outra "mercado".
        io { t.tasks.update(r.targetId, app.personalos.data.tasks.TaskInput("compras do mês")) }
        assertEquals("compras do mês", io { inbox.capture("c: ovo", "app") }.item.list)
        assertEquals(2, io { t.tasks.lists() }.lists.size)
        try { io { inbox.capture("c: ", "app") }; fail() } catch (e: BadInput) {}
    }

    @Test fun desfazer_devolve_a_lista_como_estava() {
        val first = io { inbox.capture("c: leite 2, pão", "app") }
        val leite = io { t.tasks.get(first.targetId) }!!.subtasks.first()
        io { t.tasks.setDone(leite.id, true); t.lists.clearBought(first.targetId) }
        // leite volta das sugestões, pão muda de quantidade, ovo é novo.
        val again = io { inbox.capture("c: leite 3, pão 5, ovo", "app") }
        assertEquals(setOf("leite" to "3", "pão" to "5", "ovo" to null), open(again.targetId).toSet())
        io { inbox.undo(again.captureId) }
        assertEquals(listOf("pão" to null), open(first.targetId))
        assertEquals("2", io { t.tasks.get(first.targetId) }!!.history.single().quantity)
        // Uma lista criada só pela captura some com ela.
        val typo = io { inbox.capture("c farmacea: dipirona", "app") }
        io { inbox.undo(typo.captureId) }
        assertNull(io { t.tasks.get(typo.targetId) })
    }

    @Test fun alterar_de_e_para_lista() {
        val r = io { inbox.capture("leite, pão", "app") }
        assertEquals("task", r.item.module)
        val l = io { inbox.move(r.captureId, "list") }
        assertEquals("mercado", l.item.list)
        assertNull(io { t.tasks.get(r.targetId) })
        assertEquals(2, open(l.targetId).size)
        val back = io { inbox.move(r.captureId, "task") }
        assertEquals("leite, pão", back.item.title)
        assertNull(io { t.tasks.get(l.targetId) })
        // O prefixo sai do título, e o link de um item pode virar Link.
        val c = io { inbox.capture("c farmácia: dipirona https://example.com/d", "app") }
        assertEquals(InboxItem("link", "dipirona", url = "https://example.com/d", domain = "example.com"), io { inbox.move(c.captureId, "link") }.item)
    }
}
