package app.personalos.data.blocks

import app.personalos.data.agenda.AgendaRepository
import app.personalos.data.agenda.AgendaSource
import app.personalos.data.agenda.RawEvent
import app.personalos.data.db.BlockRule
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TaskInput
import app.personalos.data.tasks.TestDb
import app.personalos.data.tasks.io
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class PlanTest {
    private val t = TestDb()
    @After fun close() = t.close()

    /** Dia do teste (03/12, UTC): 07:00 planejar, 08:00 gng, 09:00 aleevia, 12:00 almoço, 17:30 gng. Agora: 07:04. */
    private class Fake(val day: Long) : AgendaSource {
        private val h = 3_600_000L
        override fun hasPermission() = true
        override fun calendars() = listOf(Triple(1L, "Blocos" to "eu@x", 0xFF112233.toInt()))
        override fun events(from: Long, to: Long) = listOf(
            RawEvent(1, 1, "Oração e planejamento", null, day + 7 * h, day + 7 * h + 1_800_000, false, null),
            RawEvent(2, 1, "GnG", null, day + 8 * h, day + 9 * h, false, null),
            RawEvent(3, 1, "Aleevia", null, day + 9 * h, day + 11 * h, false, null),
            RawEvent(4, 1, "Almoço", null, day + 12 * h, day + 13 * h, false, null),
            RawEvent(5, 1, "GnG", null, day + 17 * h + 1_800_000, day + 18 * h + 1_800_000, false, null),
        )
        override fun changes(): Flow<Unit> = emptyFlow()
    }

    private lateinit var blocks: BlockRepository
    private fun repo(): PlanRepository {
        t.now = t.at("2026-12-03T07:04")
        val agenda = AgendaRepository(t.db, Fake(t.at("2026-12-03T00:00")), zone = { t.zone }, clock = { Instant.ofEpochMilli(t.now) })
        blocks = BlockRepository(t.db, agenda, t.tasks, now = { t.now })
        return PlanRepository(t.db, blocks, t.tasks, today = { agenda.today() }, now = { t.now })
    }

    private suspend fun rules() {
        blocks.setRule("gng", RuleInput("GnG", BlockRule.KIND_WORK, tag = "gng"))
        blocks.setRule("aleevia", RuleInput("Aleevia", BlockRule.KIND_WORK, goals = listOf(GoalInput(name = "fechar cards", target = 3))))
        blocks.setRule("oracao e planejamento", RuleInput("Oração e planejamento", BlockRule.KIND_PLAN))
    }

    @Test fun distribui_tarefas_e_a_hoje_segue_o_plano(): Unit = io {
        val p = repo(); rules()
        val wire = t.tasks.create(TaskInput("Wireframe", dueDate = "2026-12-03", tags = listOf("gng")))
        val dom = t.tasks.create(TaskInput("Domínio", tags = listOf("gng"))) // sem data, do contexto
        val racao = t.tasks.create(TaskInput("Ração", dueDate = "2026-12-03"))
        t.tasks.create(TaskInput("Outra sem data"))

        var d = p.day()
        assertEquals(listOf("08:00", "09:00", "17:30"), d.blocks.map { it.start })
        assertEquals(listOf("07:00 oração e planejamento", "12:00 almoço"), d.routine)
        assertEquals(listOf(wire.id to "today", racao.id to "today", dom.id to "context"), d.pending.map { it.task.id to it.group })
        assertEquals("08:00", d.pending.first().suggest)

        // Sem plano, a Hoje sugere pelo contexto.
        assertEquals(listOf(wire.id), blocks.day().blocks.first { it.start == "08:00" }.taskIds)

        p.task(PlanTaskRequest(wire.id, "block", "17:30"))
        d = p.task(PlanTaskRequest(dom.id, "block", "08:00"))
        assertEquals("2026-12-03", t.tasks.get(dom.id)!!.dueDate) // veio para hoje
        d = p.task(PlanTaskRequest(racao.id, "today"))
        assertEquals(listOf(racao.id), d.loose.map { it.id })
        assertTrue(d.pending.isEmpty())
        p.goal(PlanGoalRequest(d.blocks[1].goals.single().id, "09:00", 2))
        assertEquals(t.at("2026-12-03T07:00"), blocks.planAlarm()) // ainda não planejado: avisa às 07:00
        d = p.done(PlanDone())
        assertNotNull(d.plannedAt)
        assertEquals(2, d.blocks[1].goals.single().target)

        val h = blocks.day()
        assertEquals(listOf(dom.id), h.blocks.first { it.start == "08:00" }.taskIds)
        assertEquals(listOf(wire.id), h.blocks.first { it.start == "17:30" }.taskIds)
        assertEquals(listOf(racao.id), h.looseTaskIds)
        assertNull(blocks.planAlarm()) // dia planejado: sem aviso
    }

    @Test fun o_que_nao_foi_feito_volta_como_de_ontem(): Unit = io {
        val p = repo(); rules()
        val a = t.tasks.create(TaskInput("Orçamento", dueDate = "2026-12-03", tags = listOf("gng")))
        val b = t.tasks.create(TaskInput("Feita", dueDate = "2026-12-03", tags = listOf("gng")))
        p.task(PlanTaskRequest(a.id, "block", "17:30"))
        p.task(PlanTaskRequest(b.id, "block", "17:30"))
        t.tasks.setDone(b.id, true)

        t.now = t.at("2026-12-04T07:04")
        var d = p.day()
        assertEquals(listOf(a.id), d.pending.filter { it.group == "yesterday" }.map { it.task.id })
        assertEquals("17:30", d.pending.first().wasAt)
        assertEquals(1, d.pending.size) // não repete em "hoje" (está atrasada)

        d = p.task(PlanTaskRequest(a.id, "tomorrow"))
        assertTrue(d.pending.isEmpty())
        assertEquals("2026-12-05", t.tasks.get(a.id)!!.dueDate)

        assertThrows(BadInput::class.java) { io { p.task(PlanTaskRequest(a.id, "voar")) } }
        assertThrows(BadInput::class.java) { io { p.goal(PlanGoalRequest(1, "09:00", 0)) } }
        Unit
    }

    @Test fun projeto_sugere_so_o_proximo_passo(): Unit = io {
        val p = repo(); rules()
        val site = t.tasks.create(TaskInput("Site", tags = listOf("gng"), kind = "project"))
        val um = t.tasks.create(TaskInput("Passo 1", parentId = site.id))
        t.tasks.create(TaskInput("Passo 2", parentId = site.id))
        val parado = t.tasks.create(TaskInput("Parado", tags = listOf("gng"), kind = "project", later = true))
        t.tasks.create(TaskInput("Passo do parado", parentId = parado.id))

        var d = p.day()
        assertEquals(listOf(um.id to "context"), d.pending.map { it.task.id to it.group })
        assertEquals("08:00", d.pending.single().suggest)

        d = p.task(PlanTaskRequest(um.id, "block", "08:00"))
        assertEquals(listOf("Passo 1"), d.blocks.first { it.start == "08:00" }.tasks.map { it.title })
        assertTrue(d.pending.isEmpty()) // o passo 2 só vem quando o 1 for feito
        Unit
    }

    @Test fun nova_tarefa_no_bloco_leva_a_tag(): Unit = io {
        val p = repo(); rules()
        val d = p.newTask(PlanNewTask("Revisar textos", "08:00"))
        val task = d.blocks.first { it.start == "08:00" }.tasks.single()
        assertEquals(listOf("gng"), task.tags.map { it.name })
        assertEquals("2026-12-03", task.dueDate)
        Unit
    }
}
