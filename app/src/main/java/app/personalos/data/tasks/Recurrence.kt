package app.personalos.data.tasks

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/**
 * Subconjunto de RRULE usado por tasks.recurrence:
 * FREQ=DAILY|WEEKLY|MONTHLY|YEARLY, INTERVAL=n, BYDAY=MO,WE (semanal), BYMONTHDAY=d (mensal).
 * A próxima ocorrência conta a partir da data de vencimento, não do dia em que foi concluída:
 * a conta do dia 10 paga com atraso continua vencendo no dia 10.
 */
data class Recurrence(
    val freq: Freq,
    val interval: Int = 1,
    val byDay: Set<DayOfWeek> = emptySet(),
    val byMonthDay: Int? = null,
) {
    enum class Freq { DAILY, WEEKLY, MONTHLY, YEARLY }

    init {
        require(interval >= 1)
        require(byMonthDay == null || byMonthDay in 1..31)
    }

    fun next(from: LocalDate): LocalDate = when (freq) {
        Freq.DAILY -> from.plusDays(interval.toLong())
        Freq.WEEKLY -> nextWeekly(from)
        Freq.MONTHLY -> {
            val month = from.withDayOfMonth(1).plusMonths(interval.toLong())
            month.withDayOfMonth(minOf(byMonthDay ?: from.dayOfMonth, month.lengthOfMonth()))
        }
        Freq.YEARLY -> from.plusYears(interval.toLong())
    }

    private fun nextWeekly(from: LocalDate): LocalDate {
        if (byDay.isEmpty()) return from.plusWeeks(interval.toLong())
        // Ainda nesta semana (seg–dom)?
        var d = from.plusDays(1)
        while (d.dayOfWeek != DayOfWeek.MONDAY) {
            if (d.dayOfWeek in byDay) return d
            d = d.plusDays(1)
        }
        // Primeiro dia marcado da semana que vale (pula interval-1 semanas).
        val monday = from.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(interval.toLong())
        return monday.plusDays(byDay.minOf { it.value - 1 }.toLong())
    }

    fun format(): String = buildList {
        add("FREQ=$freq")
        if (interval > 1) add("INTERVAL=$interval")
        if (byDay.isNotEmpty()) add("BYDAY=" + byDay.sorted().joinToString(",") { CODES.getValue(it) })
        byMonthDay?.let { add("BYMONTHDAY=$it") }
    }.joinToString(";")

    /** Rótulo curto para a lista e o formulário. */
    fun label(): String = when (freq) {
        Freq.DAILY -> if (interval == 1) "Todo dia" else "A cada $interval dias"
        Freq.WEEKLY -> {
            val base = if (interval == 1) "Toda semana" else "A cada $interval semanas"
            if (byDay.isEmpty()) base else base + " (" + byDay.sorted().joinToString(", ") { SHORT.getValue(it) } + ")"
        }
        Freq.MONTHLY -> {
            val base = if (interval == 1) "Todo mês" else "A cada $interval meses"
            byMonthDay?.let { "$base, dia $it" } ?: base
        }
        Freq.YEARLY -> if (interval == 1) "Todo ano" else "A cada $interval anos"
    }

    companion object {
        private val CODES = mapOf(
            DayOfWeek.MONDAY to "MO", DayOfWeek.TUESDAY to "TU", DayOfWeek.WEDNESDAY to "WE",
            DayOfWeek.THURSDAY to "TH", DayOfWeek.FRIDAY to "FR", DayOfWeek.SATURDAY to "SA",
            DayOfWeek.SUNDAY to "SU",
        )
        private val SHORT = mapOf(
            DayOfWeek.MONDAY to "seg", DayOfWeek.TUESDAY to "ter", DayOfWeek.WEDNESDAY to "qua",
            DayOfWeek.THURSDAY to "qui", DayOfWeek.FRIDAY to "sex", DayOfWeek.SATURDAY to "sáb",
            DayOfWeek.SUNDAY to "dom",
        )
        private val BY_CODE = CODES.entries.associate { (k, v) -> v to k }

        /** Null quando a regra usa algo fora do subconjunto: a tarefa fica sem repetir. */
        fun parse(rule: String?): Recurrence? {
            if (rule.isNullOrBlank()) return null
            val parts = rule.trim().removePrefix("RRULE:").split(';').filter { it.isNotBlank() }.associate {
                val (k, v) = it.split('=', limit = 2).let { p -> p[0].uppercase() to p.getOrElse(1) { "" } }
                k to v
            }
            return runCatching {
                val freq = Freq.valueOf(parts.getValue("FREQ").uppercase())
                if ((parts.keys - setOf("FREQ", "INTERVAL", "BYDAY", "BYMONTHDAY", "WKST")).isNotEmpty()) return null
                Recurrence(
                    freq = freq,
                    interval = parts["INTERVAL"]?.toInt() ?: 1,
                    byDay = parts["BYDAY"]?.split(',')?.map { BY_CODE.getValue(it.trim().uppercase()) }?.toSet().orEmpty()
                        .also { if (it.isNotEmpty() && freq != Freq.WEEKLY) return null },
                    byMonthDay = parts["BYMONTHDAY"]?.toInt()
                        ?.also { if (freq != Freq.MONTHLY) return null },
                )
            }.getOrNull()
        }
    }
}
