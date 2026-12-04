package app.personalos.data.tasks

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProjectsTest {
    private val t = TestDb()
    @After fun close() = t.close()

    @Test fun passos_entram_nas_listas_com_o_contexto_do_projeto(): Unit = io {
        val site = t.tasks.create(TaskInput("Site institucional", tags = listOf("gng"), kind = "project", client = "Cliente exemplo"))
        val wire = t.tasks.create(TaskInput("Wireframe", dueDate = "2026-12-03", parentId = site.id))
        val dom = t.tasks.create(TaskInput("Domínio", parentId = site.id)) // sem data
        val solta = t.tasks.create(TaskInput("Solta"))

        val l = t.tasks.lists()
        // O projeto não é tarefa da lista; o passo com data é.
        assertEquals(listOf(wire.id), l.today.map { it.id })
        assertEquals(listOf(solta.id), l.backlog.map { it.id }) // passo sem data fica só no projeto
        val step = l.today.single()
        assertEquals("Site institucional", step.project)
        assertEquals(listOf("gng"), step.tags.map { it.name }) // herda o contexto

        val p = l.projects.single()
        assertEquals("project", p.kind)
        assertEquals("Cliente exemplo", p.client)
        assertEquals(listOf(wire.id, dom.id), p.subtasks.map { it.id })
        assertEquals(wire.id, TaskBoard.nextStep(p)!!.id)

        t.tasks.setDone(wire.id, true)
        assertEquals(dom.id, TaskBoard.nextStep(t.tasks.lists().projects.single())!!.id)
        Unit
    }

    @Test fun editar_sem_tipo_mantem_o_projeto_e_depois_tira_dos_ativos(): Unit = io {
        val p = t.tasks.create(TaskInput("Retórica", tags = listOf("estudos"), kind = "project"))
        // O editor antigo não manda kind: continua projeto.
        t.tasks.update(p.id, TaskInput("Retórica clássica", tags = listOf("estudos")))
        var v = t.tasks.get(p.id)!!
        assertEquals("project", v.kind)
        assertFalse(v.later)

        v = t.tasks.setLater(p.id, true)!!
        assertTrue(v.later)
        assertTrue(t.tasks.update(p.id, TaskInput("Retórica clássica"))!!.later)

        // Voltar a tarefa: perde cliente e "depois".
        v = t.tasks.update(p.id, TaskInput("Retórica clássica", kind = "task"))!!
        assertNull(v.kind)
        assertFalse(v.later)
        assertEquals(listOf(p.id), t.tasks.lists().backlog.map { it.id })
        Unit
    }

    @Test fun so_primeiro_nivel_vira_projeto(): Unit = io {
        val p = t.tasks.create(TaskInput("Teologia", kind = "area"))
        val s = t.tasks.create(TaskInput("Ler Agostinho", parentId = p.id))
        assertThrows(BadInput::class.java) { io { t.tasks.update(s.id, TaskInput("Ler Agostinho", kind = "project")) } }
        assertThrows(BadInput::class.java) { io { t.tasks.create(TaskInput("X", kind = "programa")) } }
        assertThrows(BadInput::class.java) { io { t.tasks.setLater(s.id, true) } }
        Unit
    }
}
