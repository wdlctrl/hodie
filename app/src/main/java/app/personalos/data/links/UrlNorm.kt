package app.personalos.data.links

import java.net.URI

/** Uma URL salva duas vezes vira o mesmo link: esquema e host em minúsculas, sem rastreadores e sem `#` vazio. */
object UrlNorm {
    private val TRACKING = Regex("""^(utm_[a-z_]+|fbclid|gclid|dclid|msclkid|igshid|mc_cid|mc_eid)$""", RegexOption.IGNORE_CASE)

    fun normalize(raw: String): String {
        val s = raw.trim().trimEnd('#')
        val uri = runCatching { URI(s) }.getOrNull() ?: return s
        val scheme = uri.scheme?.lowercase() ?: return s
        val host = uri.host?.lowercase() ?: return s
        val query = uri.rawQuery?.split('&')?.filter { p -> p.isNotEmpty() && !TRACKING.matches(p.substringBefore('=')) }
            ?.joinToString("&")?.ifEmpty { null }
        val port = if (uri.port == -1 || (scheme == "https" && uri.port == 443) || (scheme == "http" && uri.port == 80)) "" else ":${uri.port}"
        val path = uri.rawPath?.ifEmpty { "/" } ?: "/"
        return buildString {
            append(scheme).append("://")
            uri.rawUserInfo?.let { append(it).append('@') }
            append(host).append(port).append(path)
            query?.let { append('?').append(it) }
            uri.rawFragment?.takeIf { it.isNotEmpty() }?.let { append('#').append(it) }
        }
    }

    fun domainOf(url: String): String =
        runCatching { URI(url).host }.getOrNull()?.removePrefix("www.")?.lowercase()
            ?: url.substringAfter("://").substringBefore('/').removePrefix("www.").lowercase()
}
