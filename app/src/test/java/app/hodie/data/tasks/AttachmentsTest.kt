package app.hodie.data.tasks

import app.hodie.data.db.Task
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.InputStream

@RunWith(RobolectricTestRunner::class)
class AttachmentsTest {
    private val t = TestDb()
    private val live = File(t.attachmentsDir, "live")
    private fun files() = live.list().orEmpty().size

    @After fun close() = t.close()

    private fun add(task: Long, name: String, text: String = "oi", mime: String? = null) =
        io { t.attachments.add(task, name, mime, text.byteInputStream()) }

    @Test fun `guarda, mostra na tarefa, abre e apaga`() {
        val task = io { t.tasks.create(TaskInput("Pagar boleto")) }
        val a = add(task.id, "boleto março.pdf")
        assertEquals("application/pdf", a.mime)
        assertEquals(2L, a.size)
        assertEquals(listOf(a), io { t.tasks.get(task.id) }!!.attachments)
        assertEquals(listOf(a), io { t.tasks.lists() }.backlog.single().attachments)
        assertEquals("oi", io { t.attachments.open(a.id) }!!.second.readText())
        assertTrue(io { t.attachments.delete(a.id) })
        assertNull(io { t.attachments.open(a.id) })
        assertEquals(0, files())
    }

    @Test fun `apagar o projeto leva os arquivos dos passos e deixa os outros`() {
        val project = io { t.tasks.create(TaskInput("Site", kind = Task.KIND_PROJECT)) }
        val step = io { t.tasks.create(TaskInput("Logo", parentId = project.id)) }
        val other = io { t.tasks.create(TaskInput("Outra")) }
        add(project.id, "a.txt"); add(step.id, "b.png"); val kept = add(other.id, "c.txt")
        io { t.tasks.delete(project.id); t.attachments.sweep() }
        assertEquals(1, files())
        assertEquals("oi", io { t.attachments.open(kept.id) }!!.second.readText())
    }

    @Test fun `na repetição, o anexo fica na concluída`() {
        val task = io { t.tasks.create(TaskInput("Luz", dueDate = "2026-12-03", recurrence = "FREQ=MONTHLY;BYMONTHDAY=3")) }
        add(task.id, "dezembro.pdf")
        val r = io { t.tasks.setDone(task.id, true) }!!
        assertEquals(1, r.task.attachments.size)
        assertEquals(0, r.next!!.attachments.size)
    }

    @Test fun `recusa grande demais, lista e tarefa que não existe, sem deixar arquivo`() {
        val task = io { t.tasks.create(TaskInput("X")) }
        val endless = object : InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray, off: Int, len: Int) = len
        }
        assertThrows(BadInput::class.java) { io { t.attachments.add(task.id, "x", null, endless) } }
        val list = io { t.tasks.create(TaskInput("Mercado", kind = Task.KIND_LIST)) }
        assertThrows(BadInput::class.java) { add(list.id, "x") }
        assertThrows(NoSuchElementException::class.java) { add(999, "x") }
        assertEquals(0, files())
        assertEquals(0, File(t.attachmentsDir, "tmp").list().orEmpty().size)
    }

    @Test fun `limpa o nome`() {
        assertEquals("x.pdf", AttachmentRepository.cleanName("../../etc/x.pdf"))
        assertEquals("y.txt", AttachmentRepository.cleanName("C:\\docs\\y.txt"))
        assertEquals("ab", AttachmentRepository.cleanName("a\r\nb"))
        assertEquals("arquivo", AttachmentRepository.cleanName(" "))
        AttachmentRepository.cleanName("a".repeat(400) + ".pdf").let { assertEquals(150, it.length); assertTrue(it.endsWith(".pdf")) }
    }
}
