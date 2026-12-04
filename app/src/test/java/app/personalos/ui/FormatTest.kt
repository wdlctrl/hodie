package app.personalos.ui

import app.personalos.data.books.BookView
import app.personalos.data.tasks.TaskView
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

class FormatTest {
    private val today = LocalDate.of(2026, 12, 3) // quinta
    private fun d(s: String) = LocalDate.parse(s)
    private fun task(due: String?, time: String? = null, overdue: Boolean = false, rec: String? = null, remind: Boolean = false) =
        TaskView(id = 1, title = "x", dueDate = due, dueTime = time, overdue = overdue, recurrenceLabel = rec, remind = remind)

    @Test fun dias() {
        assertEquals("hoje", Format.day(today, today))
        assertEquals("amanhã", Format.day(d("2026-12-04"), today))
        assertEquals("seg 07/12", Format.day(d("2026-12-07"), today))
        assertEquals("16/12", Format.day(d("2026-12-16"), today))
        assertEquals("05/01/2027", Format.day(d("2027-01-05"), today))
    }

    @Test fun meta_da_tarefa() {
        assertEquals("atrasada 1 dia", Format.taskMeta(task("2026-12-02", overdue = true), today))
        // Repetição e aviso viram ícones; sem data não escreve nada.
        assertEquals("hoje · 16:00", Format.taskMeta(task("2026-12-03", "16:00", remind = true), today))
        assertEquals("10/12", Format.taskMeta(task("2026-12-10", rec = "Todo mês, dia 10"), today))
        assertEquals("", Format.taskMeta(task(null), today))
    }

    @Test fun grupos() {
        assertEquals("Amanhã", Format.upcomingGroup(d("2026-12-04"), today))
        assertEquals("Segunda, 7 dez", Format.upcomingGroup(d("2026-12-07"), today))
        assertEquals("Próxima semana", Format.upcomingGroup(d("2026-12-12"), today))
        assertEquals("Dezembro", Format.upcomingGroup(d("2026-12-28"), today))
        assertEquals("Janeiro de 2027", Format.upcomingGroup(d("2027-01-20"), today))
        val ms = LocalDateTime.parse("2026-12-01T10:00").toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals("Esta semana", Format.doneGroup(ms, today, ZoneOffset.UTC))
        assertEquals("concluída ter 01/12", Format.doneMeta(ms, today, ZoneOffset.UTC))
    }

    @Test fun cabecalho() {
        assertEquals("Quinta-feira", Format.headerWeekday(today))
        assertEquals("Sábado", Format.headerWeekday(d("2026-12-05")))
        assertEquals("3 de dezembro", Format.headerDate(today))
    }

    @Test fun livros() {
        val today = LocalDate.parse("2026-12-03")
        assertEquals("★★★★½", Format.stars(4.5))
        assertEquals("★★★", Format.stars(3.0))
        assertEquals("20/11", Format.shortDate("2026-11-20", today))
        assertEquals("01/05/25", Format.shortDate("2025-05-01", today))
        assertEquals("começou 20/11", Format.bookLine(BookView(1, "x", status = "reading", startedDate = "2026-11-20"), today))
        assertEquals("★★★★ · terminou 01/10", Format.bookLine(BookView(1, "x", status = "finished", rating = 4.0, finishedDate = "2026-10-01"), today))
        assertEquals("abandonado em 01/11", Format.bookLine(BookView(1, "x", status = "abandoned", finishedDate = "2026-11-01"), today))
        assertEquals("320 páginas · 2019", Format.bookLine(BookView(1, "x", pages = 320, publishedYear = 2019), today))
        assertEquals("", Format.bookLine(BookView(1, "x"), today))
        assertEquals("NV", Format.initials("O Nome do Vento"))
        assertEquals("SB", Format.initials("Sapiens: breve história"))
        assertEquals("O", Format.initials("O"))
    }
}
