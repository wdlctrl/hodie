package app.personalos.data.habits

import app.personalos.data.db.Habit
import app.personalos.data.db.HabitCheck
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/**
 * Regras dos hábitos, sem banco nem tela.
 *
 * Frequência no modelo do Loop: `freq_num` vezes a cada `freq_den` dias.
 * - 1/1 (ou `weekdays` preenchido): cobrado por dia. A sequência conta dias.
 * - n/7: por semana (seg–dom). n/28–31: por mês. Outros: blocos de `freq_den` dias terminando hoje.
 *   A sequência conta períodos em que a meta foi batida.
 * Pular não quebra nem soma. Hoje sem marcação também não quebra (o dia ainda está aberto).
 */
object HabitMath {
    enum class Period { DAY, WEEK, MONTH, BLOCK }

    fun period(h: Habit): Period = when {
        h.weekdays != null || h.freqNum >= h.freqDen -> Period.DAY
        h.freqDen == 7 -> Period.WEEK
        h.freqDen in 28..31 -> Period.MONTH
        else -> Period.BLOCK
    }

    fun weekdayBit(d: DayOfWeek) = 1 shl (d.value - 1)

    fun scheduled(h: Habit, d: LocalDate): Boolean = h.weekdays == null || (h.weekdays and weekdayBit(d.dayOfWeek)) != 0

    fun meets(h: Habit, value: Double): Boolean {
        val target = h.targetValue ?: return value > 0
        return if (h.targetType == Habit.TARGET_AT_MOST) value <= target else value >= target
    }

    fun hit(h: Habit, c: HabitCheck?): Boolean = when {
        c == null || c.status != HabitCheck.STATUS_DONE -> false
        h.kind == Habit.KIND_NUMERIC -> meets(h, c.value ?: 0.0)
        else -> true
    }

    fun periodStart(h: Habit, d: LocalDate, today: LocalDate): LocalDate = when (period(h)) {
        Period.DAY -> d
        Period.WEEK -> d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        Period.MONTH -> d.withDayOfMonth(1)
        Period.BLOCK -> {
            val k = Math.floorDiv(ChronoUnit.DAYS.between(d, today), h.freqDen.toLong())
            today.minusDays(k * h.freqDen + h.freqDen - 1)
        }
    }

    fun periodEnd(h: Habit, start: LocalDate): LocalDate = when (period(h)) {
        Period.DAY -> start
        Period.WEEK -> start.plusDays(6)
        Period.MONTH -> start.plusMonths(1).minusDays(1)
        Period.BLOCK -> start.plusDays(h.freqDen - 1L)
    }

    private enum class O { HIT, NEUTRAL, MISS }

    /** Resultado de um dia ou período: [start, end] e as marcas que bateram a meta nele. */
    private data class Span(val o: O, val start: LocalDate, val end: LocalDate, val hits: List<LocalDate>)

    private fun outcomes(h: Habit, marks: Map<LocalDate, HabitCheck>, first: LocalDate, today: LocalDate): List<O> =
        units(h, marks, first, today).map { it.o }

    /** Um resultado por dia (cobrança diária) ou por período, do primeiro até hoje. */
    private fun units(h: Habit, marks: Map<LocalDate, HabitCheck>, first: LocalDate, today: LocalDate): List<Span> {
        val out = ArrayList<Span>()
        if (first.isAfter(today)) return out
        if (period(h) == Period.DAY) {
            var d = first
            while (!d.isAfter(today)) {
                val c = marks[d]
                val o = when {
                    !scheduled(h, d) -> O.NEUTRAL
                    hit(h, c) -> O.HIT
                    c?.status == HabitCheck.STATUS_SKIP || d == today -> O.NEUTRAL
                    else -> O.MISS
                }
                out += Span(o, d, d, if (o == O.HIT) listOf(d) else emptyList())
                d = d.plusDays(1)
            }
            return out
        }
        var start = periodStart(h, first, today)
        while (!start.isAfter(today)) {
            val end = periodEnd(h, start)
            val hitDays = ArrayList<LocalDate>()
            var skips = 0
            var d = start
            while (!d.isAfter(minOf(end, today))) {
                val c = marks[d]
                if (hit(h, c)) hitDays += d else if (c?.status == HabitCheck.STATUS_SKIP) skips++
                d = d.plusDays(1)
            }
            val hits = hitDays.size
            val open = !end.isBefore(today) // período atual
            val partial = start.isBefore(first) // começou antes do hábito existir
            val o = when {
                hits >= h.freqNum -> O.HIT
                hits + skips >= h.freqNum || open || partial -> O.NEUTRAL
                else -> O.MISS
            }
            out += Span(o, start, end, hitDays)
            start = end.plusDays(1)
        }
        return out
    }

    data class Streaks(val current: Int, val best: Int)

    fun streaks(h: Habit, marks: Map<LocalDate, HabitCheck>, first: LocalDate, today: LocalDate): Streaks {
        val o = outcomes(h, marks, first, today)
        var current = 0
        for (i in o.indices.reversed()) {
            if (o[i] == O.MISS) break
            if (o[i] == O.HIT) current++
        }
        var best = 0
        var run = 0
        for (x in o) {
            when (x) {
                O.HIT -> { run++; best = maxOf(best, run) }
                O.MISS -> run = 0
                O.NEUTRAL -> {}
            }
        }
        return Streaks(current, best)
    }

    /** Marcas que batem a meta num intervalo. */
    fun hits(h: Habit, marks: Map<LocalDate, HabitCheck>, from: LocalDate, to: LocalDate): Int =
        marks.count { (d, c) -> !d.isBefore(from) && !d.isAfter(to) && hit(h, c) }

    /** Uma sequência: do primeiro ao último dia marcado dentro dela, e o tamanho (dias ou períodos). */
    data class Run(val start: LocalDate, val end: LocalDate, val length: Int)

    fun runs(h: Habit, marks: Map<LocalDate, HabitCheck>, first: LocalDate, today: LocalDate): List<Run> {
        val out = ArrayList<Run>()
        var n = 0
        var from: LocalDate? = null
        var to: LocalDate? = null
        fun close() {
            if (n > 0) out += Run(from!!, to!!, n)
            n = 0; from = null; to = null
        }
        for (u in units(h, marks, first, today)) {
            when (u.o) {
                O.HIT -> { n++; if (from == null) from = u.hits.first(); to = u.hits.last() }
                O.MISS -> close()
                O.NEUTRAL -> {}
            }
        }
        close()
        return out
    }

    /**
     * Estabilidade (0–1), no estilo da "força do hábito" do Loop: média móvel exponencial dos dias.
     * Dia cumprido puxa para 1, dia perdido para 0; pulado, fora da agenda e hoje sem marcação não mexem.
     * Nos de período, todo dia de um período com a meta batida conta como cumprido.
     * A meia-vida cresce para hábitos menos frequentes. Devolve o valor ao fim de cada dia, do primeiro a hoje.
     */
    fun scores(h: Habit, marks: Map<LocalDate, HabitCheck>, first: LocalDate, today: LocalDate): List<Double> {
        val freq = if (h.weekdays != null) Integer.bitCount(h.weekdays) / 7.0 else h.freqNum.toDouble() / h.freqDen
        val m = Math.pow(0.5, Math.sqrt(freq.coerceIn(0.01, 1.0)) / 13.0)
        val met = HashSet<LocalDate>()
        if (period(h) != Period.DAY) {
            for (u in units(h, marks, first, today)) {
                if (u.o == O.HIT) {
                    var d = u.start
                    while (!d.isAfter(minOf(u.end, today))) { met += d; d = d.plusDays(1) }
                }
            }
        }
        val out = ArrayList<Double>()
        var score = 0.0
        var d = first
        while (!d.isAfter(today)) {
            val c = marks[d]
            val ok = hit(h, c) || d in met
            val neutral = !ok && (!scheduled(h, d) || c?.status == HabitCheck.STATUS_SKIP || d == today)
            if (!neutral) score = score * m + (if (ok) 1.0 else 0.0) * (1 - m)
            out += score
            d = d.plusDays(1)
        }
        return out
    }

    // ---------- textos ----------

    private val SHORT = listOf("seg", "ter", "qua", "qui", "sex", "sáb", "dom")

    fun freqLabel(h: Habit): String {
        h.weekdays?.let { mask ->
            if (mask and 127 == 127) return "todo dia"
            return SHORT.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.joinToString(", ")
        }
        val n = h.freqNum
        val times = if (n == 1) "1 vez" else "$n vezes"
        return when (period(h)) {
            Period.DAY -> "todo dia"
            Period.WEEK -> "$times por semana"
            Period.MONTH -> "$times por mês"
            Period.BLOCK -> "$times a cada ${h.freqDen} dias"
        }
    }

    fun goalLabel(h: Habit): String? {
        if (h.kind != Habit.KIND_NUMERIC) return null
        val t = num(h.targetValue ?: 0.0) + (h.targetUnit?.let { " $it" } ?: "")
        return if (h.targetType == Habit.TARGET_AT_MOST) "no máximo $t" else "pelo menos $t"
    }

    fun streakUnit(h: Habit, n: Int): String = when (period(h)) {
        Period.DAY -> if (n == 1) "dia" else "dias"
        Period.WEEK -> if (n == 1) "semana" else "semanas"
        Period.MONTH -> if (n == 1) "mês" else "meses"
        Period.BLOCK -> if (n == 1) "período" else "períodos"
    }

    fun periodWord(h: Habit): String = when (period(h)) {
        Period.WEEK -> "na semana"
        Period.MONTH -> "no mês"
        else -> "em ${h.freqDen} dias"
    }

    /** 8.0 → "8"; 1.5 → "1,5". */
    fun num(v: Double): String =
        if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString()
        else "%.2f".format(java.util.Locale.ROOT, v).trimEnd('0').trimEnd('.').replace('.', ',')
}
