package app.personalos.data.links

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageParserTest {
    @Test fun titulo_prefere_og() {
        val html = """<html><head><title>Antigo &amp; feio</title><meta property="og:title" content="Título &quot;bom&quot;"></head></html>"""
        assertEquals("Título \"bom\"", PageParser.title(html))
        assertEquals("Só o title — certo", PageParser.title("<title>\n  Só o title &mdash; certo </title>"))
        assertNull(PageParser.title("<html><body>nada</body></html>"))
    }

    @Test fun icones_em_ordem() {
        val html = """
            <link rel="icon" href="/favicon-16.png" sizes="16x16">
            <link rel="icon" href="/favicon-32.png" sizes="32x32">
            <link rel="icon" type="image/svg+xml" href="/icon.svg">
            <link rel='apple-touch-icon' href='https://cdn.example.com/apple.png'>
        """
        assertEquals(
            listOf("https://cdn.example.com/apple.png", "https://example.com/favicon-32.png", "https://example.com/favicon-16.png", "https://example.com/favicon.ico"),
            PageParser.icons(html, "https://example.com/blog/post"),
        )
    }

    @Test fun charset_do_meta() {
        val body = "<meta charset=\"iso-8859-1\"><title>Ação</title>".toByteArray(Charsets.ISO_8859_1)
        assertEquals("Ação", PageParser.title(PageParser.text(body, "text/html")))
    }
}
