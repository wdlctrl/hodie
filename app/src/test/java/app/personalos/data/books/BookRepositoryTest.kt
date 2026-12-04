package app.personalos.data.books

import app.personalos.data.db.Book
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TestDb
import app.personalos.data.tasks.io
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class BookRepositoryTest {
    private val t = TestDb()
    private val repo = t.books

    @After fun close() = t.close()

    private fun bad(block: suspend () -> Unit) {
        try { io(block); fail("esperava BadInput") } catch (_: BadInput) {}
    }

    @Test fun estantes_separam_e_abandonado_fica_em_lidos() = io {
        repo.create(BookInput("Fila 1"))
        repo.create(BookInput("Lendo", status = Book.STATUS_READING, startedDate = "2026-11-20"))
        repo.create(BookInput("Lido", status = Book.STATUS_FINISHED, finishedDate = "2026-10-01", rating = 4.5))
        repo.create(BookInput("Largado", status = Book.STATUS_ABANDONED, finishedDate = "2026-11-01"))
        repo.create(BookInput("Lido 2025", status = Book.STATUS_FINISHED, finishedDate = "2025-05-01"))
        val s = repo.shelf()
        assertEquals(listOf("Lendo"), s.reading.map { it.title })
        assertEquals(listOf("Fila 1"), s.queue.map { it.title })
        assertEquals(listOf("Largado", "Lido", "Lido 2025"), s.finished.map { it.title })
        assertEquals(1, s.finishedThisYear)
        assertEquals(2026, s.year)
    }

    @Test fun acoes_mudam_datas() = io {
        val b = repo.create(BookInput("Livro"))
        val r = repo.setStatus(b.id, Book.STATUS_READING)!!
        assertEquals("2026-12-03", r.startedDate)
        val f = repo.setStatus(b.id, Book.STATUS_FINISHED)!!
        assertEquals("2026-12-03", f.finishedDate)
        assertEquals("2026-12-03", f.startedDate)
        t.now = t.at("2026-12-10T10:00")
        val again = repo.setStatus(b.id, Book.STATUS_READING)!!
        assertEquals("2026-12-10", again.startedDate)
        assertNull(again.finishedDate)
    }

    @Test fun validacao() {
        bad { repo.create(BookInput("  ")) }
        bad { repo.create(BookInput("x", status = "lendo")) }
        bad { repo.create(BookInput("x", rating = 4.3)) }
        bad { repo.create(BookInput("x", format = "audiobook")) }
        bad { repo.create(BookInput("x", status = Book.STATUS_FINISHED, startedDate = "2026-05-02", finishedDate = "2026-05-01")) }
        io {
            val b = repo.create(BookInput(" x ", isbn = "978-85-359", status = Book.STATUS_QUEUE, finishedDate = "2026-01-01", tags = listOf("#ficção", "Ficção", "")))
            assertEquals("x", b.title)
            assertEquals("97885359", b.isbn)
            assertNull(b.finishedDate) // fila não tem término
            assertEquals(listOf("ficção"), b.tags.map { it.name })
        }
    }

    @Test fun capa_troca_e_some_ao_apagar() = io {
        val b = repo.create(BookInput("Com capa"))
        assertNull(b.coverVersion)
        try { repo.setCover(b.id, "não é imagem".toByteArray()); fail() } catch (_: BadInput) {}
        val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
        val v = repo.setCover(b.id, jpg)!!
        assertNotNull(v.coverVersion)
        val f = repo.cover(b.id)!!
        assertTrue(f.isFile)
        assertTrue(f.name.matches(Regex("[A-Za-z0-9._-]{1,100}")))
        assertTrue(repo.delete(b.id))
        assertFalse(f.exists())
    }

    @Test fun nota_em_meias_estrelas() = io {
        val b = repo.create(BookInput("Nota"))
        assertEquals(3.5, repo.setRating(b.id, 3.5)!!.rating!!, 0.0)
        assertNull(repo.setRating(b.id, 0.0)!!.rating)
    }

    @Suppress("unused") private fun file(name: String) = File(t.coversDir, name)
}
