package app.personalos.data.links

import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TestDb
import app.personalos.data.tasks.io
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DeeprImporterTest {
    private val t = TestDb()
    private val importer = DeeprImporter(t.db, now = { t.now }, zone = { t.zone })

    @After fun close() = t.close()

    private val csv = "﻿" + """
        "Link","CreatedAt","OpenedCount","Name","Notes","Tags","Thumbnail","isFavourite","profileName"
        "https://example.com/a?utm_source=x","2025-10-23 16:18:20","3","Artigo A","Nota com ""aspas"", e vírgula","privacidade, Segurança","","0","Profile"
        "https://example.org/b","2025-10-24 09:00:00","0","Artigo B","","","https://example.org/thumb.jpg","0","Testes"
        "não é link","2025-10-24 09:00:00","0","x","","","","0","Profile"
    """.trimIndent()

    @Test fun importa_e_reimporta() = io {
        val r = importer.import(csv)
        assertEquals(DeeprImportReport(created = 2, updated = 0, skipped = 1), r)
        val links = t.links.board().unread.associateBy { it.domain }
        val a = links.getValue("example.com")
        assertEquals("https://example.com/a", a.url)
        assertEquals("Artigo A", a.title)
        assertEquals("Nota com \"aspas\", e vírgula", a.description)
        assertEquals(setOf("privacidade", "segurança"), a.tags.map { it.name }.toSet())
        assertEquals(t.at("2025-10-23T16:18:20"), a.createdAt)
        assertEquals("deepr", a.origin)
        assertEquals(listOf("testes"), links.getValue("example.org").tags.map { it.name })

        val again = importer.import(csv)
        assertEquals(0, again.created)
        assertEquals(2, again.updated)
        assertEquals(2, t.db.links().all().size)
    }

    @Test fun recusa_outro_csv() {
        try { io { importer.import("a,b\n1,2") }; fail() } catch (_: BadInput) {}
    }

    @Test fun csv_com_quebra_de_linha() {
        assertEquals(listOf(listOf("a", "linha 1\nlinha 2"), listOf("b", "")), Csv.parse("a,\"linha 1\nlinha 2\"\r\nb,\n"))
    }

    /** O CSV real (fora do git). Só confere contagens. */
    @Test fun csv_real() = io {
        val f = File("../arqivs/deepr.csv").takeIf { it.isFile } ?: File("arqivs/deepr.csv")
        assumeTrue(f.isFile)
        val r = importer.import(f.readText())
        assertEquals(58, r.created)
        assertEquals(0, r.skipped)
        assertTrue(t.links.board().unread.all { it.title != null })
    }
}
