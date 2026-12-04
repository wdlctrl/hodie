package app.personalos.server

import app.personalos.data.db.PairedBrowser
import app.personalos.data.db.PairedBrowserDao
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/**
 * Login do painel por pareamento (PLANO.md 2.1):
 * 1. navegador: POST /api/auth/pair → recebe id + código de 6 dígitos
 * 2. celular mostra "Autorizar <nome>? Código ……" (via [pending])
 * 3. navegador consulta GET /api/auth/pair/{id}; se aprovado, recebe o token uma única vez
 *
 * Pedidos ficam só em memória e expiram em 2 minutos. No banco vai só o SHA-256 do token.
 */
class PairingManager(
    private val dao: PairedBrowserDao,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    enum class Status { PENDING, APPROVED, DENIED, EXPIRED }

    data class Request(
        val id: String,
        val code: String,
        val browserName: String,
        val expiresAt: Long,
        val status: Status = Status.PENDING,
        /** Preenchido na aprovação; entregue e apagado na primeira consulta. */
        internal val token: String? = null,
    )

    private val random = SecureRandom()
    private val requests = MutableStateFlow<Map<String, Request>>(emptyMap())

    /** Pedidos aguardando decisão no celular (para o diálogo da UI). */
    private val _pending = MutableStateFlow<List<Request>>(emptyList())
    val pending: StateFlow<List<Request>> = _pending.asStateFlow()

    fun start(browserName: String): Request? {
        prune()
        // Limite contra spam de pedidos na rede local.
        if (requests.value.values.count { it.status == Status.PENDING } >= MAX_PENDING) return null
        val req = Request(
            id = UUID.randomUUID().toString(),
            code = "%06d".format(random.nextInt(1_000_000)),
            browserName = browserName.take(60),
            expiresAt = clock() + TTL_MS,
        )
        requests.update { it + (req.id to req) }
        publish()
        return req
    }

    suspend fun approve(id: String) {
        val req = requests.value[id]?.takeIf { it.status == Status.PENDING && it.expiresAt > clock() } ?: return
        val token = newToken()
        val now = clock()
        dao.insert(PairedBrowser(name = req.browserName, tokenHash = hash(token), createdAt = now, lastSeenAt = now))
        requests.update { it + (id to req.copy(status = Status.APPROVED, token = token)) }
        publish()
    }

    fun deny(id: String) {
        requests.update { m -> m[id]?.let { m + (id to it.copy(status = Status.DENIED)) } ?: m }
        publish()
    }

    /** Estado do pedido para o navegador. O token só sai uma vez. */
    fun poll(id: String): Pair<Status, String?> {
        val req = requests.value[id] ?: return Status.EXPIRED to null
        if (req.status == Status.PENDING && req.expiresAt <= clock()) {
            requests.update { it - id }
            publish()
            return Status.EXPIRED to null
        }
        if (req.status != Status.PENDING) requests.update { it - id }
        return req.status to req.token
    }

    /** Valida o token do cookie e atualiza o "visto por último". Sem uso por 90 dias, o navegador é revogado. */
    suspend fun authenticate(token: String?): PairedBrowser? {
        if (token.isNullOrBlank()) return null
        val browser = dao.findActive(hash(token)) ?: return null
        val now = clock()
        if (now - browser.lastSeenAt > IDLE_EXPIRY_MS) {
            dao.revoke(browser.id, now)
            return null
        }
        if (now - browser.lastSeenAt > 60_000) dao.touch(browser.id, now)
        return browser
    }

    private fun prune() {
        val now = clock()
        requests.update { m -> m.filterValues { it.expiresAt > now - TTL_MS } }
    }

    private fun publish() {
        val now = clock()
        _pending.value = requests.value.values
            .filter { it.status == Status.PENDING && it.expiresAt > now }
            .sortedBy { it.expiresAt }
    }

    private fun newToken(): String {
        val bytes = ByteArray(32).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val TTL_MS = 2 * 60 * 1000L
        const val IDLE_EXPIRY_MS = 90L * 24 * 3600 * 1000
        const val MAX_PENDING = 3
        const val COOKIE = "pos_token"

        fun hash(token: String): String =
            MessageDigest.getInstance("SHA-256").digest(token.toByteArray())
                .joinToString("") { "%02x".format(it) }
    }
}
