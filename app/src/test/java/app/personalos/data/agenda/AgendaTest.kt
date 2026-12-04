package app.personalos.data.agenda

import app.personalos.data.tasks.TestDb
import app.personalos.data.tasks.io
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class AgendaBuilderTest {
    // São Paulo (UTC−3) para pegar o caso do dia inteiro em UTC.
    private val zone = ZoneId.of("America/Sao_Paulo")
    private val day = LocalDate.parse("2026-12-04")
    private val cal = mapOf(1L to CalendarInfo(1, "Pessoal", "eu@x", "#FF0000", false), 2L to CalendarInfo(2, "Feriados", "eu@x", "#00FF00", false))
    private fun at(s: String) = LocalDateTime.parse("2026-12-04T$s").atZone(zone).toInstant().toEpochMilli()
    private fun utcDay(s: String) = LocalDate.parse(s).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    private fun ev(id: Long, b: Long, e: Long, title: String = "E$id", cal: Long = 1, allDay: Boolean = false, declined: Boolean = false) =
        RawEvent(id, cal, title, null, b, e, allDay, null, declined)
    private fun build(raw: List<RawEvent>, now: String = "10:30", cals: Map<Long, CalendarInfo> = cal) =
        AgendaBuilder.build(day, raw, cals, Instant.ofEpochMilli(at(now)), zone)

    @Test fun ordena_e_marca_passado_agora_proximo() {
        val d = build(listOf(ev(3, at("14:00"), at("15:00")), ev(1, at("08:00"), at("09:00")), ev(2, at("10:00"), at("11:00")), ev(4, at("16:00"), at("17:00"))))
        assertEquals(listOf(1L, 2L, 3L, 4L), d.events.map { it.id })
        assertEquals(listOf("past", "now", "next", "later"), d.events.map { it.state })
        assertEquals("10:00", d.events[1].start); assertEquals("11:00", d.events[1].end); assertEquals(60, d.events[1].minutes)
    }

    @Test fun dia_inteiro_usa_a_data_em_utc() {
        // Dia 4 em UTC = 21h do dia 3 em São Paulo; mesmo assim é do dia 4.
        val d = build(listOf(ev(1, utcDay("2026-12-04"), utcDay("2026-12-05"), "Aniversário", allDay = true),
            ev(2, utcDay("2026-12-03"), utcDay("2026-12-04"), "Ontem", allDay = true),
            ev(3, utcDay("2026-12-03"), utcDay("2026-12-06"), "Viagem", allDay = true)))
        assertEquals(listOf("Aniversário", "Viagem"), d.allDay.map { it.title })
        assertTrue(d.events.isEmpty())
    }

    @Test fun recusado_e_calendario_oculto_ficam_de_fora() {
        val hidden = cal + (2L to cal[2]!!.copy(hidden = true))
        val d = build(listOf(ev(1, at("09:00"), at("10:00"), declined = true), ev(2, at("09:00"), at("10:00"), cal = 2), ev(3, at("12:00"), at("13:00"))), cals = hidden)
        assertEquals(listOf(3L), d.events.map { it.id })
    }

    @Test fun evento_que_atravessa_a_meia_noite_e_sem_titulo() {
        val d = build(listOf(ev(1, at("23:00"), at("23:00") + 2 * 3_600_000, title = " "), ev(2, at("00:00") - 3_600_000, at("01:00"))))
        assertEquals("00:00", d.events[0].start); assertEquals("01:00", d.events[0].end)
        assertEquals("24:00", d.events[1].end); assertEquals("(sem título)", d.events[1].title)
        assertEquals("#FF0000", d.events[1].color)
    }

    @Test fun outro_dia_nao_tem_agora() {
        val d = AgendaBuilder.build(day.plusDays(1), listOf(ev(1, at("10:00") + 86_400_000, at("11:00") + 86_400_000)), cal, Instant.ofEpochMilli(at("10:30")), zone)
        assertEquals(listOf("later"), d.events.map { it.state })
    }
}

@RunWith(RobolectricTestRunner::class)
class AgendaRepositoryTest {
    private val t = TestDb()
    @After fun close() = t.close()

    private class Fake(var allowed: Boolean = true) : AgendaSource {
        val begin = Instant.parse("2026-12-03T13:00:00Z").toEpochMilli()
        override fun hasPermission() = allowed
        override fun calendars() = listOf(Triple(1L, "Pessoal" to "eu@x", 0xFF112233.toInt()), Triple(2L, "Feriados" to "eu@x", 0xFF445566.toInt()))
        override fun events(from: Long, to: Long) = listOf(
            RawEvent(1, 1, "Daily", null, begin, begin + 900_000, false, null),
            RawEvent(2, 2, "Feriado", null, begin, begin + 900_000, false, null),
        )
        override fun changes(): Flow<Unit> = emptyFlow()
    }

    @Test fun sem_permissao_avisa() {
        val r = AgendaRepository(t.db, Fake(allowed = false), zone = { t.zone }, clock = { Instant.ofEpochMilli(t.now) })
        val d = r.day()
        assertFalse(d.permission)
        assertTrue(r.calendars().isEmpty())
    }

    @Test fun esconde_calendario_e_lembra() = io {
        val r = AgendaRepository(t.db, Fake(), zone = { t.zone }, clock = { Instant.ofEpochMilli(t.now) })
        r.load()
        assertEquals(listOf("Daily", "Feriado"), r.day().events.map { it.title })
        assertEquals("#112233", r.calendars().first { it.id == 1L }.color)
        r.setHidden(setOf(2L))
        assertEquals(listOf("Daily"), r.day().events.map { it.title })
        val again = AgendaRepository(t.db, Fake(), zone = { t.zone }, clock = { Instant.ofEpochMilli(t.now) })
        again.load()
        assertTrue(again.calendars().first { it.id == 2L }.hidden)
        assertEquals("next", again.day().events.single().state)
    }
}
