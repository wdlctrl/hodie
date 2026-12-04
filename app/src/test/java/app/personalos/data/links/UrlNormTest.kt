package app.personalos.data.links

import org.junit.Assert.assertEquals
import org.junit.Test

class UrlNormTest {
    @Test fun normaliza() {
        assertEquals("https://example.com/a?x=1", UrlNorm.normalize("HTTPS://Example.COM/a?utm_source=x&x=1&fbclid=abc#"))
        assertEquals("https://example.com/", UrlNorm.normalize("https://example.com"))
        assertEquals("https://example.com/p#secao", UrlNorm.normalize("https://example.com:443/p#secao"))
        assertEquals("http://example.com:8080/", UrlNorm.normalize("http://example.com:8080"))
        assertEquals("example.com", UrlNorm.domainOf("https://www.Example.com/x"))
    }
}
