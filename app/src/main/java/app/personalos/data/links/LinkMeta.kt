package app.personalos.data.links

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** Baixa uma URL. Separado para os testes trocarem por um falso. */
fun interface Fetcher {
    /** Corpo da resposta (até `max` bytes) e o tipo, ou null se falhar. */
    suspend fun get(url: String, max: Int): Fetched?
}

class Fetched(val body: ByteArray, val contentType: String?, val finalUrl: String)

/** HttpURLConnection simples: segue redirecionamentos, 8 s de limite, só http(s). */
object HttpFetcher : Fetcher {
    override suspend fun get(url: String, max: Int): Fetched? = runCatching {
        var current = url
        repeat(5) {
            if (!current.startsWith("https://") && !current.startsWith("http://")) return null
            val c = URL(current).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 8_000
            c.readTimeout = 8_000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) hodie")
            c.setRequestProperty("Accept", "text/html,application/xhtml+xml,image/*;q=0.8,*/*;q=0.5")
            c.setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
            try {
                val code = c.responseCode
                if (code in 300..399) {
                    current = URI(current).resolve(c.getHeaderField("Location") ?: return null).toString()
                    return@repeat
                }
                if (code !in 200..299) return null
                val out = ByteArrayOutputStream()
                c.inputStream.use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (out.size() < max) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, minOf(n, max - out.size()))
                    }
                }
                return Fetched(out.toByteArray(), c.contentType, current)
            } finally {
                c.disconnect()
            }
        }
        null
    }.getOrNull()
}

/** Leitura do HTML: título da página e onde está o ícone. Sem rede, para dar para testar. */
object PageParser {
    private val META = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val LINK = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val TITLE = Regex("""<title[^>]*>([\s\S]*?)</title>""", RegexOption.IGNORE_CASE)
    private val ATTR = Regex("""([a-zA-Z:-]+)\s*=\s*("([^"]*)"|'([^']*)'|([^\s>]+))""")

    private fun attrs(tag: String): Map<String, String> =
        ATTR.findAll(tag).associate { m ->
            m.groupValues[1].lowercase() to (m.groups[3]?.value ?: m.groups[4]?.value ?: m.groups[5]?.value ?: "")
        }

    fun title(html: String): String? {
        val head = html.take(300_000)
        val og = META.findAll(head).map { attrs(it.value) }.firstOrNull {
            (it["property"] ?: it["name"])?.lowercase() in setOf("og:title", "twitter:title")
        }?.get("content")
        return (og ?: TITLE.find(head)?.groupValues?.get(1))?.let(::clean)?.takeIf { it.isNotEmpty() }?.take(300)
    }

    /** Ícones em ordem de preferência: apple-touch-icon, ícone declarado (o maior), e /favicon.ico. */
    fun icons(html: String, pageUrl: String): List<String> {
        val base = runCatching { URI(pageUrl) }.getOrNull() ?: return emptyList()
        val found = LINK.findAll(html.take(300_000)).map { attrs(it.value) }.mapNotNull { a ->
            val rel = a["rel"]?.lowercase()?.split(Regex("\\s+")) ?: return@mapNotNull null
            val href = a["href"]?.takeIf { it.isNotBlank() && !it.startsWith("data:") } ?: return@mapNotNull null
            val size = a["sizes"]?.substringBefore('x')?.toIntOrNull() ?: 0
            val rank = when {
                "apple-touch-icon" in rel || "apple-touch-icon-precomposed" in rel -> 3
                "icon" in rel -> if (a["type"]?.contains("svg") == true || href.endsWith(".svg")) 0 else 2
                else -> return@mapNotNull null
            }
            if (rank == 0) return@mapNotNull null // SVG: o Android não decodifica
            Triple(rank, size, runCatching { base.resolve(decode(href).trim()).toString() }.getOrNull() ?: return@mapNotNull null)
        }.sortedWith(compareByDescending<Triple<Int, Int, String>> { it.first }.thenByDescending { it.second }).map { it.third }.toList()
        val ico = "${base.scheme}://${base.authority}/favicon.ico"
        return (found + ico).distinct()
    }

    private fun clean(s: String) = decode(s.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()

    private val ENTITIES = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ", "#39" to "'", "mdash" to "—", "ndash" to "–", "hellip" to "…")

    fun decode(s: String): String = Regex("&(#x[0-9a-fA-F]+|#\\d+|[a-zA-Z]+|#39);").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value
            else -> ENTITIES[e.lowercase()] ?: m.value
        }
    }

    /** Lê o HTML no charset declarado (cabeçalho ou <meta charset>), UTF-8 se não houver. */
    fun text(body: ByteArray, contentType: String?): String {
        val fromHeader = contentType?.let { Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
        val sniff = String(body, 0, minOf(body.size, 4096), Charsets.ISO_8859_1)
        val fromMeta = Regex("""<meta[^>]+charset=["']?([\w-]+)""", RegexOption.IGNORE_CASE).find(sniff)?.groupValues?.get(1)
        val cs = (fromHeader ?: fromMeta)?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
        return String(body, cs)
    }
}

/** Ícone por domínio em files/favicons. Não vai no export: é cache. */
class FaviconStore(val dir: File) {
    /** Sobe a cada ícone salvo, para as telas recarregarem. */
    val version = kotlinx.coroutines.flow.MutableStateFlow(0)

    private val safe = Regex("[a-z0-9.-]{1,253}")

    fun file(domain: String): File? {
        if (!safe.matches(domain)) return null
        return listOf("png", "ico", "jpg", "webp", "gif").map { File(dir, "$domain.$it") }.firstOrNull { it.isFile }
    }

    /** Já tentou e não achou (marca vale 7 dias). */
    fun missing(domain: String, now: Long): Boolean {
        val f = File(dir, "$domain.none")
        return f.isFile && now - f.lastModified() < 7L * 24 * 3600 * 1000
    }

    fun markMissing(domain: String) {
        if (!safe.matches(domain)) return
        dir.mkdirs()
        File(dir, "$domain.none").writeText("")
    }

    fun save(domain: String, bytes: ByteArray): Boolean {
        if (!safe.matches(domain)) return false
        val ext = imageExt(bytes) ?: return false
        dir.mkdirs()
        File(dir, "$domain.none").delete()
        File(dir, "$domain.$ext").writeBytes(bytes)
        version.value++
        return true
    }

    companion object {
        fun imageExt(b: ByteArray): String? = when {
            b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() -> "png"
            b.size > 4 && b[0] == 0.toByte() && b[1] == 0.toByte() && b[2] == 1.toByte() && b[3] == 0.toByte() -> "ico"
            b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "jpg"
            b.size > 12 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WEBP" -> "webp"
            b.size > 6 && String(b, 0, 3, Charsets.US_ASCII) == "GIF" -> "gif"
            else -> null
        }

        fun contentType(f: File) = when (f.extension) {
            "png" -> "image/png"
            "ico" -> "image/x-icon"
            "jpg" -> "image/jpeg"
            "webp" -> "image/webp"
            else -> "image/gif"
        }
    }
}
