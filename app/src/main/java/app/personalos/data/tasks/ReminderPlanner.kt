package app.personalos.data.tasks

import app.personalos.data.db.Habit
import app.personalos.data.db.Task
import app.personalos.data.habits.HabitMath
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Quando cada tarefa com "avisar no dia" toca: no due_time, ou no horário padrão
 * (settings.reminder_time, 09:00) se a tarefa só tem data.
 * Um único alarme do sistema fica armado para o próximo aviso; ao tocar, avisa tudo
 * o que venceu desde a última checagem (inclusive o que passou com o celular desligado).
 */
object ReminderPlanner {
    val DEFAULT_TIME: LocalTime = LocalTime.of(9, 0)

    fun fireAt(task: Task, defaultTime: LocalTime, zone: ZoneId): Long? {
        if (!task.remind || task.completedAt != null) return null
        val date = task.dueDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val time = task.dueTime?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: defaultTime
        return date.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    /** Tarefas cujo aviso cai em (after, upTo]. */
    fun due(tasks: List<Task>, defaultTime: LocalTime, zone: ZoneId, after: Long, upTo: Long): List<Task> =
        tasks.filter { t -> fireAt(t, defaultTime, zone)?.let { it in (after + 1)..upTo } == true }

    fun nextAfter(tasks: List<Task>, defaultTime: LocalTime, zone: ZoneId, after: Long): Long? =
        tasks.mapNotNull { fireAt(it, defaultTime, zone) }.filter { it > after }.minOrNull()

    // ---------- hábitos: lembrete diário no horário do hábito, nos dias em que ele é cobrado ----------

    fun habitFireAt(h: Habit, date: LocalDate, zone: ZoneId): Long? {
        if (h.archivedAt != null || !HabitMath.scheduled(h, date)) return null
        val time = h.reminderTime?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: return null
        return date.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    /** O lembrete de hoje caiu em (after, upTo]? Dias anteriores não avisam: o dia já passou. */
    fun habitDue(h: Habit, zone: ZoneId, after: Long, upTo: Long): Boolean {
        val today = Instant.ofEpochMilli(upTo).atZone(zone).toLocalDate()
        return habitFireAt(h, today, zone)?.let { it in (after + 1)..upTo } == true
    }

    fun habitNextAfter(habits: List<Habit>, zone: ZoneId, after: Long): Long? {
        val start = Instant.ofEpochMilli(after).atZone(zone).toLocalDate()
        return habits.mapNotNull { h ->
            (0L..7L).firstNotNullOfOrNull { i -> habitFireAt(h, start.plusDays(i), zone)?.takeIf { it > after } }
        }.minOrNull()
    }

    fun parseTime(value: String?): LocalTime =
        value?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: DEFAULT_TIME
}
