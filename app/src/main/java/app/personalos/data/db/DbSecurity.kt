package app.personalos.data.db

import android.content.Context
import android.content.SharedPreferences
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import app.personalos.security.SecretBox
import java.io.File
import java.security.SecureRandom

/**
 * Banco cifrado no aparelho com SQLCipher (TASKS 2.5), ligado em Ajustes › segurança.
 *
 * - A senha do banco é aleatória, trancada pelo [box] (chave do Android Keystore) em `no_backup/`.
 *   Não vai no export, na restauração nem no backup do Android.
 * - Ligar e desligar só vale na próxima abertura do app: [prepare] roda antes do Room abrir o banco
 *   e converte o arquivo ([DbConverter]) se o estado pedido não é o do arquivo. A conversão grava num
 *   arquivo novo, confere e só então troca; se algo falha, o banco antigo fica como estava.
 * - O export continua saindo com um .sqlite sem cifra dentro do .zip (que vai cifrado com age).
 */
class DbSecurity(
    private val dbFile: File,
    private val keyFile: File,
    private val prefs: SharedPreferences,
    private val box: SecretBox,
    /** null onde o SQLCipher não roda (testes na JVM): o banco fica sempre sem cifra. */
    private val converter: DbConverter?,
) {
    /** O arquivo do banco está cifrado agora (depois de [prepare]). */
    var encrypted: Boolean = false
        private set

    val supported: Boolean get() = converter != null

    /** O que foi pedido em Ajustes; vale na próxima abertura. */
    val wanted: Boolean get() = prefs.getBoolean(KEY_WANTED, false)

    /** Erro da última conversão, para mostrar em Ajustes. */
    val lastError: String? get() = prefs.getString(KEY_ERROR, null)

    fun request(on: Boolean) {
        prefs.edit().putBoolean(KEY_WANTED, on).remove(KEY_ERROR).commit()
    }

    /**
     * Antes do Room: converte o arquivo se preciso e diz como abrir.
     * Devolve a fábrica do SQLCipher quando o banco está cifrado; null = abrir sem cifra.
     */
    fun prepare(): SupportSQLiteOpenHelper.Factory? {
        val conv = converter ?: return null.also { encrypted = false }
        val state = DbFiles.state(dbFile)
        val want = wanted
        try {
            when {
                want && state == DbFiles.State.PLAIN -> conv.encrypt(dbFile, passphrase(create = true))
                !want && state == DbFiles.State.ENCRYPTED -> conv.decrypt(dbFile, passphrase(create = false))
            }
            if (!want && DbFiles.state(dbFile) != DbFiles.State.ENCRYPTED) keyFile.delete()
        } catch (e: Exception) {
            // Fica como estava; o pedido volta atrás para não tentar a cada abertura.
            prefs.edit().putBoolean(KEY_WANTED, state == DbFiles.State.ENCRYPTED)
                .putString(KEY_ERROR, e.message ?: e::class.simpleName).commit()
        }
        val now = DbFiles.state(dbFile)
        // Banco novo (não existe ainda) nasce cifrado se foi pedido.
        encrypted = now == DbFiles.State.ENCRYPTED || (now == DbFiles.State.MISSING && wanted)
        return if (encrypted) conv.factory(passphrase(create = now == DbFiles.State.MISSING)) else null
    }

    /** Cópia sem cifra do banco aberto em [target], para o export (VACUUM INTO não serve no SQLCipher). */
    fun plainCopy(db: SupportSQLiteDatabase, target: File) {
        checkNotNull(converter) { "SQLCipher indisponível" }.plainCopy(db, target, passphrase(create = false))
    }

    /** 32 bytes aleatórios em hex: texto ASCII, então serve também no ATTACH … KEY '…'. */
    private fun passphrase(create: Boolean): ByteArray {
        box.read(keyFile)?.let { return it }
        check(create) { "a senha do banco sumiu do aparelho" }
        val hex = ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        return hex.toByteArray(Charsets.US_ASCII).also { box.write(keyFile, it) }
    }

    companion object {
        const val PREFS = "security"
        private const val KEY_WANTED = "db_encrypt"
        private const val KEY_ERROR = "db_encrypt_error"

        fun forApp(context: Context, box: SecretBox, converter: DbConverter?) = DbSecurity(
            dbFile = context.getDatabasePath(AppDatabase.FILE_NAME),
            keyFile = File(context.noBackupFilesDir, "db-key.bin"),
            prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
            box = box,
            converter = converter,
        )
    }
}

/** Arquivos do banco: o principal e os do WAL. */
object DbFiles {
    enum class State { MISSING, PLAIN, ENCRYPTED }

    private val HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    /** SQLite sem cifra começa com "SQLite format 3"; o SQLCipher cifra até o cabeçalho. */
    fun state(db: File): State {
        if (!db.exists() || db.length() == 0L) return State.MISSING
        val head = ByteArray(HEADER.size)
        val n = db.inputStream().use { it.read(head) }
        return if (n == HEADER.size && head.contentEquals(HEADER)) State.PLAIN else State.ENCRYPTED
    }

    fun companions(db: File): List<File> = listOf("-wal", "-shm", "-journal").map { File(db.path + it) }

    /**
     * Troca [db] (com WAL e afins) por [fresh], que já foi conferido. O antigo vira `.old` até a
     * troca terminar, e volta se ela falhar.
     */
    fun replace(db: File, fresh: File) {
        val old = File(db.path + ".old")
        val oldCompanions = companions(old)
        (listOf(old) + oldCompanions).forEach { it.delete() }
        check(db.renameTo(old)) { "não consegui mover o banco atual" }
        companions(db).zip(oldCompanions).forEach { (c, o) -> if (c.exists()) c.renameTo(o) }
        if (!fresh.renameTo(db)) {
            old.renameTo(db)
            oldCompanions.zip(companions(db)).forEach { (o, c) -> if (o.exists()) o.renameTo(c) }
            error("não consegui pôr o banco convertido no lugar")
        }
        (listOf(old) + oldCompanions).forEach { it.delete() }
    }
}

/** O que precisa da biblioteca nativa do SQLCipher (só no celular). */
interface DbConverter {
    fun factory(passphrase: ByteArray): SupportSQLiteOpenHelper.Factory
    fun encrypt(db: File, passphrase: ByteArray)
    fun decrypt(db: File, passphrase: ByteArray)
    fun plainCopy(db: SupportSQLiteDatabase, target: File, passphrase: ByteArray)
}
