package app.personalos.data.habits

import app.personalos.data.db.Habit
import app.personalos.data.db.HabitCheck
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TestDb
import app.personalos.data.tasks.io
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Hoje é quinta, 03/12/2026 (TestDb). */
@RunWith(RobolectricTestRunner::class)
class HabitRepositoryTest {
    private val t = TestDb()
    private val repo = t.habits

    @After fun close() = t.close()

    private fun new(input: HabitInput) = io { repo.create(input) }.id
    private fun done(id: Long, vararg days: String) = days.forEach { io { repo.mark(id, it, HabitCheck.STATUS_DONE) } }
    private fun view(id: Long) = io { repo.get(id) }!!

    @Test fun sequencia_diaria_com_pulo_e_hoje_aberto() {
        val id = new(HabitInput("Ler"))
        done(id, "2026-11-28", "2026-11-29", "2026-12-01", "2026-12-02")
        io { repo.mark(id, "2026-11-30", HabitCheck.STATUS_SKIP) }
        assertEquals(4, view(id).streak)
        assertEquals("sequência de 4 dias", view(id).todayMeta)
        done(id, "2026-12-03")
        assertEquals("feito · sequência de 5 dias", view(id).todayMeta)
        // Um buraco antes quebra a melhor sequência em duas.
        done(id, "2026-11-25")
        assertEquals(5, view(id).bestStreak)
        assertEquals(7, view(id).days.size)
        assertEquals("2026-12-03", view(id).days.last().date)
    }

    @Test fun semanal_some_de_hoje_quando_bate_a_meta() {
        val id = new(HabitInput("Alongar", freqNum = 3, freqDen = 7))
        assertEquals("3 vezes por semana", view(id).freqLabel)
        done(id, "2026-11-23", "2026-11-25", "2026-11-27") // semana passada: bateu
        done(id, "2026-11-30", "2026-12-02")
        var v = view(id)
        assertEquals("2 de 3 na semana", v.todayMeta)
        assertTrue(v.showToday)
        assertEquals(1, v.streak) // a semana atual ainda está aberta
        done(id, "2026-12-03")
        v = view(id)
        assertTrue(v.showToday) // feito hoje: continua na lista, marcado
        assertEquals(2, v.streak)
        assertEquals("2 semanas", "${v.streak} ${HabitMath.streakUnit(io { t.db.habits().get(id) }!!, v.streak)}")
    }

    @Test fun dias_certos() {
        val id = new(HabitInput("Academia", weekdays = 1 or 4 or 16)) // seg, qua, sex
        assertEquals("seg, qua, sex", view(id).freqLabel)
        assertFalse(view(id).showToday) // quinta
        done(id, "2026-11-27", "2026-11-30", "2026-12-02")
        assertEquals(3, view(id).streak) // terça e quinta não contam
        assertFalse(view(id).days.first { it.date == "2026-12-01" }.scheduled)
    }

    @Test fun numerico() {
        val id = new(HabitInput("Água", kind = Habit.KIND_NUMERIC, targetValue = 8.0, targetUnit = "copos"))
        assertEquals("pelo menos 8 copos", view(id).goalLabel)
        repeat(3) { io { repo.cycle(id, "2026-12-03") } }
        assertEquals("3 de 8 copos", view(id).todayMeta)
        io { repo.add(id, "2026-12-03", 5.0) }
        assertEquals("8 de 8 copos · meta batida", view(id).todayMeta)
        assertTrue(view(id).doneToday)
        io { repo.add(id, "2026-12-03", -20.0) }
        assertNull(view(id).todayValue)
        try { io { repo.create(HabitInput("x", kind = Habit.KIND_NUMERIC)) }; fail() } catch (_: BadInput) {}
    }

    @Test fun ciclo_do_quadrado_e_dia_futuro() {
        val id = new(HabitInput("Meditar"))
        io { repo.cycle(id, "2026-12-02") }
        assertEquals("done", view(id).days[5].status)
        io { repo.cycle(id, "2026-12-02") }
        assertEquals("skip", view(id).days[5].status)
        io { repo.cycle(id, "2026-12-02") }
        assertNull(view(id).days[5].status)
        try { io { repo.cycle(id, "2026-12-04") }; fail() } catch (_: BadInput) {}
    }

    @Test fun detalhe_estilo_loop() {
        val id = new(HabitInput("Ler"))
        done(id, "2026-11-01", "2026-11-02", "2026-11-20", "2026-11-21", "2026-11-22", "2026-12-01", "2026-12-02")
        val d = io { repo.detail(id) }!!
        assertEquals(7, d.total)
        assertTrue(d.score in 1..99)
        assertNull(d.scoreYear) // o hábito tem menos de um ano
        assertEquals(12, d.scoreWeeks.size)
        assertEquals(12, d.countMonths.size)
        assertEquals(5, d.countMonths.last { it.label == "nov." }.value)
        assertEquals(2, d.countMonths.last().value) // dezembro
        assertEquals("2026", d.countMonths.first().year)
        assertEquals(listOf(ChartPoint("2026", 7)), d.countYears)
        // Calendário começa numa segunda e termina hoje.
        assertEquals("2026-10-26", d.calendar.first().date)
        assertEquals("2026-12-03", d.calendar.last().date)
        // Sequências: 3 (20–22/11), 2 (01–02/11), 2 (01–02/12); da mais recente para a mais antiga.
        assertEquals(listOf(2, 3, 2), d.streaks.map { it.length })
        assertEquals(StreakRun("2026-11-20", "2026-11-22", 3), d.streaks[1])
        // Frequência: 01/11 e 22/11 foram domingo, 02/11 segunda.
        val nov = d.frequency.first { it.label == "nov." }
        assertEquals(2, nov.counts[6]); assertEquals(1, nov.counts[0])
    }

    @Test fun estabilidade_sobe_e_cai() {
        val id = new(HabitInput("Meditar"))
        for (i in 1..30) done(id, java.time.LocalDate.of(2026, 11, 1).plusDays(i.toLong()).toString())
        val alto = io { repo.detail(id) }!!.score
        assertTrue("30 dias seguidos: $alto", alto in 50..99)
        // Pular não derruba.
        io { repo.mark(id, "2026-12-01", "skip") }
        assertTrue(io { repo.detail(id) }!!.score >= alto - 1)
    }

    @Test fun arquivar() {
        val id = new(HabitInput("Velho"))
        io { repo.setArchived(id, true) }
        val b = io { repo.board() }
        assertEquals(0, b.habits.size)
        assertEquals(1, b.archived.size)
        assertFalse(b.archived[0].showToday)
        io { repo.setArchived(id, false) }
        assertEquals(1, io { repo.board() }.habits.size)
    }

    @Test fun validacao() {
        val v = io { repo.create(HabitInput("  Todo dia  ", weekdays = 127, reminderTime = "7:30", color = "#8ab4ff")) }
        assertEquals("Todo dia", v.name)
        assertNull(v.weekdays)
        assertEquals("07:30", v.reminderTime)
        assertEquals("#8AB4FF", v.color)
        for (bad in listOf(HabitInput(""), HabitInput("x", freqNum = 8, freqDen = 7), HabitInput("x", weekdays = 0), HabitInput("x", color = "azul"))) {
            try { io { repo.create(bad) }; fail(bad.toString()) } catch (_: BadInput) {}
        }
    }
}
