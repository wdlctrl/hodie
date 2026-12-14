package app.personalos.security

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Certificado autoassinado do painel (TASKS 2.4): ECDSA P-256, gerado no celular.
 *
 * O Android não tem API pública para montar um X.509, e trazer o BouncyCastle só para isso pesa;
 * então o DER é montado aqui. É uma estrutura fixa e pequena, conferida nos testes pelo
 * CertificateFactory (que valida a assinatura).
 */
object SelfSignedCert {

    class Identity(val key: PrivateKey, val cert: X509Certificate) {
        /** SHA-256 do certificado, como os navegadores mostram: "AB:CD:…". */
        val fingerprint: String get() = fingerprint(cert)
    }

    fun generate(
        commonName: String = "hodie",
        now: Instant = Instant.now(),
        validDays: Long = VALID_DAYS,
        random: SecureRandom = SecureRandom(),
    ): Identity {
        val pair = KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"), random)
        }.generateKeyPair()

        val serial = BigInteger(1, ByteArray(16).also(random::nextBytes))
        val name = Der.seq(Der.set(Der.seq(Der.oid(OID_CN), Der.utf8(commonName))))
        val algorithm = Der.seq(Der.oid(OID_ECDSA_SHA256))
        val extensions = Der.seq(
            // basicConstraints: não é CA (crítica)
            Der.seq(Der.oid("2.5.29.19"), Der.bool(true), Der.octet(Der.seq())),
            // keyUsage: digitalSignature (crítica)
            Der.seq(Der.oid("2.5.29.15"), Der.bool(true), Der.octet(byteArrayOf(0x03, 0x02, 0x07, 0x80.toByte()))),
            // extKeyUsage: serverAuth
            Der.seq(Der.oid("2.5.29.37"), Der.octet(Der.seq(Der.oid("1.3.6.1.5.5.7.3.1")))),
            // subjectAltName: dNSName (o endereço é um IP que muda; o navegador avisa de qualquer jeito)
            Der.seq(Der.oid("2.5.29.17"), Der.octet(Der.seq(Der.tlv(0x82, commonName.toByteArray(Charsets.US_ASCII))))),
        )
        val tbs = Der.seq(
            Der.explicit(0, Der.int(BigInteger.valueOf(2))), // v3
            Der.int(serial),
            algorithm,
            name,
            // Um dia antes, para relógio de PC um pouco atrasado.
            Der.seq(Der.time(now.minusSeconds(86_400)), Der.time(now.plusSeconds(validDays * 86_400))),
            name,
            pair.public.encoded, // SubjectPublicKeyInfo já em DER
            Der.explicit(3, extensions),
        )
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private, random)
            update(tbs)
            sign() // ECDSA-Sig-Value em DER
        }
        val der = Der.seq(tbs, algorithm, Der.bitString(signature))
        return Identity(pair.private, parse(der))
    }

    fun parse(der: ByteArray): X509Certificate =
        CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate

    fun fingerprint(cert: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }

    /** Validade abaixo de 398 dias: alguns navegadores recusam certificados mais longos. */
    const val VALID_DAYS = 397L

    private const val OID_CN = "2.5.4.3"
    private const val OID_ECDSA_SHA256 = "1.2.840.10045.4.3.2"
}

/** O mínimo de DER (X.690) para o certificado acima. */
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
