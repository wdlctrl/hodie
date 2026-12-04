package app.personalos.export

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

class BackupCryptoTest {
    @get:Rule val tmp = TemporaryFolder()
    private val data = Random(7).nextBytes(300_000) // mais de um bloco de 64 KiB do age

    private fun encrypted(publicKey: String): File = tmp.newFile().also { f ->
        BackupCrypto.encrypt(f.outputStream(), publicKey).use { it.write(data) }
    }

    @Test fun ida_e_volta() {
        val k = BackupCrypto.generate()
        assertTrue(k.publicKey.startsWith("age1"))
        assertTrue(k.secretKey.startsWith("AGE-SECRET-KEY-1"))
        val enc = encrypted(k.publicKey)
        assertTrue(BackupCrypto.isEncrypted(enc))
        val out = File(tmp.root, "plain")
        BackupCrypto.decrypt(enc, out, "  " + k.secretKey.lowercase() + "\n") // espaço e caixa não importam
        assertArrayEquals(data, out.readBytes())
    }

    @Test fun chave_errada_truncado_e_lixo() {
        val k = BackupCrypto.generate()
        val enc = encrypted(k.publicKey)
        val out = File(tmp.root, "plain")
        val wrong = assertThrows(InvalidBackup::class.java) { BackupCrypto.decrypt(enc, out, BackupCrypto.generate().secretKey) }
        assertTrue(wrong.message!!.contains("não abre"))
        assertFalse(out.exists())

        val cut = tmp.newFile().apply { writeBytes(enc.readBytes().copyOf(enc.length().toInt() - 100)) }
        assertThrows(InvalidBackup::class.java) { BackupCrypto.decrypt(cut, out, k.secretKey) }
        assertFalse(out.exists())

        val bad = assertThrows(InvalidBackup::class.java) { BackupCrypto.decrypt(enc, out, "senha123") }
        assertTrue(bad.message!!.contains("AGE-SECRET-KEY-1"))

        assertFalse(BackupCrypto.isEncrypted(tmp.newFile().apply { writeText("PK zip") }))
        assertThrows(IllegalArgumentException::class.java) { BackupCrypto.checkPublic("age1errado") }
        assertEquals(k.publicKey, BackupCrypto.checkPublic(" ${k.publicKey} "))
    }
}
