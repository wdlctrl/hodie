package app.personalos.data.blocks

import app.personalos.data.agenda.AgendaDay
import app.personalos.data.agenda.AgendaEvent
import app.personalos.data.agenda.AgendaRepository
import app.personalos.data.agenda.AgendaSource
import app.personalos.data.agenda.RawEvent
import app.personalos.data.db.BlockGoal
import app.personalos.data.db.BlockRule
import app.personalos.data.db.GoalProgress
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TagView
import app.personalos.data.tasks.TaskInput
import app.personalos.data.tasks.TaskView
import app.personalos.data.tasks.TestDb
import app.personalos.data.tasks.io
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

class BlockBuilderTest {
    private val gng = TagView(7, "gng")
    private val yt = TagView(8, "canais-yt")
    private fun ev(id: Long, title: String, start: String, end: String, state: String) =
        AgendaEvent(id, 1, title, null, "#FFFFFF", start, end, state, 60)
    private val agenda = AgendaDay(
        "2026-12-04", true, emptyList(),
        listOf(
            ev(1, "GnG", "08:00", "09:00", "past"),
            ev(2, "Aleevia", "09:00", "11:00", "now"),
            ev(3, "Almoço e academia", "11:00", "12:00", "next"),
            ev(4, "gng", "17:30", "18:30", "later"),
            ev(5, "Canais YT", "18:30", "19:30", "later"),
        ),
    )
    private fun rule(key: String, kind: String, tag: Long? = null) = BlockRule(key, key, kind, tag, 0)
    private fun task(id: Long, vararg tags: TagView) = TaskView(id = id, title = "T$id", tags = tags.toList())
    private val rules = mapOf(
        "gng" to rule("gng", BlockRule.KIND_WORK, 7),
        "aleevia" to rule("aleevia", BlockRule.KIND_WORK),
        "canais yt" to rule("canais yt", BlockRule.KIND_WORK, 8),
    )
    private val tags = mapOf(7L to gng, 8L to yt)

    @Test fun estudo_mostra_o_proximo_passo_dos_projetos_do_contexto() {
        val est = TagView(9, "Estudos")
        val day = AgendaDay("2026-12-04", true, emptyList(), listOf(ev(1, "Estudo", "20:00", "21:00", "later")))
        fun step(id: Long, done: Boolean = false, due: String? = null) =
            TaskView(id = id, title = "P$id", completedAt = if (done) 1 else null, dueDate = due)
        val projects = listOf(
            TaskView(id = 100, title = "Retórica", kind = "project", tags = listOf(est), subtasks = listOf(step(1, done = true), step(2), step(3))),
            TaskView(id = 101, title = "Teologia", kind = "area", tags = listOf(est), later = true, subtasks = listOf(step(4))),
            TaskView(id = 102, title = "Latim", kind = "area", tags = listOf(est), subtasks = listOf(step(5, due = "2026-12-04"))),
            TaskView(id = 103, title = "Site", kind = "project", tags = listOf(gng), subtasks = listOf(step(6))),
        )
        // Sem tag na regra, o estudo usa a #estudos (sem diferenciar maiúsculas).
        val d = BlockBuilder.build(
            day, mapOf("estudo" to rule("estudo", BlockRule.KIND_STUDY)), tags + (9L to est),
            emptyMap(), emptyList(), emptyList(), projects = projects,
        )
        val b = d.blocks.single()
        assertEquals(est, b.tag)
        // Só o próximo de cada ativo; o "para depois" não entra, e o com data já vem como tarefa.
        assertEquals(listOf(2L), b.steps.map { it.id })
        // Com tag escolhida, vale ela.
        val d2 = BlockBuilder.build(
            day, mapOf("estudo" to rule("estudo", BlockRule.KIND_STUDY, 7)), tags + (9L to est),
            emptyMap(), emptyList(), emptyList(), projects = projects,
        )
        assertEquals(listOf(6L), d2.blocks.single().steps.map { it.id })
    }

    @Test fun chave_ignora_acento_caixa_e_espacos() {
        assertEquals("oracao e planejamento do dia", BlockBuilder.key("  Oração  e Planejamento do DIA "))
    }

    @Test fun tarefa_vai_para_o_primeiro_bloco_do_contexto_que_nao_passou() {
        val d = BlockBuilder.build(agenda, rules, tags, emptyMap(), emptyList(), listOf(task(1, gng), task(2, yt), task(3), task(4, gng, yt)))
        assertTrue(d.configured)
        assertEquals(emptyList<Long>(), d.blocks[0].taskIds) // 08:00 já passou
        assertEquals(listOf(1L, 4L), d.blocks[3].taskIds)
        assertEquals(listOf(2L), d.blocks[4].taskIds)
        assertEquals(listOf(3L), d.looseTaskIds)
        assertEquals(BlockRule.KIND_ROUTINE, d.blocks[2].kind)
    }

    @Test fun contexto_que_ja_passou_inteiro_deixa_a_tarefa_sem_bloco() {
        val only = agenda.copy(events = agenda.events.take(3))
        val d = BlockBuilder.build(only, rules, tags, emptyMap(), emptyList(), listOf(task(1, gng)))
        assertEquals(listOf(1L), d.looseTaskIds)
    }

    @Test fun metas_contam_por_bloco() {
        val goals = mapOf("aleevia" to listOf(BlockGoal(10, "aleevia", "fechar cards", 3), BlockGoal(11, "aleevia", "responder chamados", 3)))
        val p = listOf(GoalProgress(10, "2026-12-04", "09:00", 2), GoalProgress(10, "2026-12-04", "13:30", 1), GoalProgress(11, "2026-12-04", "09:00", 1, target = 5))
        val d = BlockBuilder.build(agenda, rules, tags, goals, p, emptyList())
        val g = d.blocks[1].goals
        assertEquals(listOf(2, 1), g.map { it.count })
        assertEquals(listOf(3, 5), g.map { it.target })
    }

    @Test fun so_rotina_nao_conta_como_configurado() {
        val d = BlockBuilder.build(agenda, mapOf("gng" to rule("gng", BlockRule.KIND_ROUTINE, 7)), tags, emptyMap(), emptyList(), listOf(task(1, gng)))
        assertFalse(d.configured)
        assertNull(d.blocks[0].tag)
        assertEquals(listOf(1L), d.looseTaskIds)
    }
}

@RunWith(RobolectricTestRunner::class)
class BlockRepositoryTest {
    private val t = TestDb()
    @After fun close() = t.close()

    private class Fake(val begin: Long) : AgendaSource {
        override fun hasPermission() = true
        override fun calendars() = listOf(Triple(1L, "Pessoal" to "eu@x", 0xFF112233.toInt()))
        override fun events(from: Long, to: Long) = listOf(
            RawEvent(1, 1, "Aleevia", null, begin, begin + 7_200_000, false, null),
            RawEvent(2, 1, "GnG", null, begin + 7_200_000, begin + 10_800_000, false, null),
            RawEvent(3, 1, "Almoço", null, begin + 10_800_000, begin + 14_400_000, false, null),
        )
        override fun changes(): Flow<Unit> = emptyFlow()
    }

    private fun repo(): BlockRepository {
        // Agenda às 09:00 do dia de hoje do teste; agora são 10:00 (dentro do primeiro bloco).
        val agenda = AgendaRepository(t.db, Fake(t.at("2026-12-03T09:00")), zone = { t.zone }, clock = { Instant.ofEpochMilli(t.now) })
        return BlockRepository(t.db, agenda, t.tasks, now = { t.now })
    }

    @Test fun nomes_da_agenda_viram_regras_e_as_metas_contam(): Unit = io {
        val r = repo()
        val s = r.settings()
        assertTrue(s.permission)
        assertEquals(setOf("aleevia", "gng", "almoco"), s.rules.map { it.key }.toSet())
        assertTrue(s.rules.all { it.kind == BlockRule.KIND_ROUTINE })
        assertFalse(r.day().configured)

        t.tasks.create(TaskInput("Wireframe", dueDate = "2026-12-03", tags = listOf("gng")))
        t.tasks.create(TaskInput("Ração", dueDate = "2026-12-03"))
        r.setRule("GnG", RuleInput("GnG", BlockRule.KIND_WORK, tag = "#gng"))
        val after = r.setRule("aleevia", RuleInput("Aleevia", BlockRule.KIND_WORK, goals = listOf(GoalInput(name = "fechar cards", target = 3))))
        assertEquals(listOf("aleevia", "gng", "almoco"), after.rules.map { it.key })
        assertEquals("gng", after.rules[1].tag?.name)

        val d = r.day()
        assertTrue(d.configured)
        val (ale, gng) = d.blocks
        assertEquals("now", ale.state)
        assertEquals(1, gng.taskIds.size)
        assertEquals(1, d.looseTaskIds.size)
        val goal = ale.goals.single()
        r.bump(GoalBump(goal.id, ale.start, +1))
        assertEquals(2, r.bump(GoalBump(goal.id, ale.start, +1)).blocks[0].goals.single().count)
        assertEquals(0, r.bump(GoalBump(goal.id, ale.start, -5)).blocks[0].goals.single().count)
    }

    @Test fun meta_tirada_some_mas_editar_mantem_o_id(): Unit = io {
        val r = repo()
        val s = r.setRule("aleevia", RuleInput("Aleevia", BlockRule.KIND_WORK, goals = listOf(GoalInput(name = "cards", target = 3), GoalInput(name = "chamados", target = 3))))
        val goals = s.rules.first { it.key == "aleevia" }.goals
        val s2 = r.setRule("aleevia", RuleInput("Aleevia", BlockRule.KIND_WORK, goals = listOf(GoalInput(goals[1].id, "chamados", 4))))
        val g2 = s2.rules.first { it.key == "aleevia" }.goals
        assertEquals(listOf(goals[1].id), g2.map { it.id })
        assertEquals(4, g2.single().target)
        assertThrows(BadInput::class.java) { io { r.setRule("aleevia", RuleInput("Aleevia", "nada")) } }
        assertThrows(BadInput::class.java) { io { r.setRule("aleevia", RuleInput("Aleevia", BlockRule.KIND_WORK, goals = listOf(GoalInput(name = "x", target = 0)))) } }
        Unit
    }
}
