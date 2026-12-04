package app.personalos.export

import kage.Age
import kage.crypto.x25519.X25519Identity
import kage.crypto.x25519.X25519Recipient
import java.io.File
import java.io.OutputStream

/**
 * Backups criptografados no formato age (https://age-encryption.org), com um par de chaves X25519.
 *
 * O celular guarda só a chave pública ("age1…"): cifra o export e o backup automático sem pedir nada.
 * A chave secreta ("AGE-SECRET-KEY-1…") é mostrada uma vez para o usuário guardar e não fica no app.
 * No PC, o backup abre com `age -d -i chave.txt backup.zip.age > backup.zip`.
 */
object BackupCrypto {
    const val EXTENSION = ".age"
    private val MAGIC = "age-encryption.org/v1".toByteArray()

    data class KeyPair(val publicKey: String, val secretKey: String)

    fun generate(): KeyPair {
        val id = X25519Identity.new()
        return KeyPair(id.recipient().encodeToString(), id.encodeToString())
    }

    /** Confere a chave pública; lança [IllegalArgumentException] se não for uma chave age válida. */
    fun checkPublic(publicKey: String): String {
        require(runCatching { X25519Recipient.decode(publicKey.trim()) }.isSuccess) { "chave pública inválida." }
        return publicKey.trim()
    }

    /** Fluxo que cifra para [publicKey]; fechar o fluxo fecha também [out] e completa o arquivo. */
    fun encrypt(out: OutputStream, publicKey: String): OutputStream =
        Age.encryptStream(listOf(X25519Recipient.decode(publicKey)), out, false)

    fun isEncrypted(file: File): Boolean = file.inputStream().use { input ->
        val head = ByteArray(MAGIC.size)
        input.read(head) == MAGIC.size && head.contentEquals(MAGIC)
    }

    /** Decifra [src] em [dst]. Chave inválida ou que não abre o arquivo → [InvalidBackup], sem deixar [dst]. */
    fun decrypt(src: File, dst: File, secretKey: String) {
        val id = runCatching { X25519Identity.decode(secretKey.trim().uppercase()) }.getOrElse {
            throw InvalidBackup("isso não é uma chave de recuperação (começa com AGE-SECRET-KEY-1).")
        }
        try {
            src.inputStream().buffered().use { input -> dst.outputStream().use { Age.decryptStream(listOf(id), input, it) } }
        } catch (e: Exception) {
            dst.delete()
            throw InvalidBackup("essa chave não abre este backup (ou o arquivo está incompleto).")
        }
    }
}
