package app.personalos.data.tasks

import app.personalos.data.tasks.Recurrence.Freq
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate

class RecurrenceTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun next(rule: String, from: String) = Recurrence.parse(rule)!!.next(d(from))

    @Test fun diaria_e_intervalo() {
        assertEquals(d("2026-12-04"), next("FREQ=DAILY", "2026-12-03"))
        assertEquals(d("2026-12-06"), next("FREQ=DAILY;INTERVAL=3", "2026-12-03"))
    }

    @Test fun mensal_no_dia_fixo_nao_escorrega() {
        // Conta do dia 31: fevereiro vira 28, março volta para 31.
        assertEquals(d("2027-02-28"), next("FREQ=MONTHLY;BYMONTHDAY=31", "2027-01-31"))
        assertEquals(d("2027-03-31"), next("FREQ=MONTHLY;BYMONTHDAY=31", "2027-02-28"))
        assertEquals(d("2027-01-10"), next("RRULE:FREQ=MONTHLY;BYMONTHDAY=10", "2026-12-10"))
    }

    @Test fun semanal_com_dias() {
        val r = "FREQ=WEEKLY;BYDAY=MO,WE,FR"
        assertEquals(d("2026-12-04"), next(r, "2026-12-03")) // qui → sex
        assertEquals(d("2026-12-07"), next(r, "2026-12-04")) // sex → seg
        assertEquals(d("2026-12-14"), next("FREQ=WEEKLY;INTERVAL=2;BYDAY=MO", "2026-11-30"))
        assertEquals(d("2026-12-10"), next("FREQ=WEEKLY", "2026-12-03"))
    }

    @Test fun anual_em_29_de_fevereiro() {
        assertEquals(d("2029-02-28"), next("FREQ=YEARLY", "2028-02-29"))
    }

    @Test fun formata_e_rotula() {
        val r = Recurrence(Freq.WEEKLY, byDay = setOf(FRIDAY, MONDAY, WEDNESDAY))
        assertEquals("FREQ=WEEKLY;BYDAY=MO,WE,FR", r.format())
        assertEquals(r, Recurrence.parse(r.format()))
        assertEquals("Toda semana (seg, qua, sex)", r.label())
        assertEquals("Todo mês, dia 10", Recurrence.parse("FREQ=MONTHLY;BYMONTHDAY=10")!!.label())
    }

    @Test fun regra_fora_do_subconjunto_fica_sem_repetir() {
        assertNull(Recurrence.parse("FREQ=MONTHLY;BYDAY=1MO"))
        assertNull(Recurrence.parse("FREQ=DAILY;COUNT=5"))
        assertNull(Recurrence.parse("FREQ=HOURLY"))
        assertNull(Recurrence.parse(""))
    }
}
