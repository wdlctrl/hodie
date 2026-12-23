package app.hodie.export

import android.content.Context
import android.database.Cursor
import app.hodie.data.db.AppDatabase
import app.hodie.data.db.Setting
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Export completo (PLANO.md 2.4): um .zip com
 * - hodie.json   todas as tabelas, legível, com schema_version
 * - hodie.sqlite cópia consistente do banco (VACUUM INTO), sempre sem cifra, mesmo com o banco cifrado
 * - covers/<arquivo>    capas dos livros (books.cover_file)
 *
 * O JSON é gerado lendo sqlite_master, então tabela nova entra no export sem mexer aqui.
 * paired_browsers fica de fora (hashes de token não devem sair do celular).
 */
class Exporter(
    private val context: Context,
    private val db: AppDatabase,
    /** Banco cifrado (SQLCipher): como tirar a cópia sem cifra, já que VACUUM INTO sairia cifrado. */
    private val plainCopy: ((androidx.sqlite.db.SupportSQLiteDatabase, File) -> Unit)? = null,
) {

    private val json = Json { prettyPrint = true }

    /** Chave pública age dos backups ([Setting.BACKUP_PUBLIC_KEY]); null = backups sem cifra. */
    @Volatile var publicKey: String? = null
        private set

    suspend fun loadKey() { publicKey = db.settings().get(Setting.BACKUP_PUBLIC_KEY) }

    /** Liga a cifra dos backups com [key] (pública), ou desliga com null. */
    suspend fun setKey(key: String?) {
        if (key == null) db.settings().delete(Setting.BACKUP_PUBLIC_KEY)
        else db.settings().put(Setting(Setting.BACKUP_PUBLIC_KEY, BackupCrypto.checkPublic(key)))
        publicKey = key?.trim()
    }

    fun fileName(today: LocalDate = LocalDate.now()) =
        "hodie-$today.zip" + if (publicKey != null) BackupCrypto.EXTENSION else ""

    /** O export de verdade (painel e backup automático): cifrado quando há chave. */
    suspend fun writeBackup(out: OutputStream, markExported: Boolean = true) {
        val key = publicKey
        writeZip(if (key != null) BackupCrypto.encrypt(out, key) else out, markExported)
    }

    /** Capas dos livros; books.cover_file guarda só o nome do arquivo. */
    val coversDir: File get() = File(context.filesDir, "covers")

    /** Anexos das tarefas; task_attachments.file guarda só o nome do arquivo. */
    val attachmentsDir: File get() = File(context.filesDir, "attachments")

    /** [markExported] = false para cópias internas (ex.: antes de restaurar), que não contam como backup feito. */
    suspend fun writeZip(out: OutputStream, markExported: Boolean = true) {
        val sqlite = snapshotSqlite()
        try {
            ZipOutputStream(out.buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("hodie.json"))
                zip.write(json.encodeToString(JsonObject.serializer(), dumpJson()).toByteArray())
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("hodie.sqlite"))
                sqlite.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()

                putFiles(zip, coversDir, COVERS_PREFIX)
                putFiles(zip, attachmentsDir, ATTACHMENTS_PREFIX)
            }
        } finally {
            sqlite.delete()
        }
        if (markExported) db.settings().put(Setting(Setting.LAST_EXPORT_AT, System.currentTimeMillis().toString()))
    }

    private fun putFiles(zip: ZipOutputStream, dir: File, prefix: String) {
        for (f in dir.listFiles().orEmpty().filter { it.isFile && isSafeName(it.name) }.sortedBy { it.name }) {
            // Apagado enquanto o backup corria: fica de fora, sem derrubar o resto.
            val input = try { f.inputStream() } catch (_: java.io.FileNotFoundException) { continue }
            input.use {
                zip.putNextEntry(ZipEntry(prefix + f.name))
                it.copyTo(zip)
                zip.closeEntry()
            }
        }
    }

    private fun snapshotSqlite(): File =
        File(context.cacheDir, "export-${System.nanoTime()}.sqlite").also(::snapshotTo)

    /** Cópia consistente do banco em [target] (que não pode existir). Usada também antes de restaurar. */
    fun snapshotTo(target: File) {
        plainCopy?.let { return it(db.openHelper.writableDatabase, target) }
        // Caminho vem dos diretórios do app; VACUUM não aceita bind em todas as versões.
        db.openHelper.writableDatabase.execSQL("VACUUM INTO '${target.absolutePath.replace("'", "''")}'")
    }

    private fun dumpJson(): JsonObject {
        val sql = db.openHelper.readableDatabase
        val version = sql.version
        val tables = sql.query("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name").use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }.filter { it !in AppDatabase.EXPORT_EXCLUDED }

        return buildJsonObject {
            put("app", "hodie")
            put("schema_version", version)
            put("exported_at", Instant.now().toString())
            put("tables", JsonObject(tables.associateWith { table ->
                sql.query("SELECT * FROM `$table`").use { c -> JsonArray(rows(c)) }
            }))
        }
    }

    private fun rows(c: Cursor): List<JsonElement> = buildList {
        while (c.moveToNext()) {
            add(JsonObject((0 until c.columnCount).associate { i ->
                c.getColumnName(i) to when (c.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> JsonNull
                    Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(c.getLong(i))
                    Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(c.getDouble(i))
                    Cursor.FIELD_TYPE_BLOB -> JsonPrimitive(java.util.Base64.getEncoder().encodeToString(c.getBlob(i)))
                    else -> JsonPrimitive(c.getString(i))
                }
            }))
        }
    }

    companion object {
        const val COVERS_PREFIX = "covers/"
        const val ATTACHMENTS_PREFIX = "attachments/"
        private val SAFE_NAME = Regex("[A-Za-z0-9._-]{1,100}")

        /** Só nome simples: nada de "/" ou "..", para o zip não escrever fora da pasta. */
        fun isSafeName(name: String) = SAFE_NAME.matches(name) && name != "." && name != ".."
    }
}
