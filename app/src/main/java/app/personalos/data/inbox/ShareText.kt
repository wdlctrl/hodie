package app.personalos.data.inbox

/**
 * Junta o que outro app manda pelo "Compartilhar" num texto para a Inbox.
 * Navegadores mandam a URL em EXTRA_TEXT e o título da página em EXTRA_SUBJECT:
 * o título vira a nota do link. Sem URL, o assunto é ignorado (costuma ser lixo, como "Compartilhado via…").
 */
object ShareText {
    private val URL = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    const val MAX = 2000

    fun compose(text: CharSequence?, subject: CharSequence?): String? {
        val t = text?.toString()?.trim().orEmpty()
        val s = subject?.toString()?.trim().orEmpty()
        val raw = when {
            t.isEmpty() -> s
            s.isNotEmpty() && URL.containsMatchIn(t) && !t.contains(s, ignoreCase = true) && URL.matchEntire(t) != null -> "$t $s"
            else -> t
        }
        return raw.take(MAX).trim().ifEmpty { null }
    }
}
