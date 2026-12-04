package app.personalos.server

import app.personalos.export.BackupCrypto
import app.personalos.export.BackupRestorer
import app.personalos.export.InvalidBackup
import app.personalos.export.BackupSummary
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Restaurar pelo painel, com aprovação no celular (PLANO.md 2.4, pergunta 6 dos rascunhos):
 * 1. navegador: POST /api/restore com o .zip → validado, vira pedido pendente com o resumo
 * 2. celular mostra "Restaurar backup de …?" (via [pending])
 * 3. aprovado, a restauração roda em [scope]; o navegador acompanha por GET /api/restore/{id}
 *
 * Um pedido por vez: um envio novo descarta o pendente anterior.
 *
 * Backup cifrado (.zip.age): o pedido nasce sem resumo e trancado. A chave de recuperação é digitada
 * no celular ([unlock]), nunca no navegador; aberto, segue como um backup comum.
 */
class RestoreManager(
    private val restorer: BackupRestorer,
    private val workDir: File,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    enum class Status { PENDING, RUNNING, DONE, DENIED, FAILED, EXPIRED }

    data class Request(
        val id: String,
        val browserName: String,
        /** null enquanto o backup cifrado não foi aberto. */
        val summary: BackupSummary?,
        val expiresAt: Long,
        val encrypted: Boolean = false,
        val status: Status = Status.PENDING,
        val error: String? = null,
        internal val file: File,
    )

    private val _current = MutableStateFlow<Request?>(null)

    /** Pedido aguardando decisão no celular (para o diálogo da UI). */
    private val _pending = MutableStateFlow<Request?>(null)
    val pending: StateFlow<Request?> = _pending.asStateFlow()

    /**
     * Grava o upload com [write], valida e cria o pedido.
     * Lança [app.personalos.export.InvalidBackup] se o arquivo não servir, ou [IllegalStateException]
     * se uma restauração já estiver rodando.
     */
    suspend fun submit(browserName: String, write: suspend (File) -> Unit): Request {
        check(_current.value?.status != Status.RUNNING) { "Já há uma restauração em andamento." }
        workDir.mkdirs()
        val file = File(workDir, "upload-${UUID.randomUUID()}.zip")
        try {
            write(file)
            val encrypted = withContext(io) { BackupCrypto.isEncrypted(file) }
            val summary = if (encrypted) null else withContext(io) { restorer.inspect(file) }
            val req = Request(
                id = UUID.randomUUID().toString(),
                browserName = browserName.take(60),
                summary = summary,
                expiresAt = clock() + TTL_MS,
                encrypted = encrypted,
                file = file,
            )
            discard(_current.value)
            set(req)
            return req
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
    }

    /** Abre o backup cifrado com a chave secreta. Devolve a mensagem de erro, ou null se abriu. */
    suspend fun unlock(id: String, secretKey: String): String? {
        val req = _current.value?.takeIf { it.id == id && it.status == Status.PENDING && it.encrypted } ?: return "pedido expirado."
        if (req.expiresAt <= clock()) { expire(req); return "pedido expirado." }
        val plain = File(workDir, "upload-${UUID.randomUUID()}.zip")
        return try {
            val summary = withContext(io) {
                BackupCrypto.decrypt(req.file, plain, secretKey)
                restorer.inspect(plain)
            }
            req.file.delete()
            set(req.copy(summary = summary, encrypted = false, file = plain))
            null
        } catch (e: InvalidBackup) {
            plain.delete()
            e.message
        }
    }

    fun approve(id: String) {
        val req = _current.value?.takeIf { it.id == id && it.status == Status.PENDING && !it.encrypted } ?: return
        if (req.expiresAt <= clock()) return expire(req)
        set(req.copy(status = Status.RUNNING))
        scope.launch {
            val result = runCatching { withContext(io) { restorer.apply(req.file) } }
            req.file.delete()
            set(
                result.fold(
                    onSuccess = { req.copy(status = Status.DONE) },
                    onFailure = { req.copy(status = Status.FAILED, error = it.message ?: it::class.simpleName) },
                ),
            )
        }
    }

    fun deny(id: String) {
        val req = _current.value?.takeIf { it.id == id && it.status == Status.PENDING } ?: return
        req.file.delete()
        set(req.copy(status = Status.DENIED))
    }

    fun poll(id: String): Request? {
        val req = _current.value?.takeIf { it.id == id } ?: return null
        if (req.status == Status.PENDING && req.expiresAt <= clock()) {
            expire(req)
            return _current.value
        }
        return req
    }

    private fun expire(req: Request) {
        req.file.delete()
        set(req.copy(status = Status.EXPIRED))
    }

    private fun discard(req: Request?) {
        if (req?.status == Status.PENDING) req.file.delete()
    }

    private fun set(req: Request) {
        _current.value = req
        _pending.value = req.takeIf { it.status == Status.PENDING }
    }

    companion object {
        const val TTL_MS = 5 * 60 * 1000L
    }
}
