package app.hodie.export

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.RoomDatabase
import app.hodie.data.db.AppDatabase
import app.hodie.data.db.Setting
import app.hodie.data.tasks.AttachmentRepository
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipException
import java.util.zip.ZipFile

@Serializable
data class BackupSummary(
    val exportedAt: String?,
    /** Versão do esquema em que o backup foi feito (pode ser anterior à do app). */
    val schemaVersion: Int,
    /** Linhas por tabela, só as que têm dados. */
    val counts: Map<String, Int>,
    val covers: Int = 0,
    val attachments: Int = 0,
)

/** Backup recusado. A mensagem vai para o painel como está. */
class InvalidBackup(message: String) : Exception(message)

interface BackupRestorer {
    /** Valida o .zip sem tocar nos dados. */
    suspend fun inspect(zip: File): BackupSummary

    /** Substitui os dados atuais pelos do .zip, numa transação só. */
    suspend fun apply(zip: File)
}

/**
 * Restaura o .zip do [Exporter] (PLANO.md 2.4) a partir do hodie.sqlite e das pastas covers/ e attachments/.
 *
 * - Backup de versão anterior passa pelas migrações do Room numa cópia temporária antes de ser lido.
 *   Backup de versão mais nova que o app é recusado.
 * - paired_browsers não é tocado: o navegador que pediu a restauração continua pareado.
 * - Antes de apagar, guarda um export completo do estado atual em files/backups (os [KEEP_SAFETY] últimos).
 * - As capas e os anexos só trocam depois do commit do banco; se o banco falhar, nada muda.
 */
class AndroidRestorer(
    private val context: Context,
    private val db: AppDatabase,
    private val exporter: Exporter,
) : BackupRestorer {

    private class Extracted(val sqlite: File, val covers: File, val attachments: File, val exportedAt: String?, val version: Int)

    override suspend fun inspect(zip: File): BackupSummary = withBackup(zip) { backup, x ->
        BackupSummary(
            exportedAt = x.exportedAt,
            schemaVersion = x.version,
            counts = copiedTables(backup).associateWith { count(backup, it) }.filterValues { it > 0 },
            covers = x.covers.list().orEmpty().size,
            attachments = x.attachments.list().orEmpty().size,
        )
    }

    override suspend fun apply(zip: File) = withBackup(zip) { backup, x ->
        safetyCopy()
        val w = db.openHelper.writableDatabase
        val main = tableColumns(w.query("SELECT name FROM sqlite_master WHERE type = 'table'")) { t ->
            w.query("PRAGMA table_info(`$t`)")
        }
        val keep = w.query(
            "SELECT `key`, value FROM settings WHERE `key` IN (${Setting.DEVICE_KEYS.joinToString { "?" }})",
            Setting.DEVICE_KEYS.toTypedArray<Any?>(),
        ).use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) } }

        db.runInTransaction {
            // Chaves estrangeiras conferidas só no commit: a ordem das tabelas deixa de importar.
            w.execSQL("PRAGMA defer_foreign_keys = ON")
            for (table in main.keys - RESTORE_SKIPPED) w.delete(table, null, null)
            for (table in copiedTables(backup)) {
                val columns = main[table] ?: continue
                backup.rawQuery("SELECT * FROM `$table`", null).use { c ->
                    while (c.moveToNext()) {
                        w.insert(table, SQLiteDatabase.CONFLICT_ABORT, row(c, columns))
                    }
                }
            }
            // "Último export" e a pasta do backup automático são deste celular, não do backup.
            for (key in Setting.DEVICE_KEYS) w.delete("settings", "`key` = ?", arrayOf(key))
            for ((key, value) in keep) {
                w.insert(
                    "settings", SQLiteDatabase.CONFLICT_REPLACE,
                    ContentValues().apply { put("key", key); put("value", value) },
                )
            }
        }
        swapDir(x.covers, exporter.coversDir)
        swapDir(x.attachments, exporter.attachmentsDir)
    }

    /**
     * Extrai e valida o backup (migrando se for de versão anterior), roda [block] com o banco
     * aberto só para leitura e apaga os temporários. Inline para [block] poder suspender.
     */
    private inline fun <T> withBackup(zip: File, block: (SQLiteDatabase, Extracted) -> T): T {
        val work = File(context.cacheDir, "restore-${System.nanoTime()}").apply { mkdirs() }
        try {
            val x = extract(zip, work)
            val backup = try {
                SQLiteDatabase.openDatabase(x.sqlite.path, null, SQLiteDatabase.OPEN_READONLY)
            } catch (e: Exception) {
                throw InvalidBackup("O banco dentro do .zip não abre: ${e.message}")
            }
            return backup.use {
                validate(it)
                block(it, x)
            }
        } finally {
            work.deleteRecursively()
        }
    }

    private fun extract(zip: File, work: File): Extracted {
        val file = try {
            ZipFile(zip)
        } catch (_: ZipException) {
            throw InvalidBackup("O arquivo não é um .zip.")
        }
        val sqlite = File(work, "backup.sqlite")
        val covers = File(work, "covers").apply { mkdirs() }
        val attachments = File(work, "attachments").apply { mkdirs() }
        val exportedAt = file.use { z ->
            val entry = z.getEntry(SQLITE_ENTRY) ?: z.getEntry(OLD_SQLITE_ENTRY)
                ?: throw InvalidBackup("O .zip não tem o $SQLITE_ENTRY. É um export do hodie?")
            z.getInputStream(entry).use { input -> sqlite.outputStream().use { copyLimited(input, it, MAX_SQLITE_BYTES) } }
            if (!readHeader(sqlite).contentEquals(SQLITE_HEADER)) {
                throw InvalidBackup("O $SQLITE_ENTRY do .zip não é um banco SQLite.")
            }

            extractDir(z, Exporter.COVERS_PREFIX, covers, MAX_COVER_BYTES, "capa")
            extractDir(z, Exporter.ATTACHMENTS_PREFIX, attachments, AttachmentRepository.MAX_BYTES, "anexo")

            (z.getEntry(JSON_ENTRY) ?: z.getEntry(OLD_JSON_ENTRY))?.takeIf { it.size <= MAX_JSON_FOR_HEADER }?.let { e ->
                runCatching {
                    val text = z.getInputStream(e).use { it.readBytes().decodeToString() }
                    Json.parseToJsonElement(text).jsonObject["exported_at"]?.jsonPrimitive?.contentOrNull
                }.getOrNull()
            }
        }

        val version = SQLiteDatabase.openDatabase(sqlite.path, null, SQLiteDatabase.OPEN_READONLY).use { b ->
            if (identityHash(b) == null) throw InvalidBackup("Esse banco não é do hodie.")
            b.version
        }
        if (version > AppDatabase.VERSION) {
            throw InvalidBackup("O backup é de uma versão mais nova do app (esquema v$version; o app está na v${AppDatabase.VERSION}). Atualize o app antes.")
        }
        if (version < AppDatabase.VERSION) migrate(sqlite, version)
        return Extracted(sqlite, covers, attachments, exportedAt, version)
    }

    private fun extractDir(z: ZipFile, prefix: String, into: File, limit: Long, what: String) {
        for (e in z.entries()) {
            if (e.isDirectory || !e.name.startsWith(prefix)) continue
            val name = e.name.removePrefix(prefix)
            if (!Exporter.isSafeName(name)) throw InvalidBackup("Nome de $what inválido no .zip: ${e.name}")
            z.getInputStream(e).use { input -> File(into, name).outputStream().use { copyLimited(input, it, limit) } }
        }
    }

    /** Leva a cópia do backup até a versão atual com as mesmas migrações do app. */
    private fun migrate(sqlite: File, from: Int) {
        try {
            val tmp = Room.databaseBuilder(context, AppDatabase::class.java, sqlite.absolutePath)
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                .build()
            try {
                tmp.openHelper.writableDatabase // abre e migra
            } finally {
                tmp.close()
            }
        } catch (e: Exception) {
            throw InvalidBackup("Não consegui atualizar o backup da v$from para a v${AppDatabase.VERSION}: ${e.message}")
        }
    }

    private fun readHeader(file: File): ByteArray = ByteArray(16).also { buf ->
        file.inputStream().use { input ->
            var off = 0
            while (off < buf.size) {
                val n = input.read(buf, off, buf.size - off)
                if (n < 0) break
                off += n
            }
        }
    }

    private fun copyLimited(input: InputStream, out: OutputStream, limit: Long) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) throw InvalidBackup("Um arquivo do backup passa de ${limit / 1_000_000} MB.")
            out.write(buffer, 0, n)
        }
    }

    private fun identityHash(b: SQLiteDatabase): String? = runCatching {
        b.rawQuery("SELECT identity_hash FROM room_master_table WHERE id = 42", null)
            .use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    private fun validate(backup: SQLiteDatabase) {
        val current = db.openHelper.readableDatabase.query("SELECT identity_hash FROM room_master_table WHERE id = 42")
            .use { if (it.moveToFirst()) it.getString(0) else null }
        if (identityHash(backup) != current) {
            throw InvalidBackup("O esquema do backup não bate com o do app, mesmo na v${backup.version}. O arquivo foi alterado?")
        }
        val integrity = backup.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst(); it.getString(0) }
        if (integrity != "ok") throw InvalidBackup("O banco do backup está corrompido ($integrity).")
    }

    private fun copiedTables(backup: SQLiteDatabase): List<String> =
        backup.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            .filter { it !in RESTORE_SKIPPED && !it.startsWith("sqlite_") }

    private fun count(backup: SQLiteDatabase, table: String): Int =
        backup.rawQuery("SELECT COUNT(*) FROM `$table`", null).use { it.moveToFirst(); it.getInt(0) }

    private fun tableColumns(tables: Cursor, info: (String) -> Cursor): Map<String, Set<String>> {
        val names = tables.use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            .filter { !it.startsWith("sqlite_") }
        return names.associateWith { t ->
            info(t).use { c ->
                val col = c.getColumnIndexOrThrow("name")
                buildSet { while (c.moveToNext()) add(c.getString(col)) }
            }
        }
    }

    /** Linha do backup com os tipos originais, só com as colunas que existem no banco atual. */
    private fun row(c: Cursor, columns: Set<String>) = ContentValues().apply {
        for (i in 0 until c.columnCount) {
            val name = c.getColumnName(i)
            if (name !in columns) continue
            when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> putNull(name)
                Cursor.FIELD_TYPE_INTEGER -> put(name, c.getLong(i))
                Cursor.FIELD_TYPE_FLOAT -> put(name, c.getDouble(i))
                Cursor.FIELD_TYPE_BLOB -> put(name, c.getBlob(i))
                else -> put(name, c.getString(i))
            }
        }
    }

    /** Troca a pasta [live] (capas, anexos) pela extraída. Roda depois do commit do banco. */
    private fun swapDir(staged: File, live: File) {
        val old = File(live.parentFile, "${live.name}.old-${System.nanoTime()}")
        if (live.exists() && !live.renameTo(old)) throw IOException("Não consegui trocar a pasta ${live.name}.")
        if (!staged.renameTo(live)) {
            // cacheDir e filesDir podem estar em volumes diferentes: copia.
            staged.copyRecursively(live, overwrite = true)
        }
        old.deleteRecursively()
    }

    private suspend fun safetyCopy() {
        val dir = File(context.filesDir, "backups").apply { mkdirs() }
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"))
        val target = File(dir, "antes-de-restaurar-$stamp.zip")
        try {
            target.outputStream().use { exporter.writeZip(it, markExported = false) }
        } catch (e: Exception) {
            target.delete()
            throw IOException("Não consegui guardar a cópia do estado atual; nada foi alterado. (${e.message})", e)
        }
        dir.listFiles { f -> f.name.startsWith("antes-de-restaurar-") }
            ?.sortedByDescending { it.name }
            ?.drop(KEEP_SAFETY)
            ?.forEach { it.delete() }
    }

    companion object {
        const val SQLITE_ENTRY = "hodie.sqlite"
        const val JSON_ENTRY = "hodie.json"
        /** Nomes até a 202612.1: os backups antigos continuam restaurando. */
        const val OLD_SQLITE_ENTRY = "personal-os.sqlite"
        const val OLD_JSON_ENTRY = "personal-os.json"
        const val KEEP_SAFETY = 3
        private const val MAX_SQLITE_BYTES = 1_000_000_000L
        private const val MAX_COVER_BYTES = 20_000_000L
        private const val MAX_JSON_FOR_HEADER = 50_000_000L
        private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray()

        /** Não são apagadas nem copiadas: pareamentos do celular e metadados do Room/Android. */
        val RESTORE_SKIPPED = setOf("paired_browsers", "room_master_table", "android_metadata", "sqlite_sequence")
    }
}
