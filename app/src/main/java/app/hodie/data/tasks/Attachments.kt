package app.hodie.data.tasks

import app.hodie.data.db.AppDatabase
import app.hodie.data.db.Task
import app.hodie.data.db.TaskAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.InputStream
import java.net.URLConnection
import java.util.UUID

@Serializable
data class AttachmentView(val id: Long, val name: String, val mime: String, val size: Long) {
    constructor(a: TaskAttachment) : this(a.id, a.name, a.mime, a.size)
}

/** Anexos das tarefas: a linha no banco e o arquivo em [dir]. */
class AttachmentRepository(
    private val db: AppDatabase,
    private val dir: File,
    /** Onde o arquivo fica enquanto chega. */
    private val tmpDir: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao get() = db.attachments()
    /** Guardar e varrer não se cruzam: um arquivo ainda sem linha no banco não é lixo. */
    private val lock = Mutex()

    suspend fun add(taskId: Long, name: String, mime: String?, input: InputStream): AttachmentView = withContext(Dispatchers.IO) {
        val task = db.tasks().get(taskId) ?: throw NoSuchElementException()
        val inList = task.parentId?.let { db.tasks().get(it) }?.kind == Task.KIND_LIST
        if (task.kind == Task.KIND_STAGE || task.kind == Task.KIND_LIST || inList) throw BadInput("Etapa e lista não têm anexos.")
        val clean = cleanName(name)
        tmpDir.mkdirs()
        val tmp = File.createTempFile("anexo", null, tmpDir)
        try {
            val size = tmp.outputStream().use { copy(input, it) }
            lock.withLock {
                dir.mkdirs()
                // Com a extensão: é dela que o Android tira o tipo ao abrir em outro app.
                val ext = clean.substringAfterLast('.', "").takeIf(EXTENSION::matches)?.let { ".${it.lowercase()}" }.orEmpty()
                val target = File(dir, "task-$taskId-${UUID.randomUUID()}$ext")
                try {
                    if (!tmp.renameTo(target)) tmp.copyTo(target)
                    val row = TaskAttachment(taskId = taskId, name = clean, mime = cleanMime(mime, clean), size = size, file = target.name, createdAt = now())
                    AttachmentView(row.copy(id = dao.insert(row)))
                } catch (e: Exception) {
                    target.delete()
                    throw e
                }
            }
        } finally {
            tmp.delete()
        }
    }

    /** O anexo e o arquivo dele; null se um dos dois não existe. */
    suspend fun open(id: Long): Pair<AttachmentView, File>? {
        val a = dao.get(id) ?: return null
        val f = File(dir, a.file).takeIf { it.isFile } ?: return null
        return AttachmentView(a) to f
    }

    suspend fun delete(id: Long): Boolean = withContext(Dispatchers.IO) {
        val a = dao.get(id) ?: return@withContext false
        if (dao.delete(id) == 0) return@withContext false
        File(dir, a.file).delete()
        true
    }

    /** Apaga os arquivos sem linha no banco (a tarefa foi apagada, e a linha foi junto). */
    suspend fun sweep() = withContext(Dispatchers.IO) {
        lock.withLock {
            val known = dao.all().mapTo(HashSet()) { it.file }
            dir.listFiles().orEmpty().filter { it.name !in known }.forEach { it.delete() }
        }
    }

    private fun copy(input: InputStream, out: java.io.OutputStream): Long {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return total
            total += n
            if (total > MAX_BYTES) throw BadInput(TOO_BIG)
            out.write(buffer, 0, n)
        }
    }

    companion object {
        /** Todo anexo vai em cada cópia do backup, e são várias: por isso o limite. */
        const val MAX_BYTES = 25_000_000L
        const val TOO_BIG = "Arquivo grande demais (máx. 25 MB)."
        private const val MAX_NAME = 150
        private val EXTENSION = Regex("[A-Za-z0-9]{1,10}")
        private val MIME = Regex("[a-z0-9.+-]+/[a-z0-9.+-]+")

        /** Só o nome, sem pastas nem caracteres de controle; o longo é cortado sem perder a extensão. */
        fun cleanName(name: String): String {
            val base = name.substringAfterLast('/').substringAfterLast('\\').filter { !it.isISOControl() }.trim()
            if (base.isEmpty()) return "arquivo"
            if (base.length <= MAX_NAME) return base
            val ext = base.substringAfterLast('.', "").takeIf { it.length in 1..10 }?.let { ".$it" }.orEmpty()
            return base.take(MAX_NAME - ext.length) + ext
        }

        private fun cleanMime(mime: String?, name: String): String {
            val given = mime?.substringBefore(';')?.trim()?.lowercase()?.takeIf { MIME.matches(it) && it != "application/octet-stream" }
            return given ?: URLConnection.guessContentTypeFromName(name) ?: "application/octet-stream"
        }
    }
}
