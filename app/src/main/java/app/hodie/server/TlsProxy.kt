package app.hodie.server

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.Collections
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * HTTPS do painel (TASKS 2.4). O motor CIO do Ktor não fala TLS, então ele escuta só em
 * 127.0.0.1 e este proxy, com o TLS do próprio Java (Conscrypt no Android), fica na frente:
 * aceita a conexão cifrada em [port] e passa os bytes para a porta interna, nos dois sentidos.
 */
class TlsProxy(
    /** TLS para o IP em que a conexão chegou: o certificado acompanha a troca de rede. */
    private val ssl: (InetAddress) -> SSLContext,
    private val port: Int,
    private val targetPort: () -> Int,
    private val bind: InetAddress = InetAddress.getByName("0.0.0.0"),
    /** Falhas por conexão (handshake recusado etc.), para o logcat. */
    private val onError: (Throwable) -> Unit = {},
) : Closeable {

    private var server: ServerSocket? = null
    private val counter = AtomicInteger()
    private val workers: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "tls-proxy-${counter.incrementAndGet()}").apply { isDaemon = true }
    }
    private val open = Collections.synchronizedSet(mutableSetOf<Socket>())

    /** Porta em que está escutando (útil com [port] = 0 nos testes). */
    val localPort: Int get() = server?.localPort ?: -1

    fun start() {
        check(server == null) { "já ligado" }
        val s = ServerSocket(port, BACKLOG, bind)
        server = s
        Thread({ acceptLoop(s) }, "tls-proxy-accept").apply { isDaemon = true }.start()
    }

    private fun acceptLoop(s: ServerSocket) {
        while (!s.isClosed) {
            val client = try { s.accept() } catch (_: SocketException) { break } catch (_: Exception) { continue }
            if (open.size >= MAX_CONNECTIONS * 2) { client.closeQuietly(); continue }
            open += client
            workers.execute { serve(client) }
        }
    }

    private fun serve(plain: Socket) {
        var tls: Socket? = null
        var backend: Socket? = null
        try {
            plain.soTimeout = HANDSHAKE_TIMEOUT_MS
            val factory = ssl(plain.localAddress).socketFactory
            val client = (factory.createSocket(plain, null, plain.port, true) as SSLSocket).also { tls = it; open += it }
            client.useClientMode = false
            client.startHandshake()
            client.soTimeout = 0 // o CIO fecha a conexão parada; aí este lado fecha junto
            client.tcpNoDelay = true
            val b = Socket().also { backend = it; open += it }
            b.tcpNoDelay = true
            // 127.0.0.1 explícito: no Android getLoopbackAddress() é ::1, e o CIO escuta só em IPv4.
            b.connect(InetSocketAddress(LOOPBACK, targetPort()), CONNECT_TIMEOUT_MS)
            workers.execute { pump(b.getInputStream(), client.getOutputStream()); closeBoth(client, b) }
            pump(client.getInputStream(), b.getOutputStream())
        } catch (e: Exception) {
            // handshake recusado (o navegador ainda não aceitou o certificado), conexão caída…
            onError(e)
        } finally {
            tls?.let { closeBoth(it, backend) } // antes do socket de baixo, para avisar o fim ao navegador
            closeBoth(plain, null)
        }
    }

    private fun pump(input: InputStream, output: OutputStream) {
        val buf = ByteArray(BUFFER)
        try {
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                output.write(buf, 0, n)
                output.flush()
            }
        } catch (_: Exception) {
        }
    }

    private fun closeBoth(a: Socket, b: Socket?) {
        a.closeQuietly(); open -= a
        b?.closeQuietly(); if (b != null) open -= b
    }

    override fun close() {
        server?.closeQuietly()
        server = null
        synchronized(open) { open.toList() }.forEach { it.closeQuietly() }
        open.clear()
        workers.shutdownNow()
    }

    private fun Closeable.closeQuietly() = try { close() } catch (_: Exception) {}

    companion object {
        private val LOOPBACK: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        private const val BACKLOG = 50
        private const val MAX_CONNECTIONS = 64
        private const val HANDSHAKE_TIMEOUT_MS = 15_000
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val BUFFER = 32 * 1024
    }
}
