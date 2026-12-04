package app.personalos.export

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Setting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Pasta onde o backup automático escreve. No aparelho, uma pasta escolhida pelo usuário (SAF). */
interface BackupFolder {
    /** Nome para mostrar (ex.: "Backups/hodie"). */
    val label: String
    fun names(): List<String>
    /** Cria [name], trocando o que já existir com esse nome. */
    fun create(name: String): OutputStream
    fun delete(name: String)
}

@Serializable
data class BackupStatus(
    /** Pasta do automático; null = desligado. */
    val folder: String? = null,
    val lastAutoAt: Long? = null,
    val lastExportAt: Long? = null,
    val error: String? = null,
    /** Cópias automáticas na pasta (null se não deu para ler). */
    val copies: Int? = null,
    /** Backups (export e automático) saem cifrados com a chave de recuperação. */
    val encrypted: Boolean = false,
    val keep: Int = AutoBackup.KEEP,
)

/**
 * Backup automático (PLANO.md 2.4): uma vez por dia, o mesmo .zip do export numa pasta do aparelho,
 * guardando os [KEEP] últimos. A pasta pode ser sincronizada com o PC (Syncthing).
 * Só apaga arquivos com o nome dele ([PREFIX]); o resto da pasta fica como está.
 */
class AutoBackup(
    private val db: AppDatabase,
    private val folderOf: (String) -> BackupFolder,
    private val write: suspend (OutputStream) -> Unit,
    /** Se o backup sai cifrado (muda o nome do arquivo para .zip.age). */
    private val encrypted: () -> Boolean = { false },
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()

    suspend fun status(): BackupStatus = withContext(Dispatchers.IO) {
        val s = db.settings()
        val dir = s.get(Setting.AUTO_BACKUP_DIR)
        val folder = dir?.let { runCatching { folderOf(it) }.getOrNull() }
        BackupStatus(
            folder = dir?.let { folder?.label ?: it },
            lastAutoAt = s.get(Setting.LAST_AUTO_BACKUP_AT)?.toLongOrNull(),
            lastExportAt = s.get(Setting.LAST_EXPORT_AT)?.toLongOrNull(),
            error = s.get(Setting.AUTO_BACKUP_ERROR),
            copies = folder?.let { f -> runCatching { f.names().count(::isOurs) }.getOrNull() },
            encrypted = encrypted(),
        )
    }

    /** Liga (com a pasta) ou desliga (null). Ligar já faz a primeira cópia. */
    suspend fun setFolder(uri: String?): BackupStatus {
        val s = db.settings()
        if (uri == null) {
            s.delete(Setting.AUTO_BACKUP_DIR)
            s.delete(Setting.AUTO_BACKUP_ERROR)
            return status()
        }
        s.put(Setting(Setting.AUTO_BACKUP_DIR, uri))
        return run(force = true)
    }

    /** Faz a cópia do dia se ainda não foi feita ([force]: faz de novo, trocando a de hoje). */
    suspend fun run(force: Boolean = false): BackupStatus {
        lock.withLock {
            withContext(Dispatchers.IO) {
                val s = db.settings()
                val dir = s.get(Setting.AUTO_BACKUP_DIR) ?: return@withContext
                val last = s.get(Setting.LAST_AUTO_BACKUP_AT)?.toLongOrNull()
                val at = now()
                if (!force && !isDue(last, at, zone())) return@withContext
                val day = Instant.ofEpochMilli(at).atZone(zone()).toLocalDate()
                val name = fileName(day, encrypted())
                var folder: BackupFolder? = null
                try {
                    folder = folderOf(dir)
                    // A de hoje no outro formato (ligou ou desligou a cifra) sai: uma por dia.
                    fileName(day, !encrypted()).let { other -> if (other in folder.names()) folder.delete(other) }
                    folder.create(name).use { write(it) }
                    s.put(Setting(Setting.LAST_AUTO_BACKUP_AT, at.toString()))
                    s.delete(Setting.AUTO_BACKUP_ERROR)
                    toDelete(folder.names()).forEach { runCatching { folder.delete(it) } }
                } catch (e: Exception) {
                    // Cópia pela metade não fica na pasta.
                    folder?.let { f -> runCatching { f.delete(name) } }
                    s.put(Setting(Setting.AUTO_BACKUP_ERROR, errorText(e)))
                }
            }
        }
        return status()
    }

    companion object {
        const val KEEP = 7
        const val PREFIX = "hodie-auto-"
        private val NAME = Regex("""hodie-auto-(\d{4}-\d{2}-\d{2})\.zip(\.age)?""")
        /** Hora da cópia diária: de madrugada, com o celular parado. */
        val RUN_AT: LocalTime = LocalTime.of(3, 30)

        fun fileName(day: LocalDate, encrypted: Boolean = false) = "$PREFIX$day.zip" + if (encrypted) BackupCrypto.EXTENSION else ""
        fun isOurs(name: String) = NAME.matches(name)

        /** Devida quando a última não é de hoje. */
        fun isDue(lastAt: Long?, now: Long, zone: ZoneId): Boolean =
            lastAt == null || Instant.ofEpochMilli(lastAt).atZone(zone).toLocalDate() < Instant.ofEpochMilli(now).atZone(zone).toLocalDate()

        /** As cópias automáticas além das [keep] mais novas. */
        fun toDelete(names: List<String>, keep: Int = KEEP): List<String> =
            names.filter(::isOurs).sortedDescending().drop(keep)

        /** Próximo [RUN_AT] depois de [now]. */
        fun nextRun(now: Long, zone: ZoneId): Long {
            val t = Instant.ofEpochMilli(now).atZone(zone)
            var next = t.toLocalDate().atTime(RUN_AT).atZone(zone)
            if (!next.isAfter(t)) next = t.toLocalDate().plusDays(1).atTime(RUN_AT).atZone(zone)
            return next.toInstant().toEpochMilli()
        }

        private fun errorText(e: Exception) = when (e) {
            is SecurityException -> "sem acesso à pasta. escolha a pasta de novo."
            else -> e.message ?: e::class.simpleName.orEmpty()
        }
    }
}

/** Pasta escolhida pelo usuário (ACTION_OPEN_DOCUMENT_TREE, com permissão persistente). */
class SafFolder(private val context: Context, uri: String) : BackupFolder {
    private val tree = Uri.parse(uri)
    private val docId = DocumentsContract.getTreeDocumentId(tree)
    private val resolver get() = context.contentResolver

    /** "primary:Backups/hodie" → "Backups/hodie"; em cartão, fica o volume na frente. */
    override val label: String = docId.substringAfter("primary:").let { if (it.isEmpty()) "armazenamento interno" else it }

    private fun children(): Map<String, String> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val cols = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        return resolver.query(uri, cols, null, null, null)?.use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(1), c.getString(0)) }
        } ?: throw IllegalStateException("não deu para ler a pasta")
    }

    override fun names() = children().keys.toList()

    override fun create(name: String): OutputStream {
        delete(name)
        val dir = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
        val doc = DocumentsContract.createDocument(resolver, dir, "application/zip", name)
            ?: throw IllegalStateException("não deu para criar o arquivo na pasta")
        return resolver.openOutputStream(doc, "w") ?: throw IllegalStateException("não deu para escrever na pasta")
    }

    override fun delete(name: String) {
        val id = children()[name] ?: return
        DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id))
    }
}
