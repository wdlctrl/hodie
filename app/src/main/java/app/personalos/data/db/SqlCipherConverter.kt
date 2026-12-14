package app.personalos.data.db

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

/**
 * As conversões com o SQLCipher (TASKS 2.5). Precisa da biblioteca nativa: só roda no celular.
 *
 * Sempre de um arquivo para outro com `sqlcipher_export`, conferindo o resultado (integridade,
 * versão do esquema e linhas por tabela) antes de trocar. O arquivo de origem não muda.
 */
class SqlCipherConverter : DbConverter {

    init {
        System.loadLibrary("sqlcipher")
    }

    override fun factory(passphrase: ByteArray): SupportSQLiteOpenHelper.Factory =
        SupportOpenHelperFactory(rawKey(passphrase).toByteArray(Charsets.US_ASCII))

    override fun encrypt(db: File, passphrase: ByteArray) = convert(db, from = "", to = rawKey(passphrase))

    override fun decrypt(db: File, passphrase: ByteArray) = convert(db, from = rawKey(passphrase), to = "")

    /**
     * Cópia sem cifra para o export. O banco está aberto pelo Room (WAL, várias conexões), então
     * nada de ATTACH nele: VACUUM INTO na conexão do Room (no SQLCipher a cópia sai cifrada com a
     * mesma senha), e depois essa cópia, que só este código usa, vira [target] sem cifra.
     */
    override fun plainCopy(db: SupportSQLiteDatabase, target: File, passphrase: ByteArray) {
        val tmp = File(target.path + ".enc")
        tmp.delete()
        try {
            db.execSQL("VACUUM INTO '${tmp.absolutePath.replace("'", "''")}'")
            when (DbFiles.state(tmp)) {
                DbFiles.State.PLAIN -> check(tmp.renameTo(target)) { "não consegui mover a cópia do banco" }
                DbFiles.State.ENCRYPTED -> export(tmp, rawKey(passphrase), target, "")
                DbFiles.State.MISSING -> error("VACUUM INTO não gerou a cópia")
            }
        } finally {
            tmp.delete()
        }
    }

    private fun convert(db: File, from: String, to: String) {
        val tmp = File(db.path + ".converting")
        (listOf(tmp) + DbFiles.companions(tmp)).forEach { it.delete() }
        try {
            export(db, from, tmp, to)
            DbFiles.replace(db, tmp)
        } finally {
            (listOf(tmp) + DbFiles.companions(tmp)).forEach { it.delete() }
        }
    }

    /** [source] (senha [from]; "" = sem cifra) → [target] novo (senha [to]), conferido. */
    private fun export(source: File, from: String, target: File, to: String) {
        open(source, from).use { src ->
            val version = src.version
            src.rawExecSQL("ATTACH DATABASE ? AS converted KEY ?", target.absolutePath, to)
            // rawExecSQL nem sempre lança quando o ATTACH falha: confere.
            val attached = src.rawQuery("PRAGMA database_list", null).use { c ->
                buildList { while (c.moveToNext()) add(c.getString(1)) }
            }
            check("converted" in attached) { "não consegui criar ${target.name}" }
            try {
                src.rawQuery("SELECT sqlcipher_export('converted')", null).use { it.moveToFirst() }
                src.rawExecSQL("PRAGMA converted.user_version = $version")
            } finally {
                src.rawExecSQL("DETACH DATABASE converted")
            }
        }
        verify(source, from, target, to)
    }

    private fun verify(source: File, from: String, target: File, to: String) {
        val expected = open(source, from).use { counts(it) to it.version }
        open(target, to).use { t ->
            val integrity = t.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst(); it.getString(0) }
            check(integrity == "ok") { "o banco convertido não passou na conferência ($integrity)" }
            check(t.version == expected.second) { "versão do esquema diferente depois da conversão" }
            check(counts(t) == expected.first) { "o número de linhas mudou na conversão" }
        }
    }

    private fun counts(db: SQLiteDatabase): Map<String, Long> {
        val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        return tables.associateWith { t -> db.rawQuery("SELECT COUNT(*) FROM `$t`", null).use { it.moveToFirst(); it.getLong(0) } }
    }

    /**
     * Sem a flag de WAL: o arquivo só é aberto aqui (antes do Room, ou numa cópia temporária).
     * CREATE_IF_NECESSARY porque o banco do ATTACH herda as flags, e ele precisa ser criado.
     */
    private fun open(file: File, password: String): SQLiteDatabase =
        SQLiteDatabase.openDatabase(
            file.absolutePath, password, null,
            SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY, null,
        )

    /**
     * A senha já são 256 bits aleatórios (64 hex): vai como chave bruta, `x'…'`, e o SQLCipher pula o
     * PBKDF2 (256 mil rodadas por conexão, que levavam a abertura de ~0,1 s para ~1 s no aparelho).
     */
    private fun rawKey(passphrase: ByteArray): String {
        val hex = String(passphrase, Charsets.US_ASCII)
        require(hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }) { "senha do banco em formato inesperado" }
        return "x'$hex'"
    }
}
