package app.personalos.data.tasks

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class TasksOrgImporterTest {
    private val t = TestDb()
    private val importer = TasksOrgImporter(t.db, now = { t.now }, zone = t.zone)

    @After fun close() = t.close()

    // Formato do backup do Tasks.org (version 151202), com dados de exemplo.
    private val fixture = """
    {"version":151202,"timestamp":1764700000000,"data":{
      "tasks":[
        {"task":{"title":"Pagar internet","priority":0,"dueDate":${t.at("2026-12-05T17:00") + 1000},"creationDate":1000,"modificationDate":2000,"remoteId":"r1","order":2,"notes":"boleto no e-mail"},
         "alarms":[{"type":2}],"tags":[{"name":"Contas","tagUid":"t1"}],"caldavTasks":[{"calendar":"c","remoteId":"A"}]},
        {"task":{"title":"Revisar contrato","priority":3,"dueDate":${t.at("2026-12-10T12:00")},"creationDate":1000,"modificationDate":1000,"remoteId":"r2","completionDate":5000},
         "tags":[],"caldavTasks":[{"calendar":"c","remoteId":"B"}]},
        {"task":{"title":"Ler cláusula 4","priority":2,"creationDate":1000,"modificationDate":1000,"remoteId":"r3","recurrence":"RRULE:FREQ=MONTHLY;BYMONTHDAY=5"},
         "tags":[{"name":"Contas","tagUid":"t1"}],"caldavTasks":[{"calendar":"c","remoteId":"C","remoteParent":"B"}]},
        {"task":{"title":"","priority":3,"creationDate":1,"modificationDate":1,"remoteId":"r4"},"tags":[],"caldavTasks":[]}
      ],
      "tags":[{"name":"Contas","color":-14327330}],
      "caldavCalendars":[]
    }}
    """.trimIndent()

    @Test fun importa_campos_prioridade_data_hora_mae_e_tags() {
        val report = io { importer.import(fixture, t.tasks) }
        assertEquals(ImportReport(created = 3, updated = 0, subtasks = 1, completed = 1, tags = 1), report)

        val l = io { t.tasks.lists() }
        val internet = l.upcoming.single { it.title == "Pagar internet" }
        assertEquals("2026-12-05", internet.dueDate)
        assertEquals("17:00", internet.dueTime)
        assertEquals(3, internet.priority) // 0 no Tasks.org = alta
        assertEquals("boleto no e-mail", internet.notes)
        assertEquals("#2561DE", internet.tags.single().color)
        assertEquals("Contas", internet.tags.single().name)

        val contrato = l.done.single()
        assertEquals("2026-12-10", contrato.dueDate)
        assertNull(contrato.dueTime) // 12:00:00 = só data
        assertEquals(0, contrato.priority)
        assertEquals(5000L, contrato.completedAt)
        val sub = contrato.subtasks.single()
        assertEquals("Ler cláusula 4", sub.title)
        assertEquals(1, sub.priority)
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=5", sub.recurrence)
    }

    @Test fun cor_argb_com_sinal() {
        assertEquals("#2561DE", TasksOrgImporter.argbToHex(-14327330))
        assertNull(TasksOrgImporter.argbToHex(0))
    }

    @Test fun reimportar_atualiza_sem_duplicar_e_mantem_o_aviso() {
        io { importer.import(fixture, t.tasks) }
        val id = io { t.tasks.lists() }.upcoming.single().id
        io { t.tasks.update(id, TaskInput("Pagar internet", dueDate = "2026-12-05", remind = true, tags = listOf("Contas"))) }
        val again = io { importer.import(fixture.replace("Pagar internet", "Pagar internet (fibra)"), t.tasks) }
        assertEquals(0, again.created)
        assertEquals(3, again.updated)
        val task = io { t.tasks.get(id) }!!
        assertEquals("Pagar internet (fibra)", task.title)
        assertEquals(true, task.remind)
    }

    @Test fun recusa_o_que_nao_e_backup() {
        for (bad in listOf("nada", "{}", """{"data":{"tasks":[]}}""")) {
            try { importer.parse(bad); org.junit.Assert.fail(bad) } catch (_: BadInput) {}
        }
    }

    /** O export real em arqivs/ (fora do repositório); pula se não estiver na máquina. */
    @Test fun export_real_do_tasks_org() {
        val file = File("../arqivs/tasks.json")
        assumeTrue(file.exists())
        val report = io { importer.import(file.readText(), t.tasks) }
        assertEquals(38, report.created)
        assertEquals(32, report.completed)
        assertEquals(7, report.subtasks)
        val l = io { t.tasks.lists() }
        assertEquals(7, (l.overdue + l.today + l.upcoming + l.backlog + l.done).sumOf { it.subtasks.size })
        assertEquals(0, io { importer.import(file.readText(), t.tasks) }.created)
    }
}
