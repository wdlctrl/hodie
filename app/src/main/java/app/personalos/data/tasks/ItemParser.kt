package app.personalos.data.tasks

import app.personalos.data.links.UrlNorm
import kotlinx.serialization.Serializable

/** Item de lista como foi escrito. */
@Serializable
data class ItemInput(val name: String, val quantity: String? = null, val url: String? = null)

/**
 * "leite, 2x pão, arroz 5 kg" → itens com nome, quantidade e link.
 * Separam itens: vírgula, ponto e vírgula e quebra de linha. "1,5 kg" e as vírgulas de uma URL não separam.
 */
object ItemParser {
    private val URL = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val SEPARATOR = Regex("""[;\n]|(?<!\d),|,(?!\d)""")

    private const val NUM = """\d{1,5}(?:[.,]\d{1,3})?"""
    private const val UNIT = """kg|kgs|g|gr|l|lt|lts|ml|un|und|unid|unidades?|pct|pcts|pacotes?|cx|caixas?|latas?|garrafas?|litros?|quilos?|gramas?|d[úu]zias?|rolos?|potes?|sacos?|bandejas?|maços?"""

    /** "2x leite", "2 x leite". */
    private val TIMES_FIRST = Regex("""^($NUM)\s*x\s+(.+)$""", RegexOption.IGNORE_CASE)
    /** "2 kg de arroz", "3 pacotes café". */
    private val UNIT_FIRST = Regex("""^($NUM)\s*($UNIT)\s+(?:de\s+)?(.+)$""", RegexOption.IGNORE_CASE)
    /** "leite 2", "leite 2x", "leite x2", "arroz 5 kg", "café 3 pacotes". */
    private val LAST = Regex("""^(.*\p{L}.*?)\s+(?:x\s?)?($NUM)\s*(x|$UNIT)?$""", RegexOption.IGNORE_CASE)

    fun parse(raw: String): List<ItemInput> = split(raw).mapNotNull(::item)

    private fun split(raw: String): List<String> {
        val urls = URL.findAll(raw).map { it.range.first until it.range.first + trimUrl(it.value).length }.toList()
        val out = ArrayList<String>()
        var from = 0
        for (m in SEPARATOR.findAll(raw)) {
            if (urls.any { m.range.first in it }) continue
            out += raw.substring(from, m.range.first)
            from = m.range.last + 1
        }
        out += raw.substring(from)
        return out
    }

    private fun trimUrl(s: String) = s.trimEnd('.', ',', ';', ')', '!', '?')

    private fun item(part: String): ItemInput? {
        val found = URL.find(part)
        val url = found?.let { trimUrl(it.value) }
        val text = (if (found != null) part.removeRange(found.range) else part).replace(Regex("""\s+"""), " ").trim()
        if (text.isEmpty()) return url?.let { ItemInput(UrlNorm.domainOf(it), url = it) }
        TIMES_FIRST.find(text)?.let { return ItemInput(it.groupValues[2].trim(), it.groupValues[1], url) }
        UNIT_FIRST.find(text)?.let { return ItemInput(it.groupValues[3].trim(), "${it.groupValues[1]} ${it.groupValues[2]}", url) }
        LAST.find(text)?.let {
            val unit = it.groupValues[3].takeIf { u -> u.isNotEmpty() && !u.equals("x", true) }
            return ItemInput(it.groupValues[1].trim(), listOfNotNull(it.groupValues[2], unit).joinToString(" "), url)
        }
        return ItemInput(text, null, url)
    }
}
