package app.personalos.data.links

import app.personalos.data.db.Capture
import app.personalos.data.db.Link
import app.personalos.data.inbox.InboxService
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TestDb
import app.personalos.data.tasks.io
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class LinkRepositoryTest {
    private val t = TestDb()
    private val repo = t.links

    @After fun close() = t.close()

    @Test fun cria_normaliza_e_nao_duplica() = io {
        val a = repo.create(LinkInput("example.com/artigo?utm_source=x", tags = listOf("ler")))
        assertEquals("https://example.com/artigo", a.url)
        assertEquals("example.com", a.domain)
        val b = repo.create(LinkInput("https://EXAMPLE.com/artigo", tags = listOf("#dev")))
        assertEquals(a.id, b.id)
        assertEquals(setOf("ler", "dev"), b.tags.map { it.name }.toSet())
        assertEquals(2, t.linksAdded)
        try { repo.create(LinkInput("ftp://x.com/a")); fail() } catch (_: BadInput) {}
        try { repo.create(LinkInput("  ")); fail() } catch (_: BadInput) {}
    }

    @Test fun arquivar_e_quadro() = io {
        val a = repo.create(LinkInput("https://a.com/1"))
        repo.create(LinkInput("https://b.com/2"))
        t.now += 1000
        val arch = repo.setArchived(a.id, true)!!
        assertEquals(Link.STATUS_ARCHIVED, arch.status)
        assertNotNull(arch.archivedAt)
        val board = repo.board()
        assertEquals(listOf("b.com"), board.unread.map { it.domain })
        assertEquals(listOf("a.com"), board.archived.map { it.domain })
        assertEquals(2, board.week.size)
        assertNull(repo.setArchived(a.id, false)!!.archivedAt)
    }

    @Test fun origem_vem_da_inbox() = io {
        var added = 0
        val inbox = InboxService(t.db, t.tasks, t.lists, now = { t.now }, onLinkAdded = { added++ })
        inbox.capture("https://site.com/x?utm_medium=y Ler depois", Capture.ORIGIN_SHARE)
        val l = repo.board().unread.single()
        assertEquals("https://site.com/x", l.url)
        assertEquals(Capture.ORIGIN_SHARE, l.origin)
        assertEquals(1, added)
    }

    @Test fun enriquece_titulo_e_icone() = io {
        val l = repo.create(LinkInput("https://site.com/post"))
        val pages = mapOf(
            "https://site.com/post" to Fetched("<title>Um post</title><link rel=icon href=/i.png>".toByteArray(), "text/html; charset=utf-8", "https://site.com/post"),
            "https://site.com/i.png" to Fetched(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10, 0, 0), "image/png", "https://site.com/i.png"),
        )
        val store = FaviconStore(File(t.coversDir, "fav"))
        LinkEnricher(t.db, store, fetcher = { url, _ -> pages[url] }, now = { t.now }).run()
        assertEquals("Um post", repo.get(l.id)!!.title)
        assertTrue(store.file("site.com")!!.name.endsWith(".png"))
        // Sem rede: marca o domínio para não tentar a toda hora.
        repo.create(LinkInput("https://offline.com/x"))
        LinkEnricher(t.db, store, fetcher = { _, _ -> null }, now = { t.now }).run()
        assertTrue(store.missing("offline.com", t.now))
        assertNull(store.file("../etc"))
    }
}
