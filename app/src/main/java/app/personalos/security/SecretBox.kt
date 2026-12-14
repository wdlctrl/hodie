package app.personalos.security

import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Tranca pequenos segredos do aparelho (senha do banco, chave do certificado do painel) com AES-GCM.
 * No celular a chave AES fica no Android Keystore e não sai de lá ([KeystoreBox]); nos testes, na memória.
 *
 * Formato: 1 byte de versão | IV de 12 bytes | texto cifrado com a tag.
 */
abstract class SecretBox {
    protected abstract fun key(): SecretKey

    /** O Keystore não aceita IV escolhido por fora: ele mesmo sorteia. */
    protected open val callerIv: Boolean = true

    fun seal(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance(TRANSFORMATION)
        if (callerIv) {
            val iv = ByteArray(IV_BYTES).also(SecureRandom()::nextBytes)
            c.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv))
        } else {
            c.init(Cipher.ENCRYPT_MODE, key())
        }
        val iv = c.iv
        require(iv.size == IV_BYTES) { "IV inesperado (${iv.size} bytes)" }
        return byteArrayOf(VERSION) + iv + c.doFinal(plain)
    }

    fun open(sealed: ByteArray): ByteArray {
        require(sealed.size > 1 + IV_BYTES && sealed[0] == VERSION) { "segredo em formato desconhecido" }
        val c = Cipher.getInstance(TRANSFORMATION)
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed, 1, IV_BYTES))
        return c.doFinal(sealed, 1 + IV_BYTES, sealed.size - 1 - IV_BYTES)
    }

    /** Lê e abre [file]; null se não existe. */
    fun read(file: File): ByteArray? = if (file.exists()) open(file.readBytes()) else null

    /** Tranca e grava [plain] em [file], trocando o arquivo de uma vez (nunca fica pela metade). */
    fun write(file: File, plain: ByteArray) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(seal(plain))
        if (!tmp.renameTo(file)) {
            file.delete()
            check(tmp.renameTo(file)) { "não consegui gravar ${file.name}" }
        }
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val TAG_BITS = 128
        private const val VERSION: Byte = 1
    }
}

/** Chave AES-256 no Android Keystore, criada no primeiro uso. Não é exportável nem vai em backup. */
class KeystoreBox(private val alias: String = "hodie-vault") : SecretBox() {
    override val callerIv = false

    override fun key(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            android.security.keystore.KeyGenParameterSpec.Builder(
                alias,
                android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}

/** Chave na memória: para os testes na JVM, onde não há Keystore. */
class MemoryBox(private val raw: ByteArray = ByteArray(32).also(SecureRandom()::nextBytes)) : SecretBox() {
    override fun key(): SecretKey = SecretKeySpec(raw, "AES")
}
