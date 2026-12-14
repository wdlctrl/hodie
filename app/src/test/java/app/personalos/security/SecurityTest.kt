package app.personalos.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant

class SecretBoxTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `tranca e abre`() {
        val box = MemoryBox()
        val secret = "senha do banco".toByteArray()
        val sealed = box.seal(secret)
        assertFalse(String(sealed).contains("senha"))
        assertArrayEquals(secret, box.open(sealed))
        // IV novo a cada vez
        assertFalse(sealed.contentEquals(box.seal(secret)))
    }

    @Test
    fun `recusa arquivo alterado ou chave errada`() {
        val box = MemoryBox()
        val sealed = box.seal("x".toByteArray())
        val tampered = sealed.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        for ((b, data) in listOf(box to tampered, MemoryBox() to sealed)) {
            try { b.open(data); fail("deveria recusar") } catch (_: Exception) {}
        }
    }

    @Test
    fun `grava e lê arquivo`() {
        val box = MemoryBox()
        val f = File(tmp.root, "sub/segredo.bin")
        assertEquals(null, box.read(f))
        box.write(f, byteArrayOf(1, 2, 3))
        box.write(f, byteArrayOf(4, 5))
        assertArrayEquals(byteArrayOf(4, 5), box.read(f))
        assertFalse(File(f.parentFile, "segredo.bin.tmp").exists())
    }
}

class SelfSignedCertTest {

    @Test
    fun `certificado válido, assinado pela própria chave`() {
        val now = Instant.parse("2026-12-14T12:00:00Z")
        val id = SelfSignedCert.generate(now = now)
        val c = id.cert
        c.verify(c.publicKey) // assinatura confere
        c.checkValidity(java.util.Date.from(now))
        assertEquals(3, c.version)
        assertEquals("CN=hodie", c.subjectX500Principal.name)
        assertEquals(c.subjectX500Principal, c.issuerX500Principal)
        assertEquals("SHA256withECDSA", c.sigAlgName)
        assertEquals(-1, c.basicConstraints) // não é CA
        assertTrue(c.keyUsage[0]) // digitalSignature
        assertEquals(listOf("1.3.6.1.5.5.7.3.1"), c.extendedKeyUsage)
        assertEquals(listOf(listOf<Any>(2, "hodie")), c.subjectAlternativeNames.map { it.toList() })
        val days = (c.notAfter.time - now.toEpochMilli()) / 86_400_000
        assertEquals(SelfSignedCert.VALID_DAYS, days)
        assertTrue(c.notBefore.toInstant().isBefore(now))
    }

    @Test
    fun `impressão digital no formato dos navegadores`() {
        val fp = SelfSignedCert.generate().fingerprint
        assertTrue(fp, Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}").matches(fp))
        assertNotEquals(fp, SelfSignedCert.generate().fingerprint)
    }

    @Test
    fun `datas depois de 2049 usam GeneralizedTime`() {
        val c = SelfSignedCert.generate(now = Instant.parse("2049-12-01T00:00:00Z")).cert
        assertEquals(Instant.parse("2051-01-02T00:00:00Z"), c.notAfter.toInstant())
    }

    @Test
    fun `comprimento longo em DER`() {
        val big = Der.octet(ByteArray(300))
        assertEquals(listOf(0x04, 0x82, 0x01, 0x2C), big.take(4).map { it.toInt() and 0xFF })
        assertArrayEquals(byteArrayOf(0x06, 0x03, 0x55, 0x1D, 0x11), Der.oid("2.5.29.17"))
    }
}

class PanelTlsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `mesmo certificado entre aberturas, renova perto de vencer`() {
        var now = Instant.parse("2026-12-14T12:00:00Z")
        val box = MemoryBox()
        val file = File(tmp.root, "panel-tls.bin")
        val first = PanelTls(file, box) { now }
        assertEquals(null, first.fingerprintOrNull())
        val fp = first.identity().fingerprint

        val again = PanelTls(file, box) { now }
        assertEquals(fp, again.fingerprintOrNull())
        assertEquals(fp, again.identity().fingerprint)
        again.sslContext() // monta sem erro

        now = now.plusSeconds((SelfSignedCert.VALID_DAYS - PanelTls.RENEW_DAYS + 1) * 86_400)
        val renewed = PanelTls(file, box) { now }.identity()
        assertNotEquals(fp, renewed.fingerprint)
        assertEquals(renewed.fingerprint, PanelTls(file, box) { now }.identity().fingerprint)
    }

    @Test
    fun `arquivo ilegível gera outro certificado`() {
        val file = File(tmp.root, "panel-tls.bin")
        val fp = PanelTls(file, MemoryBox()).identity().fingerprint
        // Outra chave (ex.: Keystore apagado): não abre, então gera de novo.
        assertNotEquals(fp, PanelTls(file, MemoryBox()).identity().fingerprint)
    }
}
