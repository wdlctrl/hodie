package app.personalos.data.tasks

import app.personalos.data.db.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

class ReminderPlannerTest {
    private val zone = ZoneOffset.UTC
    private val nine = LocalTime.of(9, 0)
    private fun at(s: String) = LocalDateTime.parse(s).toInstant(zone).toEpochMilli()
    private fun task(id: Long, date: String?, time: String? = null, remind: Boolean = true, done: Long? = null) =
        Task(id = id, title = "t$id", dueDate = date, dueTime = time, remind = remind, completedAt = done, createdAt = 0, updatedAt = 0)

    @Test fun hora_da_tarefa_ou_padrao() {
        assertEquals(at("2026-12-10T09:00"), ReminderPlanner.fireAt(task(1, "2026-12-10"), nine, zone))
        assertEquals(at("2026-12-10T16:30"), ReminderPlanner.fireAt(task(1, "2026-12-10", "16:30"), nine, zone))
        assertNull(ReminderPlanner.fireAt(task(1, "2026-12-10", remind = false), nine, zone))
        assertNull(ReminderPlanner.fireAt(task(1, null), nine, zone))
        assertNull(ReminderPlanner.fireAt(task(1, "2026-12-10", done = 1), nine, zone))
    }

    @Test fun avisa_o_que_venceu_desde_a_ultima_checagem() {
        val tasks = listOf(task(1, "2026-12-03"), task(2, "2026-12-03", "14:00"), task(3, "2026-12-10"))
        // Celular desligado das 08:00 às 15:00: avisa as duas de hoje.
        val due = ReminderPlanner.due(tasks, nine, zone, at("2026-12-03T08:00"), at("2026-12-03T15:00"))
        assertEquals(listOf(1L, 2L), due.map { it.id })
        assertEquals(at("2026-12-10T09:00"), ReminderPlanner.nextAfter(tasks, nine, zone, at("2026-12-03T15:00")))
        // O limite de baixo é exclusivo: não repete o aviso das 14:00.
        assertEquals(emptyList<Task>(), ReminderPlanner.due(tasks, nine, zone, at("2026-12-03T14:00"), at("2026-12-03T15:00")))
    }

    @Test fun horario_padrao_configuravel() {
        assertEquals(LocalTime.of(7, 30), ReminderPlanner.parseTime("07:30"))
        assertEquals(nine, ReminderPlanner.parseTime("lixo"))
        assertEquals(nine, ReminderPlanner.parseTime(null))
    }
}
