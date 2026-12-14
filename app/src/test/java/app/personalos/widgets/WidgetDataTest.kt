package app.personalos.widgets

import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import app.personalos.data.blocks.BlocksDay
import app.personalos.data.blocks.DayBlock
import app.personalos.data.tasks.TaskLists
import app.personalos.data.tasks.TaskView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class WidgetDataTest {
    private val today = LocalDate.parse("2026-12-06")
    private fun t(id: Long, due: String?, time: String? = null, done: Boolean = false) =
        TaskView(id = id, title = "T$id", dueDate = due, dueTime = time, completedAt = if (done) 1 else null, overdue = due != null && due < "2026-12-06" && !done)
    private fun block(title: String, start: String, end: String, state: String) =
        DayBlock(eventId = 0, title = title, color = "#fff", start = start, end = end, state = state, minutes = 60, key = title.lowercase(), kind = "work")
    private fun lists(overdue: List<TaskView>, today: List<TaskView>) =
        TaskLists("2026-12-06", overdue, today, emptyList(), emptyList(), emptyList())
    private fun day(vararg b: DayBlock) = BlocksDay("2026-12-06", blocks = b.toList())
    private fun at(hm: String) = today.atTime(LocalTime.parse(hm)).toInstant(ZoneOffset.UTC).toEpochMilli()

    @Test fun atrasadas_depois_abertas_depois_concluidas() {
        val d = WidgetData.today(
            lists(listOf(t(1, "2026-12-05")), listOf(t(2, "2026-12-06", "10:00"), t(3, "2026-12-06", done = true), t(4, "2026-12-06"))),
            null, "emerald", today,
        )
        assertEquals(listOf(1L, 2L, 4L, 3L), d.tasks.map { it.id })
        assertEquals("ontem", d.tasks[0].meta)
        assertEquals("10:00", d.tasks[1].meta)
        assertEquals(listOf(false, false, false, true), d.tasks.map { it.done })
        assertEquals(3, d.open)
        assertEquals(1, d.late)
        assertEquals("domingo, 6 de dezembro", d.date)
        assertEquals("emerald", d.accent)
    }

    @Test fun bloco_de_agora_ou_o_proximo() {
        val now = WidgetData.today(lists(emptyList(), emptyList()), day(block("A", "08:00", "09:00", "past"), block("Foco", "09:00", "12:00", "now")), "orange", today)
        assertEquals(WidgetBlock("Foco", true, "09:00", "12:00"), now.block)
        val next = WidgetData.today(lists(emptyList(), emptyList()), day(block("A", "08:00", "09:00", "past"), block("Estudo", "20:00", "21:00", "next")), "orange", today)
        assertEquals(WidgetBlock("Estudo", false, "20:00", "21:00"), next.block)
        assertNull(WidgetData.today(lists(emptyList(), emptyList()), day(block("A", "08:00", "09:00", "past")), "orange", today).block)
        assertNull(WidgetData.today(lists(emptyList(), emptyList()), null, "orange", today).block)
    }

    @Test fun redesenha_na_proxima_troca_de_bloco_ou_a_meia_noite() {
        val midnight = today.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
        val d = day(block("A", "08:00", "09:00", "past"), block("Foco", "09:00", "12:00", "now"), block("B", "14:00", "15:00", "later"))
        assertEquals(at("12:00"), WidgetData.nextRefresh(d, at("10:30"), midnight, ::at))
        assertEquals(at("14:00"), WidgetData.nextRefresh(d, at("12:00"), midnight, ::at))
        assertEquals(midnight, WidgetData.nextRefresh(d, at("15:30"), midnight, ::at))
        assertEquals(midnight, WidgetData.nextRefresh(null, at("10:00"), midnight, ::at))
        // Horário que não converte (ex.: "24:00") é ignorado.
        assertEquals(midnight, WidgetData.nextRefresh(day(block("X", "23:00", "24:00", "now")), at("23:30"), midnight, ::at))
    }

    @Test fun widget_hoje_mostra_bloco_tarefas_e_contagem() = runGlanceAppWidgetUnitTest {
        setContext(ApplicationProvider.getApplicationContext())
        val d = WidgetData.today(
            lists(listOf(t(1, "2026-12-05")), listOf(t(2, "2026-12-06", "10:00"))),
            day(block("Foco", "09:00", "12:00", "now")), "orange", today,
        )
        provideComposable { TodayContent(d) }
        onNode(hasText("domingo, 6 de dezembro")).assertExists()
        onNode(hasText("AGORA · FOCO · ATÉ 12:00")).assertExists()
        onNode(hasText("T1")).assertExists()
        onNode(hasText("T2")).assertExists()
        onNode(hasText("2 · 1 atr.")).assertExists()
    }

    @Test fun widget_hoje_vazio() = runGlanceAppWidgetUnitTest {
        setContext(ApplicationProvider.getApplicationContext())
        provideComposable { TodayContent(WidgetData.today(lists(emptyList(), emptyList()), null, "orange", today)) }
        onNode(hasText("nada para hoje.")).assertExists()
    }

    @Test fun widget_captura() = runGlanceAppWidgetUnitTest {
        setContext(ApplicationProvider.getApplicationContext())
        provideComposable { CaptureContent("pink") }
        onNode(hasText("capturar tarefa, link, l: livro, h: hábito")).assertExists()
    }
}
