package app.personalos.widgets

import app.personalos.data.blocks.BlocksDay
import app.personalos.data.tasks.TaskLists
import app.personalos.ui.Format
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
