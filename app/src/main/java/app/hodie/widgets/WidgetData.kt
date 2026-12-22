package app.hodie.widgets

import app.hodie.data.blocks.BlocksDay
import app.hodie.data.db.BlockRule
import app.hodie.data.db.Habit
import app.hodie.data.db.HabitCheck
import app.hodie.data.habits.HabitBoard
import app.hodie.data.habits.HabitMath
import app.hodie.data.tasks.TaskLists
import app.hodie.ui.Format
import java.time.LocalDate

/** Uma linha do widget Hoje. [meta]: a hora, o dia de uma atrasada ("ontem", "qui 03/12") ou null. */
data class WidgetTask(
    val id: Long,
    val title: String,
    val done: Boolean,
    val overdue: Boolean,
    val meta: String?,
)

/** O bloco de agora (ou o próximo, se nenhum está correndo). */
data class WidgetBlock(val title: String, val now: Boolean, val start: String, val end: String)

data class TodayWidgetData(
    val date: String,
    val open: Int,
    val late: Int,
    val block: WidgetBlock?,
    val tasks: List<WidgetTask>,
    val accent: String,
)

/** Um hábito de hoje. [count]: "3/8" num numérico (o toque abre o app no valor); null num de marcar. */
data class WidgetHabit(val id: Long, val name: String, val done: Boolean, val skipped: Boolean, val count: String?)

data class HabitsWidgetData(val habits: List<WidgetHabit>, val accent: String) {
    val done get() = habits.count { it.done }
}

data class WidgetGoal(val id: Long, val name: String, val count: Int, val target: Int)

/** Widget Bloco agora. [title] null = nada mais hoje; [endsAt] em ms, para o cronômetro. */
data class BlockWidgetData(
    val accent: String,
    /** Falta permissão da agenda ou nenhum evento foi configurado como bloco. */
    val setup: Boolean = false,
    val title: String? = null,
    val now: Boolean = false,
    val start: String = "",
    val end: String = "",
    val endsAt: Long? = null,
    /** Bloco de planejar com o dia ainda por planejar. */
    val plan: Boolean = false,
    val goals: List<WidgetGoal> = emptyList(),
    val tasks: List<WidgetTask> = emptyList(),
)

object WidgetData {
    /** Linhas demais não cabem nem em widget grande; o resto está no app. */
    const val MAX_TASKS = 40

    /**
     * Atrasadas, depois as de hoje em aberto, depois as concluídas hoje (riscadas, para desfazer o toque).
     * Só tarefas e passos: hábitos ficam de fora (os ocultos nunca podem aparecer na tela inicial).
     */
    fun today(lists: TaskLists, day: BlocksDay?, accent: String, today: LocalDate): TodayWidgetData {
        val overdue = lists.overdue.map {
            WidgetTask(it.id, it.title, false, true, it.dueDate?.let { d -> Format.day(LocalDate.parse(d), today) })
        }
        val open = lists.today.filter { it.completedAt == null }.map { WidgetTask(it.id, it.title, false, false, it.dueTime) }
        val done = lists.today.filter { it.completedAt != null }.map { WidgetTask(it.id, it.title, true, false, null) }
        return TodayWidgetData(
            date = Format.longDate(today),
            open = overdue.size + open.size,
            late = overdue.size,
            block = block(day),
            tasks = (overdue + open + done).take(MAX_TASKS),
            accent = accent,
        )
    }

    /**
     * Os hábitos de hoje. Os ocultos não entram nem na contagem: a tela inicial fica à vista de outros,
     * e um total maior que a lista já diria que existe um.
     */
    fun habits(board: HabitBoard, accent: String) = HabitsWidgetData(
        board.habits.filter { it.showToday && !it.hidden }.map { h ->
            WidgetHabit(
                h.id, h.name, h.doneToday, h.todayStatus == HabitCheck.STATUS_SKIP,
                if (h.kind == Habit.KIND_NUMERIC) HabitMath.num(h.todayValue ?: 0.0) + "/" + HabitMath.num(h.targetValue ?: 0.0) else null,
            )
        },
        accent,
    )

    /**
     * O bloco de agora (um de trabalho ou estudo passa na frente da rotina) ou o próximo, com as metas,
     * as tarefas dele e, no estudo, os próximos passos. [at] converte "HH:mm" de hoje em ms.
     */
    fun block(day: BlocksDay?, lists: TaskLists, accent: String, today: LocalDate, at: (String) -> Long): BlockWidgetData {
        if (day == null || !day.permission || !day.configured) return BlockWidgetData(accent, setup = true)
        val running = day.blocks.filter { it.state == "now" }
        val b = running.firstOrNull { it.kind != BlockRule.KIND_ROUTINE } ?: running.firstOrNull()
            ?: day.blocks.firstOrNull { it.state == "next" } ?: return BlockWidgetData(accent)
        val byId = (lists.overdue + lists.today).associateBy { it.id }
        val mine = (b.taskIds.mapNotNull(byId::get) + b.steps).sortedBy { it.completedAt != null }
        return BlockWidgetData(
            accent = accent, title = b.title, now = b.state == "now", start = b.start, end = b.end,
            endsAt = if (b.state == "now") runCatching { at(b.end) }.getOrNull() else null,
            plan = b.kind == BlockRule.KIND_PLAN && day.plannedAt == null,
            goals = b.goals.map { WidgetGoal(it.id, it.name, it.count, it.target) },
            tasks = mine.take(MAX_TASKS).map { t ->
                WidgetTask(
                    t.id, t.title, t.completedAt != null, t.overdue,
                    if (t.overdue) t.dueDate?.let { d -> Format.day(LocalDate.parse(d), today) } else t.dueTime,
                )
            },
        )
    }

    private fun block(day: BlocksDay?): WidgetBlock? {
        val bs = day?.blocks.orEmpty()
        val b = bs.firstOrNull { it.state == "now" } ?: bs.firstOrNull { it.state == "next" } ?: return null
        return WidgetBlock(b.title, b.state == "now", b.start, b.end)
    }

    /**
     * Quando redesenhar sozinho: no próximo início ou fim de bloco de hoje, ou na virada do dia.
     * [at] converte "HH:mm" de hoje em ms; horários que não convertem são ignorados.
     */
    fun nextRefresh(day: BlocksDay?, now: Long, midnight: Long, at: (String) -> Long): Long =
        day?.blocks.orEmpty()
            .flatMap { listOf(it.start, it.end) }
            .mapNotNull { runCatching { at(it) }.getOrNull() }
            .filter { it in (now + 1)..<midnight }
            .minOrNull() ?: midnight
}
