package app.personalos.security

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.KeyFactory
import java.security.KeyStore
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Instant
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * O certificado do painel em HTTPS (TASKS 2.4), guardado em [file] trancado pelo [box]
 * (no celular, com a chave do Android Keystore). Fica o mesmo entre as vezes que o painel liga,
 * para a impressão digital conferida no navegador continuar valendo. Renova sozinho quando faltam
 * [RENEW_DAYS] dias para vencer; aí a impressão digital muda e o navegador pede para aceitar de novo.
 */
class PanelTls(
    private val file: File,
    private val box: SecretBox,
    private val now: () -> Instant = Instant::now,
) {
    @Volatile private var cached: SelfSignedCert.Identity? = null

    /** O certificado atual; gera (ou renova) se preciso. */
    @Synchronized
    fun identity(): SelfSignedCert.Identity {
        cached?.takeIf { fresh(it) }?.let { return it }
        val loaded = runCatching { box.read(file)?.let(::decode) }.getOrNull()?.takeIf { fresh(it) }
        val id = loaded ?: SelfSignedCert.generate(now = now()).also { box.write(file, encode(it)) }
        cached = id
        return id
    }

    /** Impressão digital do certificado já gerado, sem gerar um (para a tela). */
    fun fingerprintOrNull(): String? = cached?.fingerprint ?: runCatching { box.read(file)?.let(::decode)?.fingerprint }.getOrNull()

    fun sslContext(): SSLContext {
        val id = identity()
        val password = CharArray(0)
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("panel", id.key, password, arrayOf(id.cert))
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, password) }
        return SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
    }

    private fun fresh(id: SelfSignedCert.Identity): Boolean =
        id.cert.notAfter.toInstant().isAfter(now().plusSeconds(RENEW_DAYS * 86_400))

    private fun encode(id: SelfSignedCert.Identity): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { d ->
            val key = id.key.encoded
            val cert = id.cert.encoded
            d.writeInt(key.size); d.write(key)
            d.writeInt(cert.size); d.write(cert)
        }
        return out.toByteArray()
    }

    private fun decode(bytes: ByteArray): SelfSignedCert.Identity = DataInputStream(bytes.inputStream()).use { d ->
        val key = ByteArray(d.readInt()).also(d::readFully)
        val cert = ByteArray(d.readInt()).also(d::readFully)
        SelfSignedCert.Identity(
            KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(key)),
            SelfSignedCert.parse(cert),
        )
    }

    companion object {
        const val RENEW_DAYS = 30L
    }
}
