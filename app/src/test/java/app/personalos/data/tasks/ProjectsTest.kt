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

    @Test fun etapas_agrupam_os_passos_e_ficam_fora_das_listas(): Unit = io {
        val p = t.tasks.create(TaskInput("Site", tags = listOf("gng"), kind = "project"))
        val solto = t.tasks.create(TaskInput("Reunião inicial", parentId = p.id))
        val e1 = t.tasks.create(TaskInput("Descoberta", parentId = p.id, kind = "stage"))
        val a = t.tasks.create(TaskInput("Entrevistas", parentId = p.id))
        val e2 = t.tasks.create(TaskInput("Design", parentId = p.id, kind = "stage"))
        val b = t.tasks.create(TaskInput("Wireframe", parentId = p.id))
        // Passo novo direto na primeira etapa: entra no fim dela, antes da segunda.
        val c = t.tasks.create(TaskInput("Benchmark", parentId = p.id, stageId = e1.id))

        val v = t.tasks.lists().projects.single()
        assertEquals(listOf(solto.id, a.id, c.id, b.id), v.subtasks.map { it.id })
        assertEquals(listOf(e1.id, e2.id), v.stages.map { it.id })
        assertEquals(listOf(null, e1.id, e1.id, e2.id), v.subtasks.map { it.stageId })
        assertEquals(4, v.subtasks.size)
        assertEquals(solto.id, TaskBoard.nextStep(v)!!.id)
        // Etapa não é tarefa: não aparece em lista nenhuma e não se conclui.
        val l = t.tasks.lists()
        assertTrue((l.backlog + l.today + l.upcoming + l.done).none { it.id == e1.id || it.id == e2.id })
        assertThrows(BadInput::class.java) { io { t.tasks.setDone(e1.id, true) } }
        // Etapa só em projeto.
        val solta = t.tasks.create(TaskInput("Tarefa"))
        assertThrows(BadInput::class.java) { io { t.tasks.create(TaskInput("X", parentId = solta.id, kind = "stage")) } }
        assertThrows(BadInput::class.java) { io { t.tasks.create(TaskInput("X", kind = "stage")) } }
        // Renomear mantém etapa.
        assertEquals("stage", t.tasks.update(e1.id, TaskInput("Pesquisa", kind = "task"))!!.kind)
        // Projeto que volta a ser tarefa perde as etapas, os passos ficam.
        t.tasks.update(p.id, TaskInput("Site", kind = "task"))
        assertEquals(listOf(solto.id, a.id, c.id, b.id), t.tasks.get(p.id)!!.subtasks.map { it.id })
        assertNull(t.tasks.get(e1.id))
        Unit
    }

    @Test fun mover_passo_entre_os_abertos_e_trocar_de_etapa(): Unit = io {
        val p = t.tasks.create(TaskInput("Curso", kind = "area"))
        val a = t.tasks.create(TaskInput("A", parentId = p.id))
        val feito = t.tasks.create(TaskInput("Feito", parentId = p.id))
        val b = t.tasks.create(TaskInput("B", parentId = p.id))
        val e = t.tasks.create(TaskInput("Etapa", parentId = p.id, kind = "stage"))
        val c = t.tasks.create(TaskInput("C", parentId = p.id))
        t.tasks.setDone(feito.id, true)

        // B sobe: passa por cima de A (o feito, escondido, não conta).
        assertTrue(t.tasks.move(b.id, -1))
        var v = t.tasks.get(p.id)!!
        assertEquals(listOf(b.id, feito.id, a.id, c.id), v.subtasks.map { it.id })
        assertEquals(b.id, TaskBoard.nextStep(v)!!.id)
        // C sobe por cima da etapa: sai dela.
        t.tasks.move(c.id, -1)
        v = t.tasks.get(p.id)!!
        assertNull(v.subtasks.first { it.id == c.id }.stageId)
        // A desce duas vezes: passa C e entra na etapa.
        t.tasks.move(a.id, 1); t.tasks.move(a.id, 1)
        v = t.tasks.get(p.id)!!
        assertEquals(e.id, v.subtasks.first { it.id == a.id }.stageId)
        // No limite, não muda.
        t.tasks.move(a.id, 1)
        assertEquals(listOf(b.id, feito.id, c.id, a.id), t.tasks.get(p.id)!!.subtasks.map { it.id })
        assertThrows(BadInput::class.java) { io { t.tasks.move(feito.id, -1) } }
        assertThrows(BadInput::class.java) { io { t.tasks.move(p.id, 1) } }
        Unit
    }

    @Test fun material_liga_links_e_livros_ao_projeto(): Unit = io {
        val m = ProjectMaterial(t.db, t.links, t.books, now = { t.now })
        val p = t.tasks.create(TaskInput("Retórica", kind = "project"))
        val book = t.books.create(app.personalos.data.books.BookInput("Retórica", author = "Aristóteles"))
        val old = t.links.create(app.personalos.data.links.LinkInput("https://example.com/a"))

        m.addLink(p.id, MaterialLinkRequest(url = "https://example.com/b"))
        t.now += 1000 // na ordem em que foram ligados
        m.addLink(p.id, MaterialLinkRequest(linkId = old.id))
        m.addLink(p.id, MaterialLinkRequest(linkId = old.id)) // repetido não duplica
        var got = m.addBook(p.id, MaterialBookRequest(book.id))
        assertEquals(listOf("https://example.com/b", "https://example.com/a"), got.links.map { it.url })
        assertEquals(listOf("Retórica"), got.books.map { it.title })
        assertEquals(2, t.links.board().unread.size) // a URL nova foi salva em Links

        got = m.removeLink(p.id, old.id)
        assertEquals(1, got.links.size)
        // Apagar o livro desfaz a ligação; o link removido continua em Links.
        t.books.delete(book.id)
        assertTrue(m.get(p.id).books.isEmpty())
        assertTrue(t.links.get(old.id) != null)

        val solta = t.tasks.create(TaskInput("Solta"))
        assertThrows(BadInput::class.java) { io { m.addBook(solta.id, MaterialBookRequest(1)) } }
        // Apagar o projeto leva a ligação junto.
        t.tasks.delete(p.id)
        assertEquals(0, t.db.material().links(p.id).size)
        Unit
    }
}
