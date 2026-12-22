package app.hodie.widgets

import androidx.glance.action.actionParametersOf
import androidx.glance.appwidget.testing.unit.hasRunCallbackClickAction
import androidx.glance.appwidget.testing.unit.runGlanceAppWidgetUnitTest
import androidx.glance.testing.unit.hasText
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.hodie.data.blocks.BlockGoalDay
import app.hodie.data.blocks.BlocksDay
import app.hodie.data.blocks.DayBlock
import app.hodie.data.habits.HabitBoard
import app.hodie.data.habits.HabitView
import app.hodie.data.tasks.TaskLists
import app.hodie.data.tasks.TaskView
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
        onNode(hasText("capturar tarefa ou link…")).assertExists()
    }

    // ---- Hábitos ----

    private fun habit(id: Long, name: String, done: Boolean = false, hidden: Boolean = false, show: Boolean = true) =
        HabitView(id = id, name = name, hidden = hidden, showToday = show, doneToday = done)
    private val board = HabitBoard(
        "2026-12-06",
        listOf(
            habit(1, "Oração", done = true), habit(2, "Secreto", done = true, hidden = true), habit(3, "Leitura"), habit(4, "Outro dia", show = false),
            habit(5, "Água").copy(kind = "numeric", targetValue = 8.0, todayValue = 3.0),
        ),
        emptyList(),
    )

    @Test fun habitos_ocultos_nao_aparecem_nem_na_contagem() {
        val d = WidgetData.habits(board, "orange")
        assertEquals(listOf("Oração", "Leitura", "Água"), d.habits.map { it.name })
        assertEquals(1, d.done)
        assertEquals(listOf(null, null, "3/8"), d.habits.map { it.count })
    }

    @Test fun widget_habitos_mostra_contagem_e_some_o_titulo_quando_baixo() {
        val d = WidgetData.habits(board, "orange")
        runGlanceAppWidgetUnitTest {
            setContext(ApplicationProvider.getApplicationContext()); setAppWidgetSize(DpSize(300.dp, 150.dp))
            provideComposable { HabitsContent(d) }
            onNode(hasText("1/3")).assertExists()
            onNode(hasText("Leitura")).assertExists()
            onNode(hasText("Secreto")).assertDoesNotExist()
        }
        runGlanceAppWidgetUnitTest {
            setContext(ApplicationProvider.getApplicationContext()); setAppWidgetSize(DpSize(300.dp, 60.dp))
            provideComposable { HabitsContent(d) }
            onNode(hasText("HÁBITOS")).assertDoesNotExist()
            onNode(hasText("Oração")).assertExists()
        }
    }

    /** O toque leva o id e o estado certos para a ação (o efeito dela está em WidgetActionsTest). */
    @Test fun toque_no_habito_marca_e_no_marcado_desmarca() = runGlanceAppWidgetUnitTest {
        setContext(ApplicationProvider.getApplicationContext()); setAppWidgetSize(DpSize(300.dp, 150.dp))
        provideComposable { HabitsContent(WidgetData.habits(board, "orange")) }
        fun tap(id: Long, done: Boolean) = hasRunCallbackClickAction<ToggleHabitAction>(actionParametersOf(ToggleHabitAction.HABIT to id, ToggleHabitAction.DONE to done))
        onNode(tap(3, true)).assertExists()
        onNode(tap(1, false)).assertExists()
        onNode(tap(5, true)).assertDoesNotExist() // numérico abre o app
    }

    // ---- Bloco agora ----

    private fun configured(vararg b: DayBlock) = day(*b).copy(configured = true)

    @Test fun bloco_agora_com_metas_tarefas_e_passos() {
        val foco = block("Foco", "09:00", "12:00", "now").copy(
            goals = listOf(BlockGoalDay(1, "Vídeos", 2, 1)), taskIds = listOf(3, 1), steps = listOf(t(9, null)),
        )
        val l = lists(listOf(t(1, "2026-12-05")), listOf(t(3, "2026-12-06", done = true)))
        // A rotina que corre junto não esconde o trabalho.
        val d = WidgetData.block(configured(block("Casa", "08:00", "20:00", "now").copy(kind = "routine"), foco), l, "orange", today, ::at)
        assertEquals("Foco", d.title)
        assertEquals(at("12:00"), d.endsAt)
        assertEquals(listOf(1L, 9L, 3L), d.tasks.map { it.id }) // a feita vai para o fim
        assertEquals(WidgetGoal(1, "Vídeos", 1, 2), d.goals.single())
        runGlanceAppWidgetUnitTest {
            setContext(ApplicationProvider.getApplicationContext())
            provideComposable { BlockContent(d) }
            onNode(hasText("AGORA · ATÉ 12:00")).assertExists()
            onNode(hasText("Vídeos")).assertExists()
            onNode(hasText("[+1]")).assertExists()
            onNode(hasText("T9")).assertExists()
        }
    }

    @Test fun proximo_bloco_nao_soma_meta_e_planejar_some_depois_de_planejado() {
        val none = lists(emptyList(), emptyList())
        val next = WidgetData.block(configured(block("Foco", "14:00", "16:00", "next").copy(goals = listOf(BlockGoalDay(1, "Vídeos", 2, 0)))), none, "orange", today, ::at)
        assertNull(next.endsAt)
        runGlanceAppWidgetUnitTest {
            setContext(ApplicationProvider.getApplicationContext())
            provideComposable { BlockContent(next) }
            onNode(hasText("ÀS 14:00")).assertExists()
            onNode(hasText("[+1]")).assertDoesNotExist()
        }
        val plan = configured(block("Planejar", "07:00", "07:30", "now").copy(kind = "plan"))
        assertEquals(true, WidgetData.block(plan, none, "orange", today, ::at).plan)
        assertEquals(false, WidgetData.block(plan.copy(plannedAt = 1), none, "orange", today, ::at).plan)
        // Bloco até "24:00": sem cronômetro, mas não quebra.
        assertEquals("Foco", WidgetData.block(configured(block("Foco", "22:00", "24:00", "now")), none, "orange", today, ::at).title)
        assertNull(WidgetData.block(configured(), none, "orange", today, ::at).title)
        assertEquals(true, WidgetData.block(null, none, "orange", today, ::at).setup)
    }
}
