package app.hodie.ui

import app.hodie.data.books.BookView
import app.hodie.data.db.Book
import app.hodie.data.tasks.TaskView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Textos de data das listas, iguais no app e no painel (web/src/format.ts). */
object Format {
    private val WEEKDAY = listOf("seg", "ter", "qua", "qui", "sex", "sáb", "dom")
    private val WEEKDAY_LONG = listOf("Segunda", "Terça", "Quarta", "Quinta", "Sexta", "Sábado", "Domingo")
    private val MONTH = listOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")
    private val MONTH_LONG = listOf(
        "Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho",
        "Julho", "Agosto", "Setembro", "Outubro", "Novembro", "Dezembro",
    )
    val PRIORITY = listOf("", "baixa", "média", "alta", "urgente")

    /** Para busca: minúsculas e sem acento ("Retórica" → "retorica"). */
    fun fold(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

    fun ddmm(d: LocalDate) = "%02d/%02d".format(d.dayOfMonth, d.monthValue)

    /** "hoje", "amanhã", "sex 04/12", "16/01/2027". */
    fun day(d: LocalDate, today: LocalDate): String {
        val diff = ChronoUnit.DAYS.between(today, d)
        return when {
            diff == 0L -> "hoje"
            diff == 1L -> "amanhã"
            diff == -1L -> "ontem"
            diff in 2..6 || diff in -6..-2 -> WEEKDAY[d.dayOfWeek.value - 1] + " " + ddmm(d)
            d.year == today.year -> ddmm(d)
            else -> ddmm(d) + "/" + d.year
        }
    }

    /** Linha de baixo de uma tarefa: quando, hora, repetição. Prioridade e tags vão à parte. */
    /** "812 B", "34 KB", "1,2 MB". */
    fun fileSize(bytes: Long): String = when {
        bytes < 1_000 -> "$bytes B"
        bytes < 1_000_000 -> "${Math.round(bytes / 1_000.0)} KB"
        else -> "%.1f MB".format(java.util.Locale.ROOT, bytes / 1_000_000.0).replace('.', ',')
    }

    fun taskMeta(t: TaskView, today: LocalDate): String {
        val parts = mutableListOf<String>()
        val due = t.dueDate?.let(LocalDate::parse)
        when {
            due == null -> {}
            t.overdue -> ChronoUnit.DAYS.between(due, today).let { parts += "atrasada $it ${if (it == 1L) "dia" else "dias"}" }
            else -> parts += day(due, today)
        }
        t.dueTime?.let { parts += it }
        // Repetição e aviso viram ícones na lista (TaskRow).
        return parts.joinToString(" · ")
    }

    /** Cabeçalho de grupo em Próximos: "Amanhã", "Sexta, 4 dez", "Janeiro de 2027". */
    fun upcomingGroup(d: LocalDate, today: LocalDate): String {
        val diff = ChronoUnit.DAYS.between(today, d)
        return when {
            diff == 1L -> "Amanhã"
            diff in 2..6 -> WEEKDAY_LONG[d.dayOfWeek.value - 1] + ", " + d.dayOfMonth + " " + MONTH[d.monthValue - 1]
            diff in 7..13 -> "Próxima semana"
            d.year == today.year -> MONTH_LONG[d.monthValue - 1]
            else -> MONTH_LONG[d.monthValue - 1] + " de " + d.year
        }
    }

    /** Cabeçalho de grupo em Concluídas, pelo dia da conclusão. */
    fun doneGroup(completedAt: Long, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
        val d = Instant.ofEpochMilli(completedAt).atZone(zone).toLocalDate()
        val diff = ChronoUnit.DAYS.between(d, today)
        return when {
            diff <= 0L -> "Hoje"
            diff == 1L -> "Ontem"
            diff < 7 -> "Esta semana"
            d.year == today.year -> MONTH_LONG[d.monthValue - 1]
            else -> MONTH_LONG[d.monthValue - 1] + " de " + d.year
        }
    }

    fun doneMeta(completedAt: Long, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String =
        "concluída " + day(Instant.ofEpochMilli(completedAt).atZone(zone).toLocalDate(), today)

    /** "Quinta-feira" / "3 de dezembro" do cabeçalho de Hoje. */
    fun headerWeekday(d: LocalDate) = WEEKDAY_LONG[d.dayOfWeek.value - 1] + if (d.dayOfWeek.value <= 5) "-feira" else ""
    fun headerDate(d: LocalDate) = "${d.dayOfMonth} de ${MONTH_LONG[d.monthValue - 1].lowercase()}"
    /** "quinta-feira, 3 de dezembro" (minúsculas, como o resto da interface). */
    fun longDate(d: LocalDate) = "${headerWeekday(d).lowercase()}, ${headerDate(d)}"

    // ---------- livros ----------

    val FORMAT = mapOf(Book.FORMAT_EBOOK to "E-book", Book.FORMAT_PAPERBACK to "Brochura", Book.FORMAT_HARDCOVER to "Capa dura")

    /** 4.5 → "★★★★½". */
    fun stars(r: Double): String = "★".repeat(r.toInt()) + if (r % 1.0 >= 0.5) "½" else ""

    /** dd/mm no ano corrente, dd/mm/aa nos outros. */
    fun shortDate(iso: String, today: LocalDate): String {
        val d = LocalDate.parse(iso)
        return if (d.year == today.year) ddmm(d) else ddmm(d) + "/%02d".format(d.year % 100)
    }

    /** Linha de baixo de cada livro na lista. */
    fun bookLine(b: BookView, today: LocalDate): String = when (b.status) {
        Book.STATUS_READING -> b.startedDate?.let { "começou " + shortDate(it, today) } ?: "lendo"
        Book.STATUS_ABANDONED -> b.finishedDate?.let { "abandonado em " + shortDate(it, today) } ?: "abandonado"
        Book.STATUS_FINISHED -> listOfNotNull(
            b.rating?.let(::stars),
            b.finishedDate?.let { "terminou " + shortDate(it, today) },
        ).joinToString(" · ").ifEmpty { "lido" }
        else -> listOfNotNull(b.pages?.let { "$it páginas" }, b.publishedYear?.toString()).joinToString(" · ")
    }

    /** Iniciais para o bloco sem capa: "O Nome do Vento" → "NV". */
    fun initials(title: String): String {
        val small = setOf("o", "a", "os", "as", "de", "da", "do", "das", "dos", "e", "the", "of", "um", "uma")
        val words = title.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        val main = words.filter { it.lowercase() !in small }.ifEmpty { words }
        return main.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "?" }
    }
}
