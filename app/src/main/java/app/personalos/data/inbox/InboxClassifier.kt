package app.personalos.data.inbox

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters
import app.personalos.data.tasks.ItemInput
import app.personalos.data.tasks.ItemParser
import app.personalos.data.tasks.Recurrence

/**
 * Regras da Omni-Inbox (decididas em 03/12/2026), nesta ordem:
 * 1. prefixo "c:" ou "c farmácia:" → itens numa lista (uma URL ali é o link do item)
 * 2. contém URL                  → Link
 * 3. prefixo "t:", "l:" ou "h:" → Task, Livro ("Título - Autor") ou Hábito
 * 4. o resto                     → Task, extraindo data/hora em português
 *
 * Na tarefa, também lê a repetição ("todo dia 7", "todo mês", "toda segunda",
 * "semanal", "diária", "todo ano") e, no fim do texto, "avisar" (liga o aviso);
 * "backlog"/"sem data" no fim só saem do título.
 *
 * Sem heurística de adivinhação: o toast "Alterar" corrige o resto.
 */
object InboxClassifier {

    sealed interface Result {
        data class Link(val url: String, val note: String?) : Result
        data class Book(val title: String, val author: String?) : Result
        data class Habit(val name: String) : Result
        /** [list] null = a lista padrão. */
        data class Shopping(val list: String?, val items: List<ItemInput>) : Result
        data class Task(
            val title: String,
            val dueDate: LocalDate?,
            val dueTime: LocalTime?,
            val recurrence: Recurrence? = null,
            val remind: Boolean = false,
        ) : Result
    }

    private val URL = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val PREFIX = Regex("""^\s*([tlh])\s*:\s*""", RegexOption.IGNORE_CASE)

    /**
     * "c:" ou "c nome:". O ":" de uma hora ("c médico 14:30") ou de um endereço ("c https://…") não conta.
     */
    private val LIST_PREFIX = Regex("""^\s*c(?:\s+(\p{L}[^:\n,]{0,59}?))?\s*:(?!//)(?!(?<=\d:)\d)\s*""", RegexOption.IGNORE_CASE)

    fun classify(raw: String, today: LocalDate): Result {
        if (LIST_PREFIX.containsMatchIn(raw)) return shoppingOf(raw)
        return linkOf(raw) ?: classifyText(raw.trim(), today)
    }

    /** Lê o texto como itens de lista, com ou sem o prefixo "c:". */
    fun shoppingOf(raw: String): Result.Shopping {
        val m = LIST_PREFIX.find(raw) ?: return Result.Shopping(null, ItemParser.parse(stripPrefix(raw)))
        return Result.Shopping(m.groupValues[1].trim().ifEmpty { null }, ItemParser.parse(raw.substring(m.range.last + 1)))
    }

    /** O texto como link, se tiver uma URL. */
    fun linkOf(raw: String): Result.Link? {
        val text = raw.replaceFirst(LIST_PREFIX, "").trim()
        URL.find(text)?.let { m ->
            val url = m.value.trimEnd('.', ',', ';', ')', '!', '?')
            val note = text.removeRange(m.range).trim().ifBlank { null }
            return Result.Link(url, note)
        }
        return null
    }

    private fun classifyText(text: String, today: LocalDate): Result {
        PREFIX.find(text)?.let { m ->
            val body = text.substring(m.range.last + 1).trim()
            return when (m.groupValues[1].lowercase()) {
                "t" -> parseTask(body, today)
                "l" -> bookOf(text)
                else -> Result.Habit(body)
            }
        }

        return parseTask(text, today)
    }

    /** Texto sem o prefixo ("t:", "l:", "h:", "c:", "c nome:"), para quando o módulo é escolhido à mão. */
    fun stripPrefix(raw: String): String {
        val text = raw.trim()
        return text.replaceFirst(if (LIST_PREFIX.containsMatchIn(text)) LIST_PREFIX else PREFIX, "").trim()
    }

    fun bookOf(raw: String): Result.Book {
        val parts = stripPrefix(raw).split(" - ", limit = 2)
        return Result.Book(parts[0].trim(), parts.getOrNull(1)?.trim()?.ifBlank { null })
    }

    // ---------- datas e horas ----------

    private val WEEKDAYS = mapOf(
        "segunda" to DayOfWeek.MONDAY,
        "terca" to DayOfWeek.TUESDAY,
        "quarta" to DayOfWeek.WEDNESDAY,
        "quinta" to DayOfWeek.THURSDAY,
        "sexta" to DayOfWeek.FRIDAY,
        "sabado" to DayOfWeek.SATURDAY,
        "domingo" to DayOfWeek.SUNDAY,
    )

    // Conectores que sobram no título depois de tirar a data ("até sexta", "às 14h").
    private const val LEAD = """(?:(?<![\p{L}\d])(?:até|ate|para|pra|na|no|dia|em)\s+)?"""
    private const val TIME_LEAD = """(?:(?<![\p{L}\d])(?:às|as|a)\s+)?"""

    private val RELATIVE = Regex(
        LEAD + """\b(depois\s+de\s+amanh[ãa]|amanh[ãa]|hoje)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val WEEKDAY = Regex(
        LEAD + """\b(segunda|ter[çc]a|quarta|quinta|sexta|s[áa]bado|domingo)(?:-feira)?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val NUMERIC_DATE = Regex(
        LEAD + """\b(\d{1,2})/(\d{1,2})(?:/(\d{2,4}))?\b""",
        RegexOption.IGNORE_CASE,
    )
    private val TIME = Regex(
        TIME_LEAD + """\b([01]?\d|2[0-3])(?::([0-5]\d)|h([0-5]\d)?)(?![\w/])""",
        RegexOption.IGNORE_CASE,
    )

    // ---------- repetição e palavras de comando ----------

    private const val DAY_NAME = """(segunda|ter[çc]a|quarta|quinta|sexta|s[áa]bado|domingo)s?(?:-feiras?)?"""
    private val R_MONTH_DAY = Regex("""\btodo\s+(?:m[êe]s,?\s+(?:no\s+)?)?dia\s+(\d{1,2})\b""", RegexOption.IGNORE_CASE)
    private val R_MONTH = Regex("""\b(?:todo\s+m[êe]s|mensal(?:mente)?)\b""", RegexOption.IGNORE_CASE)
    private val R_WEEKDAY = Regex("""\btod[ao]s?\s+(?:[ao]s\s+)?$DAY_NAME\b""", RegexOption.IGNORE_CASE)
    private val R_WEEK = Regex("""\b(?:toda\s+semana|semanal(?:mente)?)\b""", RegexOption.IGNORE_CASE)
    private val R_DAY = Regex("""\b(?:todos\s+os\s+dias|todo\s+dia|di[áa]ri[ao]|diariamente)\b""", RegexOption.IGNORE_CASE)
    private val R_YEAR = Regex("""\b(?:todo\s+ano|anual(?:mente)?)\b""", RegexOption.IGNORE_CASE)

    /** "avisar" e "backlog" só valem no fim, para não comer "Avisar o João". */
    private val TRAILING = Regex("""[\s,–-]*\b(avisar|backlog|sem\s+data)\s*$""", RegexOption.IGNORE_CASE)

    /** Tira a repetição do texto. Devolve a regra e a primeira data que ela sugere. */
    private fun recurrenceOf(text: String, today: LocalDate): Triple<String, Recurrence?, LocalDate?> {
        R_MONTH_DAY.find(text)?.let { m ->
            val d = m.groupValues[1].toInt()
            if (d in 1..31) {
                fun on(month: LocalDate) = month.withDayOfMonth(minOf(d, month.lengthOfMonth()))
                val first = on(today).let { if (it.isBefore(today)) on(today.withDayOfMonth(1).plusMonths(1)) else it }
                return Triple(text.removeRange(m.range), Recurrence(Recurrence.Freq.MONTHLY, byMonthDay = d), first)
            }
        }
        R_WEEKDAY.find(text)?.let { m ->
            val day = WEEKDAYS.getValue(normalize(m.groupValues[1]))
            val first = today.with(TemporalAdjusters.nextOrSame(day))
            return Triple(text.removeRange(m.range), Recurrence(Recurrence.Freq.WEEKLY, byDay = setOf(day)), first)
        }
        for ((re, freq) in listOf(
            R_MONTH to Recurrence.Freq.MONTHLY, R_WEEK to Recurrence.Freq.WEEKLY,
            R_DAY to Recurrence.Freq.DAILY, R_YEAR to Recurrence.Freq.YEARLY,
        )) re.find(text)?.let { m -> return Triple(text.removeRange(m.range), Recurrence(freq), null) }
        return Triple(text, null, null)
    }

    /** Lê o texto como tarefa, sem olhar URL nem prefixo (usado pelo "Alterar"). */
    fun parseTask(text: String, today: LocalDate): Result.Task {
        var rest = text
        var date: LocalDate? = null
        var time: LocalTime? = null
        var remind = false

        // "backlog" só sai do título: sem data, a tarefa já cai no Backlog; com data, a data vale.
        while (true) {
            val m = TRAILING.find(rest) ?: break
            if (normalize(m.groupValues[1]) == "avisar") remind = true
            rest = rest.removeRange(m.range)
        }

        val (withoutRule, recurrence, ruleDate) = recurrenceOf(rest, today)
        rest = withoutRule

        TIME.find(rest)?.let { m ->
            val h = m.groupValues[1].toInt()
            val min = (m.groupValues[2].ifEmpty { m.groupValues[3] }).ifEmpty { "0" }.toInt()
            time = LocalTime.of(h, min)
            rest = rest.removeRange(m.range)
        }

        RELATIVE.find(rest)?.let { m ->
            val word = normalize(m.groupValues[1])
            date = when {
                word.startsWith("depois") -> today.plusDays(2)
                word.startsWith("amanha") -> today.plusDays(1)
                else -> today
            }
            rest = rest.removeRange(m.range)
        }

        if (date == null) WEEKDAY.find(rest)?.let { m ->
            val day = WEEKDAYS.getValue(normalize(m.groupValues[1]))
            // Sempre a próxima ocorrência; "sexta" dita numa sexta = a da semana que vem.
            date = today.with(TemporalAdjusters.next(day))
            rest = rest.removeRange(m.range)
        }

        if (date == null) NUMERIC_DATE.find(rest)?.let { m ->
            val d = m.groupValues[1].toInt()
            val mo = m.groupValues[2].toInt()
            val yRaw = m.groupValues[3]
            val parsed = runCatching {
                if (yRaw.isNotEmpty()) {
                    val y = yRaw.toInt().let { if (it < 100) 2000 + it else it }
                    LocalDate.of(y, mo, d)
                } else {
                    // Sem ano: a próxima vez que esse dia acontece.
                    LocalDate.of(today.year, mo, d).let { if (it.isBefore(today)) it.plusYears(1) else it }
                }
            }.getOrNull()
            if (parsed != null) {
                date = parsed
                rest = rest.removeRange(m.range)
            }
        }

        if (date == null) date = ruleDate
        // Repetição, hora ou aviso sem data = hoje.
        if (date == null && (recurrence != null || time != null || remind)) date = today

        val title = cleanTitle(rest)
        return Result.Task(title = title.ifBlank { text }, dueDate = date, dueTime = time, recurrence = recurrence, remind = remind)
    }

    /** Junta os separadores que sobraram ("Pagar - - x" → "Pagar - x") e apara as pontas. */
    private fun cleanTitle(s: String): String =
        s.replace(Regex("""\s+([,–-])(?:\s*[,–-])+(?=\s|$)"""), " $1")
            .replace(Regex("""\s{2,}"""), " ")
            .trim().trim(',', '-', '–').trim()

    private fun normalize(s: String): String =
        s.lowercase()
            .replace('ã', 'a').replace('á', 'a').replace('ç', 'c')
            .replace(Regex("""\s+"""), " ")
}
