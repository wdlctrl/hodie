package app.personalos.server

import app.personalos.security.MemoryBox
import app.personalos.security.PanelTls
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.testing.testApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.KeyStore
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import kotlin.concurrent.thread

class HttpsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val tls by lazy { PanelTls(File(tmp.root, "tls.bin"), MemoryBox()) }
    private val closeables = mutableListOf<AutoCloseable>()

    @After fun close() = closeables.forEach { runCatching { it.close() } }

    /** Servidor de eco no lugar do CIO: devolve em maiúsculas o que recebe. */
    private fun echoBackend(): Int {
        val s = ServerSocket(0, 50, InetAddress.getLoopbackAddress()).also { closeables += it }
        thread(isDaemon = true) {
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    c.use { sock ->
                        val input = sock.getInputStream(); val out = sock.getOutputStream()
                        val buf = ByteArray(1024)
                        while (true) {
                            val n = input.read(buf); if (n < 0) break
                            out.write(String(buf, 0, n).uppercase().toByteArray()); out.flush()
                        }
                    }
                }
            }
        }
        return s.localPort
    }

    private fun proxy(target: Int) = TlsProxy(tls.sslContext(), 0, { target }, InetAddress.getLoopbackAddress())
        .also { it.start(); closeables += it }

    /** Cliente que confia só no certificado do painel (como depois de aceitar no navegador). */
    private fun trustingClient(): SSLContext {
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null); setCertificateEntry("painel", tls.identity().cert) }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(ks) }
        return SSLContext.getInstance("TLS").apply { init(null, tmf.trustManagers, null) }
    }

    @Test
    fun `proxy passa os bytes cifrados nos dois sentidos`() {
        val p = proxy(echoBackend())
        repeat(2) { // duas conexões seguidas
            (trustingClient().socketFactory.createSocket("127.0.0.1", p.localPort) as SSLSocket).use { s ->
                s.soTimeout = 5_000
                s.getOutputStream().apply { write("ola painel".toByteArray()); flush() }
                val buf = ByteArray(64)
                val n = s.getInputStream().read(buf)
                assertEquals("OLA PAINEL", String(buf, 0, n))
                assertEquals(tls.identity().cert, s.session.peerCertificates[0])
            }
        }
    }

    @Test
    fun `cliente que recusa o certificado não derruba o proxy`() {
        val p = proxy(echoBackend())
        try {
            (SSLContext.getDefault().socketFactory.createSocket("127.0.0.1", p.localPort) as SSLSocket).use { it.startHandshake() }
            fail("o certificado autoassinado não deveria ser aceito sem conferir")
        } catch (_: javax.net.ssl.SSLException) {
        }
        (trustingClient().socketFactory.createSocket("127.0.0.1", p.localPort) as SSLSocket).use { s ->
            s.soTimeout = 5_000
            s.getOutputStream().apply { write("ok".toByteArray()); flush() }
            val buf = ByteArray(8)
            assertEquals("OK", String(buf, 0, s.getInputStream().read(buf)))
        }
    }

    @Test
    fun `endereço http antigo redireciona para https`() = testApplication {
        application { redirectModule(8443) }
        val c = createClient { followRedirects = false }
        val r = c.get("/tasks?x=1") { header(HttpHeaders.Host, "192.168.0.10:8080") }
        assertEquals(HttpStatusCode.Found, r.status)
        assertEquals("https://192.168.0.10:8443/tasks?x=1", r.headers[HttpHeaders.Location])
    }
}
