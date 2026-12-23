package app.hodie.security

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
import java.net.InetAddress
import java.security.cert.CertPathValidator
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateFactory
import java.security.cert.PKIXParameters
import java.security.cert.TrustAnchor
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

class LocalCertTest {
    private val now = Instant.parse("2026-12-14T12:00:00Z")
    private val lan = InetAddress.getByName("192.168.1.8")

    @Test
    fun `autoridade assina o certificado do servidor`() {
        val ca = LocalCert.authority(now)
        val c = LocalCert.server(ca, listOf(lan), now).cert
        c.verify(ca.cert.publicKey)
        c.checkValidity(java.util.Date.from(now))
        assertEquals(3, c.version)
        assertEquals("CN=hodie", c.subjectX500Principal.name)
        assertEquals(ca.cert.subjectX500Principal, c.issuerX500Principal)
        assertEquals("SHA256withECDSA", c.sigAlgName)
        assertEquals(-1, c.basicConstraints) // não é CA
        assertTrue(c.keyUsage[0]) // digitalSignature
        assertEquals(listOf("1.3.6.1.5.5.7.3.1"), c.extendedKeyUsage)
        assertEquals(setOf(listOf<Any>(2, "hodie"), listOf<Any>(7, "192.168.1.8")), c.subjectAlternativeNames.map { it.toList() }.toSet())
        assertEquals(LocalCert.VALID_DAYS, (c.notAfter.time - now.toEpochMilli()) / 86_400_000)
        assertTrue(c.notBefore.toInstant().isBefore(now))
    }

    @Test
    fun `autoridade só vale para a rede local`() {
        val ca = LocalCert.authority(now)
        ca.cert.verify(ca.cert.publicKey)
        assertEquals(0, ca.cert.basicConstraints)
        assertTrue(ca.cert.keyUsage[5]) // keyCertSign
        assertTrue("2.5.29.30" in ca.cert.criticalExtensionOIDs)

        validate(ca, LocalCert.server(ca, listOf(lan, InetAddress.getByName("10.1.2.3"), InetAddress.getByName("172.31.0.1")), now))
        for (outside in listOf("8.8.8.8", "172.32.0.1", "192.169.0.1")) {
            try {
                validate(ca, LocalCert.server(ca, listOf(InetAddress.getByName(outside)), now))
                fail("$outside não deveria valer")
            } catch (_: CertPathValidatorException) {}
        }
    }

    private fun validate(ca: LocalCert.Identity, server: LocalCert.Identity) {
        // O Java só aplica o nameConstraints de certificados do caminho, então a CA vai nele também.
        val params = PKIXParameters(setOf(TrustAnchor(ca.cert.subjectX500Principal, ca.cert.publicKey, null))).apply {
            isRevocationEnabled = false
            date = java.util.Date.from(now)
        }
        val path = CertificateFactory.getInstance("X.509").generateCertPath(listOf(server.cert, ca.cert))
        CertPathValidator.getInstance("PKIX").validate(path, params)
    }

    @Test
    fun `impressão digital no formato dos navegadores`() {
        val fp = LocalCert.authority().fingerprint
        assertTrue(fp, Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}").matches(fp))
        assertNotEquals(fp, LocalCert.authority().fingerprint)
    }

    @Test
    fun `PEM volta ao mesmo certificado`() {
        val ca = LocalCert.authority().cert
        assertEquals(ca, LocalCert.parse(LocalCert.pem(ca).toByteArray()))
    }

    @Test
    fun `datas depois de 2049 usam GeneralizedTime`() {
        val at = Instant.parse("2049-12-01T00:00:00Z")
        val c = LocalCert.server(LocalCert.authority(at), emptyList(), at).cert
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
        val first = PanelTls(file, box, now = { now })
        assertEquals(null, first.fingerprintOrNull())
        val fp = first.identity().fingerprint

        val again = PanelTls(file, box, now = { now })
        assertEquals(fp, again.fingerprintOrNull())
        assertEquals(fp, again.identity().fingerprint)
        again.sslContext() // monta sem erro

        now = now.plusSeconds((LocalCert.VALID_DAYS - PanelTls.RENEW_DAYS + 1) * 86_400)
        val renewed = PanelTls(file, box, now = { now }).identity()
        assertNotEquals(fp, renewed.fingerprint)
        assertEquals(renewed.fingerprint, PanelTls(file, box, now = { now }).identity().fingerprint)
    }

    @Test
    fun `arquivo ilegível gera outro certificado`() {
        val file = File(tmp.root, "panel-tls.bin")
        val fp = PanelTls(file, MemoryBox()).identity().fingerprint
        // Outra chave (ex.: Keystore apagado): não abre, então gera de novo.
        assertNotEquals(fp, PanelTls(file, MemoryBox()).identity().fingerprint)
    }

    @Test
    fun `IP novo refaz o certificado, a autoridade fica`() {
        val file = File(tmp.root, "panel-tls.bin")
        val box = MemoryBox()
        val home = InetAddress.getByName("192.168.1.8")
        val work = InetAddress.getByName("10.0.0.5")
        val tls = PanelTls(file, box)
        val ca = tls.authority().fingerprint
        val first = tls.identity(home)
        assertEquals(first.fingerprint, tls.identity(home).fingerprint)
        assertEquals(first.fingerprint, tls.identity(InetAddress.getByName("127.0.0.1")).fingerprint) // fora da rede local

        val second = tls.identity(work)
        assertNotEquals(first.fingerprint, second.fingerprint)
        // Vale para os dois: voltar para casa não troca de novo, nem depois de reabrir o app.
        val reopened = PanelTls(file, box)
        assertEquals(second.fingerprint, reopened.identity(home).fingerprint)
        assertEquals(ca, reopened.authority().fingerprint)
        second.cert.verify(reopened.authority().cert.publicKey)
    }

    @Test
    fun `certificado de outra autoridade é trocado`() {
        val file = File(tmp.root, "panel-tls.bin")
        val box = MemoryBox()
        val old = PanelTls(file, box).identity().fingerprint
        File(tmp.root, "panel-ca.bin").delete()
        val tls = PanelTls(file, box)
        assertNotEquals(old, tls.identity().fingerprint)
        tls.identity().cert.verify(tls.authority().cert.publicKey)
    }
}
