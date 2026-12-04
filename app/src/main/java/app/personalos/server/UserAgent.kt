package app.personalos.server

/** "Mozilla/5.0 (X11; Linux x86_64) … Firefox/140.0" → "Firefox · Linux" */
object UserAgent {
    fun short(ua: String?): String {
        if (ua.isNullOrBlank()) return "Navegador"
        val browser = when {
            "Edg/" in ua -> "Edge"
            "OPR/" in ua -> "Opera"
            "Firefox/" in ua -> "Firefox"
            "Chrome/" in ua -> "Chrome"
            "Safari/" in ua -> "Safari"
            else -> "Navegador"
        }
        val os = when {
            "Android" in ua -> "Android"
            "iPhone" in ua || "iPad" in ua -> "iOS"
            "Windows" in ua -> "Windows"
            "Mac OS" in ua -> "macOS"
            "Linux" in ua -> "Linux"
            else -> null
        }
        return if (os != null) "$browser · $os" else browser
    }
}
