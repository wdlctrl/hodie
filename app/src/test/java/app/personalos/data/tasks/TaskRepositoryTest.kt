package app.personalos.data.tasks

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TaskRepositoryTest {
    private val t = TestDb()
    private val repo = t.tasks

    @After fun close() = t.close()

    private fun create(title: String, due: String? = null, time: String? = null, rec: String? = null, tags: List<String> = emptyList(), prio: Int = 0, remind: Boolean = false, parent: Long? = null) =
        io { repo.create(TaskInput(title, dueDate = due, dueTime = time, recurrence = rec, tags = tags, priority = prio, remind = remind, parentId = parent)) }

    @Test fun listas_separam_atrasadas_hoje_proximas_backlog() {
        create("Atrasada", "2026-12-01")
        create("Hoje tarde", "2026-12-03", "16:00")
        create("Hoje cedo", "2026-12-03", "08:00")
        create("Hoje sem hora alta", "2026-12-03", prio = 3)
        create("Sexta", "2026-12-04")
        create("Sem data")
        val l = io { repo.lists() }
        assertEquals("2026-12-03", l.date)
        assertEquals(listOf("Atrasada"), l.overdue.map { it.title })
        assertTrue(l.overdue.single().overdue)
        assertEquals(listOf("Hoje cedo", "Hoje tarde", "Hoje sem hora alta"), l.today.map { it.title })
        assertEquals(listOf("Sexta"), l.upcoming.map { it.title })
        assertEquals(listOf("Sem data"), l.backlog.map { it.title })
        assertEquals(6, t.changes)
    }

    @Test fun concluida_hoje_continua_riscada_em_hoje() {
        val a = create("Comprar café", "2026-12-03")
        io { repo.setDone(a.id, true) }
        val l = io { repo.lists() }
        assertEquals(listOf("Comprar café"), l.today.map { it.title })
        assertTrue(l.today.single().completedAt != null)
        assertEquals(listOf("Comprar café"), l.done.map { it.title })
        // No dia seguinte sai de Hoje.
        t.now = t.at("2026-12-04T08:00")
        assertTrue(io { repo.lists() }.today.isEmpty())
    }

    @Test fun conta_mensal_atrasada_gera_a_do_mes_seguinte() {
        val conta = create("Pagar luz", "2026-11-10", rec = "FREQ=MONTHLY;BYMONTHDAY=10", tags = listOf("contas"), remind = true, prio = 3)
        assertEquals("Todo mês, dia 10", conta.recurrenceLabel)
        val r = io { repo.setDone(conta.id, true) }!!
        val next = r.next!!
        assertEquals("2026-12-10", next.dueDate)
        assertEquals(listOf("contas"), next.tags.map { it.name })
        assertTrue(next.remind)
        assertEquals(3, next.priority)
        assertNull(next.completedAt)
        // Concluir de novo não duplica.
        assertNull(io { repo.setDone(conta.id, true) }!!.next)
    }

    @Test fun diaria_atrasada_nao_nasce_atrasada() {
        val d = create("Tomar remédio", "2026-11-28", rec = "FREQ=DAILY")
        assertEquals("2026-12-04", io { repo.setDone(d.id, true) }!!.next!!.dueDate)
    }

    @Test fun reabrir_nao_cria_outra() {
        val d = create("Regar", "2026-12-03", rec = "FREQ=WEEKLY")
        io { repo.setDone(d.id, true) }
        val r = io { repo.setDone(d.id, false) }!!
        assertNull(r.next)
        assertNull(r.task.completedAt)
        assertEquals(2, io { repo.lists() }.let { it.today.size + it.upcoming.size })
    }

    @Test fun subtarefas_aninhadas_e_um_nivel_so() {
        val mae = create("Reforma", "2026-12-03")
        val sub = create("Pedir orçamentos", parent = mae.id)
        create("Comparar", parent = mae.id)
        val l = io { repo.lists() }
        assertEquals(listOf("Reforma"), l.today.map { it.title })
        assertEquals(listOf("Pedir orçamentos", "Comparar"), l.today.single().subtasks.map { it.title })
        assertTrue(l.backlog.isEmpty())
        try { create("Neta", parent = sub.id); fail() } catch (e: BadInput) {}
        io { repo.delete(mae.id) }
        assertNull(io { repo.get(sub.id) })
    }

    @Test fun validacao_e_normalizacao() {
        val h = create("  Ligar  ", time = "9:05")
        assertEquals("Ligar", h.title)
        assertEquals("2026-12-03", h.dueDate) // hora sem data = hoje
        assertEquals("09:05", h.dueTime)
        assertFalse(create("Sem data", remind = true).remind) // aviso precisa de data
        val tagged = create("Tags", tags = listOf("#Casa", "casa", " mercado "))
        assertEquals(listOf("Casa", "mercado"), tagged.tags.map { it.name })
        // Tag existente é reaproveitada sem diferenciar maiúsculas.
        assertEquals(tagged.tags[0].id, create("Outra", tags = listOf("CASA")).tags.single().id)
        for (bad in listOf(TaskInput(" "), TaskInput("x", dueDate = "31/12"), TaskInput("x", priority = 5), TaskInput("x", recurrence = "FREQ=HOURLY"))) {
            try { io { repo.create(bad) }; fail("aceitou $bad") } catch (e: BadInput) {}
        }
    }

    @Test fun editar_troca_campos_e_tags() {
        val a = create("A", tags = listOf("x"))
        val b = io { repo.update(a.id, TaskInput("B", dueDate = "2026-12-05", tags = listOf("y"), remind = true)) }!!
        assertEquals("B", b.title)
        assertEquals(listOf("y"), b.tags.map { it.name })
        assertTrue(b.remind)
        assertNull(io { repo.update(999, TaskInput("C")) })
    }
}
