package app.personalos.data.books

import app.personalos.data.db.Book
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TestDb
import app.personalos.data.tasks.io
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class OpenReadsImporterTest {
    private val t = TestDb()
    private val importer = OpenReadsImporter(t.db, t.coversDir, now = { t.now }, zone = { t.zone })

    @After fun close() = t.close()

    private val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 9, 9)

    /** Um objeto com todos os campos do OpenReads; `extra` sobrescreve (valores já em JSON). */
    private fun book(id: Int, title: String, status: Int, extra: Map<String, String> = emptyMap()): String {
        val base = linkedMapOf(
            "id" to "$id", "title" to "\"$title\"", "subtitle" to "null", "author" to "\"Autora\"", "description" to "null",
            "status" to "$status", "rating" to "null", "favourite" to "0", "deleted" to "0", "pages" to "null",
            "publication_year" to "null", "isbn" to "null", "olid" to "null", "tags" to "null", "my_review" to "null",
            "notes" to "null", "blur_hash" to "null", "has_cover" to "0", "book_type" to "\"paperback\"", "readings" to "\"\"",
            "date_added" to "\"2025-01-02T10:00:00.000000\"", "date_modified" to "\"2025-01-02T10:00:00.000000\"",
        )
        base.putAll(extra)
        return base.entries.joinToString(",", "{", "}") { (k, v) -> "\"$k\":$v" }
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((n, b) in entries) { z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() }
        }
        return out.toByteArray()
    }

    private fun sample(): ByteArray {
        val books = listOf(
            book(1, "Lido", 0, mapOf(
                "rating" to "45", "has_cover" to "1", "book_type" to "\"ebook\"", "pages" to "320",
                "readings" to "\"2025-03-01T00:00:00.000|2025-03-20T00:00:00.000|\"", "tags" to "\"ficção|||||clássico\"",
            )),
            book(2, "Lendo", 1, mapOf("readings" to "\"2026-11-01T00:00:00.000||\"")),
            book(3, "Fila", 2),
            book(4, "Largado", 3, mapOf(
                "book_type" to "\"audiobook\"", "readings" to "\"2025-06-01T00:00:00.000|2025-06-10T00:00:00.000|\"",
            )),
            book(5, "Apagado", 0, mapOf("deleted" to "1")),
        )
        return zip(
            "books.backup" to books.joinToString("@@@@@").toByteArray(),
            "info.txt" to "App version: 2.11.0\nBackup version: 5".toByteArray(),
            "1.jpg" to jpg,
        )
    }

    @Test fun importa_status_datas_nota_tags_capa() = io {
        val r = importer.import(sample())
        assertEquals(OpenReadsImportReport(created = 4, updated = 0, covers = 1, skipped = 1), r)
        val shelf = t.books.shelf()
        assertEquals(listOf("Lendo"), shelf.reading.map { it.title })
        assertEquals("2026-11-01", shelf.reading[0].startedDate)
        assertEquals(listOf("Fila"), shelf.queue.map { it.title })
        val lido = shelf.finished.first { it.title == "Lido" }
        assertEquals(Book.STATUS_FINISHED, lido.status)
        assertEquals(4.5, lido.rating!!, 0.0)
        assertEquals("2025-03-01", lido.startedDate)
        assertEquals("2025-03-20", lido.finishedDate)
        assertEquals(Book.FORMAT_EBOOK, lido.format)
        assertEquals(320, lido.pages)
        assertEquals(setOf("ficção", "clássico"), lido.tags.map { it.name }.toSet())
        assertNotNull(lido.coverVersion)
        assertTrue(File(t.coversDir, "openreads-1.jpg").isFile)
        val largado = shelf.finished.first { it.title == "Largado" }
        assertEquals(Book.STATUS_ABANDONED, largado.status)
        assertNull(largado.format)
    }

    @Test fun reimportar_nao_duplica() = io {
        importer.import(sample())
        val r = importer.import(sample())
        assertEquals(0, r.created)
        assertEquals(4, r.updated)
        assertEquals(4, t.db.books().all().size)
    }

    @Test fun recusa_o_que_nao_e_backup() {
        for (bytes in listOf("oi".toByteArray(), zip("outro.txt" to "x".toByteArray()))) {
            try { io { importer.import(bytes) }; fail() } catch (_: BadInput) {}
        }
    }

    /** O backup real (fora do git). Só confere contagens. */
    @Test fun backup_real() = io {
        val f = File("../arqivs/Openreads.zip").takeIf { it.isFile } ?: File("arqivs/Openreads.zip")
        assumeTrue(f.isFile)
        val r = importer.import(f.readBytes())
        assertEquals(101, r.created + r.skipped)
        assertTrue(r.covers > 0)
        val s = t.books.shelf()
        assertEquals(r.created, s.reading.size + s.queue.size + s.finished.size)
    }
}
