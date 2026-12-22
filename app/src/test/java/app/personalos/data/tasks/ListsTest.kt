package app.personalos.data.tasks

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ListsTest {
    private val t = TestDb()
    @After fun close() = t.close()

    private fun newList(name: String = "mercado") = io { t.tasks.create(TaskInput(name, kind = "list")) }.id
    private fun view(id: Long) = io { t.tasks.get(id) }!!
    private fun refused(block: suspend () -> Unit) { assertThrows(BadInput::class.java) { io { block() } } }

    @Test fun le_nome_quantidade_e_link() {
        fun one(s: String) = ItemParser.parse(s).single()
        assertEquals(ItemInput("leite", "2"), one("2x leite"))
        assertEquals(ItemInput("leite", "2"), one("leite 2"))
        assertEquals(ItemInput("leite", "2"), one("leite x2"))
        assertEquals(ItemInput("arroz", "5 kg"), one("arroz 5kg"))
        assertEquals(ItemInput("carne", "1,5 kg"), one("1,5 kg de carne"))
        assertEquals(ItemInput("café", "3 pacotes"), one("café 3 pacotes"))
        // Dose não é quantidade.
        assertEquals(ItemInput("dipirona 500mg"), one("dipirona 500mg"))
        assertEquals(ItemInput("filtro", "1", "https://loja.example.com/a,b?x=1"), one("filtro 1 https://loja.example.com/a,b?x=1"))
        assertEquals(ItemInput("loja.example.com", null, "https://loja.example.com/a"), one("https://loja.example.com/a"))
        assertEquals(listOf("leite", "carne", "pão", "ovo"), ItemParser.parse("leite 2, carne 1,5 kg; pão\novo,, ").map { it.name })
    }

    @Test fun lista_e_itens_ficam_fora_das_tarefas(): Unit = io {
        val id = newList()
        t.lists.add(id, "leite, pão")
        val l = t.tasks.lists()
        assertTrue((l.overdue + l.today + l.upcoming + l.backlog + l.done + l.projects).isEmpty())
        val item = view(id).subtasks.first().id
        t.tasks.setDone(item, true)
        assertTrue(t.tasks.lists().done.isEmpty())
        assertEquals(listOf("mercado"), t.tasks.lists().lists.map { it.title })
        // Nem data nem aviso entram por outro caminho (editor, planejar, API).
        refused { t.tasks.setDue(item, "2026-12-03") }
        refused { t.tasks.setDue(id, "2026-12-03") }
        refused { t.tasks.update(item, TaskInput("leite", dueDate = "2026-12-03", remind = true)) }
        refused { t.tasks.create(TaskInput("x", parentId = id)) }
        refused { t.tasks.setDone(id, true) }
        refused { t.tasks.setLater(id, true) }
        val task = t.tasks.create(TaskInput("tarefa"))
        refused { t.tasks.update(task.id, TaskInput("tarefa", kind = "list")) }
        t.tasks.update(id, TaskInput("feira", kind = "task"))
        assertEquals("list", view(id).kind)
        Unit
    }

    @Test fun marcado_vai_para_o_fim_e_limpar_guarda_como_sugestao(): Unit = io {
        val id = newList()
        t.lists.add(id, "leite 2 https://loja.example.com/leite, pão, café")
        val (leite, pao) = view(id).subtasks
        t.tasks.setDone(leite.id, true)
        assertEquals(listOf("pão", "café", "leite"), view(id).subtasks.map { it.title })
        t.now += 1000
        t.tasks.setDone(pao.id, true)
        assertEquals(listOf("café", "pão", "leite"), view(id).subtasks.map { it.title })

        t.lists.clearBought(id)
        assertEquals(listOf("café"), view(id).subtasks.map { it.title })
        assertEquals(listOf("leite", "pão"), view(id).history.map { it.title })

        // Escrever de novo (sem acento, outra caixa) traz o mesmo item, com a última quantidade e o link.
        t.lists.add(id, "LEITE, pao 4")
        val back = view(id).subtasks
        assertEquals(listOf("café", "leite", "pão"), back.map { it.title })
        assertEquals(listOf(null, "2", "4"), back.map { it.quantity })
        assertEquals("loja.example.com", back[1].domain)
        assertTrue(view(id).history.isEmpty())
        // Já na lista: não duplica nem muda de lugar.
        t.lists.add(id, "café 3")
        assertEquals("café" to "3", view(id).subtasks.first().let { it.title to it.quantity })
        assertEquals(3, view(id).subtasks.size)
    }

    @Test fun editar_tirar_e_trazer_de_volta(): Unit = io {
        val id = newList()
        t.lists.add(id, "leite, pão")
        val leite = view(id).subtasks.first().id
        t.lists.edit(leite, ItemInput("leite integral", " 1 caixa ", "loja.example.com/l"))
        val v = view(id).subtasks.first()
        assertEquals("1 caixa", v.quantity)
        assertEquals("https://loja.example.com/l", v.url)
        refused { t.lists.edit(leite, ItemInput("Pao")) }
        refused { t.lists.edit(leite, ItemInput("leite", url = "javascript://x")) }
        t.lists.setOnList(leite, false)
        assertEquals(listOf("leite integral"), view(id).history.map { it.title })
        t.lists.setOnList(leite, true)
        assertEquals(listOf("pão", "leite integral"), view(id).subtasks.map { it.title })
        // A mesma palavra em outra lista é outro item.
        val casa = newList("casa")
        t.lists.add(casa, "pão")
        assertEquals(1, view(casa).subtasks.size)
        t.tasks.delete(id)
        assertEquals(1, t.db.tasks().all().count { it.parentId != null })
    }
}
