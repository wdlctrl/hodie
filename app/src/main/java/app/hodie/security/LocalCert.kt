package app.hodie.security

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.Inet4Address
import java.net.InetAddress
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64

/**
 * Certificados do painel, gerados no celular (ECDSA P-256): uma autoridade própria ([authority]),
 * que o usuário instala no PC, e o certificado do servidor ([server]), assinado por ela.
 *
 * A autoridade só vale para IPs de rede local e para o nome "hodie" (nameConstraints): mesmo que a
 * chave dela vazasse, não serviria para se passar por um site da internet.
 *
 * O Android não tem API pública para montar um X.509, e trazer o BouncyCastle só para isso pesa;
 * então o DER é montado aqui. É uma estrutura fixa e pequena, conferida nos testes pelo
 * CertificateFactory (que valida a assinatura).
 */
object LocalCert {

    class Identity(val key: PrivateKey, val cert: X509Certificate) {
        /** SHA-256 do certificado, como os navegadores mostram: "AB:CD:…". */
        val fingerprint: String get() = fingerprint(cert)
    }

    /** Autoridade certificadora. O nome leva um pedaço da chave, para distinguir uma da outra no PC. */
    fun authority(now: Instant = Instant.now(), random: SecureRandom = SecureRandom()): Identity {
        val pair = newPair(random)
        val id = keyId(pair.public)
        val name = commonName("hodie painel " + id.take(3).joinToString("") { "%02X".format(it) })
        val permitted = arrayOf(Der.seq(Der.tlv(0x82, HOST.toByteArray(Charsets.US_ASCII)))) +
            LAN.map { Der.seq(Der.tlv(0x87, it)) }
        val cert = sign(
            issuer = name, subject = name, public = pair.public, signer = pair.private,
            now = now, validDays = CA_VALID_DAYS, random = random,
            extensions = Der.seq(
                // basicConstraints: CA, sem intermediárias abaixo (crítica)
                extension("2.5.29.19", Der.seq(Der.bool(true), Der.int(BigInteger.ZERO)), critical = true),
                // keyUsage: keyCertSign, cRLSign (crítica)
                extension("2.5.29.15", byteArrayOf(0x03, 0x02, 0x01, 0x06), critical = true),
                extension(EXT_KEY_USAGE, SERVER_AUTH),
                // nameConstraints, permittedSubtrees (crítica)
                extension("2.5.29.30", Der.seq(Der.tlv(0xA0, permitted.reduce(ByteArray::plus))), critical = true),
                extension(SUBJECT_KEY_ID, Der.octet(id)),
            ),
        )
        return Identity(pair.private, cert)
    }

    /** Certificado do servidor para os [addresses] (IPv4 da rede local), assinado por [ca]. */
    fun server(
        ca: Identity,
        addresses: List<InetAddress>,
        now: Instant = Instant.now(),
        random: SecureRandom = SecureRandom(),
    ): Identity {
        val pair = newPair(random)
        val names = arrayOf(Der.tlv(0x82, HOST.toByteArray(Charsets.US_ASCII))) + addresses.map { Der.tlv(0x87, it.address) }
        val cert = sign(
            issuer = ca.cert.subjectX500Principal.encoded, subject = commonName(HOST), public = pair.public, signer = ca.key,
            now = now, validDays = VALID_DAYS, random = random,
            extensions = Der.seq(
                // basicConstraints: não é CA (crítica)
                extension("2.5.29.19", Der.seq(), critical = true),
                // keyUsage: digitalSignature (crítica)
                extension("2.5.29.15", byteArrayOf(0x03, 0x02, 0x07, 0x80.toByte()), critical = true),
                extension(EXT_KEY_USAGE, SERVER_AUTH),
                extension("2.5.29.17", Der.seq(*names)), // subjectAltName
                extension(SUBJECT_KEY_ID, Der.octet(keyId(pair.public))),
                extension("2.5.29.35", Der.seq(Der.tlv(0x80, keyId(ca.cert.publicKey)))), // authorityKeyIdentifier
            ),
        )
        return Identity(pair.private, cert)
    }

    /** IPv4 que a autoridade pode certificar: 10/8, 172.16/12 e 192.168/16. */
    fun isLan(address: InetAddress): Boolean = address is Inet4Address && address.isSiteLocalAddress

    fun parse(der: ByteArray): X509Certificate =
        CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate

    fun fingerprint(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }

    fun pem(cert: X509Certificate): String =
        "-----BEGIN CERTIFICATE-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(cert.encoded) +
            "\n-----END CERTIFICATE-----\n"

    private fun newPair(random: SecureRandom): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    private fun sign(
        issuer: ByteArray, subject: ByteArray, public: PublicKey, signer: PrivateKey,
        now: Instant, validDays: Long, random: SecureRandom, extensions: ByteArray,
    ): X509Certificate {
        val algorithm = Der.seq(Der.oid(OID_ECDSA_SHA256))
        val tbs = Der.seq(
            Der.explicit(0, Der.int(BigInteger.valueOf(2))), // v3
            Der.int(BigInteger(1, ByteArray(16).also(random::nextBytes))),
            algorithm,
            issuer,
            // Um dia antes, para relógio de PC um pouco atrasado.
            Der.seq(Der.time(now.minusSeconds(86_400)), Der.time(now.plusSeconds(validDays * 86_400))),
            subject,
            public.encoded, // SubjectPublicKeyInfo já em DER
            Der.explicit(3, extensions),
        )
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(signer, random)
            update(tbs)
            sign() // ECDSA-Sig-Value em DER
        }
        return parse(Der.seq(tbs, algorithm, Der.bitString(signature)))
    }

    private fun extension(oid: String, value: ByteArray, critical: Boolean = false): ByteArray =
        if (critical) Der.seq(Der.oid(oid), Der.bool(true), Der.octet(value)) else Der.seq(Der.oid(oid), Der.octet(value))

    private fun commonName(cn: String) = Der.seq(Der.set(Der.seq(Der.oid("2.5.4.3"), Der.utf8(cn))))

    /** Só um identificador (RFC 5280 4.2.1.2 deixa a escolha livre). */
    private fun keyId(key: PublicKey): ByteArray = MessageDigest.getInstance("SHA-256").digest(key.encoded).copyOf(20)

    private const val HOST = "hodie"

    /** Validade abaixo de 398 dias: alguns navegadores recusam certificados mais longos. */
    const val VALID_DAYS = 397L
    const val CA_VALID_DAYS = 3650L

    private const val OID_ECDSA_SHA256 = "1.2.840.10045.4.3.2"
    private const val EXT_KEY_USAGE = "2.5.29.37"
    private const val SUBJECT_KEY_ID = "2.5.29.14"
    private val SERVER_AUTH = Der.seq(Der.oid("1.3.6.1.5.5.7.3.1"))

    /** Rede e máscara, como o nameConstraints pede. */
    private val LAN: List<ByteArray> = listOf(
        listOf(10, 0, 0, 0, 255, 0, 0, 0),
        listOf(172, 16, 0, 0, 255, 240, 0, 0),
        listOf(192, 168, 0, 0, 255, 255, 0, 0),
    ).map { n -> ByteArray(8) { n[it].toByte() } }
}

/** O mínimo de DER (X.690) para os certificados acima. */
internal object Der {
    fun tlv(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val n = content.size
        when {
            n < 0x80 -> out.write(n)
            else -> {
                val len = BigInteger.valueOf(n.toLong()).toByteArray().dropWhile { it == 0.toByte() }
                out.write(0x80 or len.size)
                len.forEach { out.write(it.toInt()) }
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    fun seq(vararg parts: ByteArray) = tlv(0x30, concat(parts))
    fun set(vararg parts: ByteArray) = tlv(0x31, concat(parts))
    fun int(v: BigInteger) = tlv(0x02, v.toByteArray())
    fun bool(v: Boolean) = tlv(0x01, byteArrayOf(if (v) 0xFF.toByte() else 0))
    fun octet(v: ByteArray) = tlv(0x04, v)
    fun bitString(v: ByteArray) = tlv(0x03, byteArrayOf(0) + v)
    fun utf8(s: String) = tlv(0x0C, s.toByteArray(Charsets.UTF_8))
    fun explicit(n: Int, content: ByteArray) = tlv(0xA0 or n, content)

    fun oid(dotted: String): ByteArray {
        val arcs = dotted.split('.').map { it.toLong() }
        val out = ByteArrayOutputStream()
        out.write((arcs[0] * 40 + arcs[1]).toInt())
        for (arc in arcs.drop(2)) {
            val groups = ArrayDeque<Int>()
            var v = arc
            do { groups.addFirst((v and 0x7F).toInt()); v = v shr 7 } while (v > 0)
            groups.forEachIndexed { i, g -> out.write(if (i < groups.size - 1) g or 0x80 else g) }
        }
        return tlv(0x06, out.toByteArray())
    }

    /** UTCTime até 2049, GeneralizedTime depois (RFC 5280 4.1.2.5). */
    fun time(t: Instant): ByteArray {
        val utc = t.atOffset(ZoneOffset.UTC)
        return if (utc.year in 1950..2049) {
            tlv(0x17, utc.format(DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'")).toByteArray(Charsets.US_ASCII))
        } else {
            tlv(0x18, utc.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss'Z'")).toByteArray(Charsets.US_ASCII))
        }
    }

    private fun concat(parts: Array<out ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach(out::write)
        return out.toByteArray()
    }
}
