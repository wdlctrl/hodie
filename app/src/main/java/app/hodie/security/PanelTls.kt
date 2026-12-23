package app.hodie.security

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.security.KeyFactory
import java.security.KeyStore
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Instant
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/**
 * Os certificados do painel em HTTPS (TASKS 2.4), trancados pelo [box] (no celular, com a chave do
 * Android Keystore): a autoridade em [caFile] e o certificado do servidor em [file].
 *
 * Com a autoridade instalada no PC, o navegador não avisa. Ela fica a mesma por anos; o certificado
 * do servidor é refeito quando o celular ganha um IP novo ou faltam [RENEW_DAYS] dias para vencer.
 * Quem não instalou a autoridade confere a impressão digital e aceita de novo quando isso acontece.
 */
class PanelTls(
    private val file: File,
    private val box: SecretBox,
    private val caFile: File = File(file.parentFile, "panel-ca.bin"),
    private val now: () -> Instant = Instant::now,
) {
    @Volatile private var cachedCa: LocalCert.Identity? = null
    @Volatile private var cached: LocalCert.Identity? = null
    private var context: Pair<LocalCert.Identity, SSLContext>? = null

    /** A autoridade; gera se preciso. */
    @Synchronized
    fun authority(): LocalCert.Identity {
        // Precisa durar mais que qualquer certificado que ainda vá assinar.
        val needed = LocalCert.VALID_DAYS + 1
        cachedCa?.takeIf { lasts(it, needed) }?.let { return it }
        val ca = load(caFile)?.takeIf { lasts(it, needed) }
            ?: LocalCert.authority(now()).also { box.write(caFile, encode(it)) }
        cachedCa = ca
        return ca
    }

    /**
     * O certificado do servidor, válido para [address] (o IP em que a conexão chegou); gera ou refaz
     * se preciso. Endereço fora da rede local não entra no certificado.
     */
    @Synchronized
    fun identity(address: InetAddress? = null): LocalCert.Identity {
        val ca = authority()
        val wanted = address?.takeIf(LocalCert::isLan)
        val current = (cached ?: load(file))?.takeIf { signedBy(it, ca) }
        val known = current?.let(::addresses).orEmpty()
        val id = current?.takeIf { lasts(it, RENEW_DAYS) && (wanted == null || wanted in known) }
            // Guarda os últimos IPs: alternar entre duas redes não troca o certificado toda vez.
            ?: LocalCert.server(ca, (listOfNotNull(wanted) + known).distinct().take(MAX_ADDRESSES), now())
                .also { box.write(file, encode(it)) }
        cached = id
        return id
    }

    /** Impressão digital do certificado já gerado, sem gerar um (para a tela). */
    fun fingerprintOrNull(): String? = (cached ?: load(file))?.fingerprint

    /** A autoridade em PEM, para instalar no PC. Só a parte pública. */
    fun authorityPem(): String = LocalCert.pem(authority().cert)

    /** TLS com o certificado que vale para [address]. */
    @Synchronized
    fun sslContext(address: InetAddress? = null): SSLContext {
        val id = identity(address)
        context?.let { (of, ssl) -> if (of === id) return ssl }
        val password = CharArray(0)
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setKeyEntry("panel", id.key, password, arrayOf(id.cert, authority().cert))
        }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, password) }
        return SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }.also { context = id to it }
    }

    private fun load(from: File): LocalCert.Identity? = runCatching { box.read(from)?.let(::decode) }.getOrNull()

    private fun lasts(id: LocalCert.Identity, days: Long): Boolean =
        id.cert.notAfter.toInstant().isAfter(now().plusSeconds(days * 86_400))

    /** Falso também para o certificado autoassinado das versões antigas, que assim é trocado. */
    private fun signedBy(id: LocalCert.Identity, ca: LocalCert.Identity): Boolean =
        runCatching { id.cert.verify(ca.cert.publicKey) }.isSuccess

    private fun addresses(id: LocalCert.Identity): List<InetAddress> =
        id.cert.subjectAlternativeNames.orEmpty().filter { it[0] == SAN_IP }.map { InetAddress.getByName(it[1] as String) }

    private fun encode(id: LocalCert.Identity): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).use { d ->
            val key = id.key.encoded
            val cert = id.cert.encoded
            d.writeInt(key.size); d.write(key)
            d.writeInt(cert.size); d.write(cert)
        }
        return out.toByteArray()
    }

    private fun decode(bytes: ByteArray): LocalCert.Identity = DataInputStream(bytes.inputStream()).use { d ->
        val key = ByteArray(d.readInt()).also(d::readFully)
        val cert = ByteArray(d.readInt()).also(d::readFully)
        LocalCert.Identity(
            KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(key)),
            LocalCert.parse(cert),
        )
    }

    companion object {
        const val RENEW_DAYS = 30L
        private const val MAX_ADDRESSES = 8
        private const val SAN_IP = 7
    }
}
