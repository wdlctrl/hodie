package app.personalos.data.habits

import androidx.room.withTransaction
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Habit
import app.personalos.data.db.HabitCheck
import app.personalos.data.tasks.BadInput
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId

/** Um dia de um hábito, como as telas desenham. */
@Serializable
data class DayMark(
    val date: String,
    val status: String? = null,
    val value: Double? = null,
    val hit: Boolean = false,
    val scheduled: Boolean = true,
    val future: Boolean = false,
)

@Serializable
data class HabitView(
    val id: Long,
    val name: String,
    val description: String? = null,
    val kind: String = Habit.KIND_BOOLEAN,
    val targetValue: Double? = null,
    val targetUnit: String? = null,
    val targetType: String? = null,
    val freqNum: Int = 1,
    val freqDen: Int = 1,
    val weekdays: Int? = null,
    val color: String? = null,
    val reminderTime: String? = null,
    val archived: Boolean = false,
    /** Oculto: fora da Hoje e da lista principal, mas conta no total do dia. */
    val hidden: Boolean = false,
    val source: String? = null,
    val freqLabel: String = "todo dia",
    val goalLabel: String? = null,
    val streak: Int = 0,
    val streakText: String = "",
    val streakUnit: String = "dias",
    val bestStreak: Int = 0,
    val bestUnit: String = "dias",
    /** Aparece na tela Hoje (agenda do dia; nos semanais, só se ainda falta). */
    val showToday: Boolean = false,
    val doneToday: Boolean = false,
    val todayStatus: String? = null,
    val todayValue: Double? = null,
    val todayMeta: String = "",
    /** Últimos 7 dias, do mais antigo para hoje. */
    val days: List<DayMark> = emptyList(),
)

@Serializable
data class HabitBoard(val date: String, val habits: List<HabitView>, val archived: List<HabitView>)

/** Ponto de gráfico. `label` é o dia ou o mês; `year` aparece só quando o ano muda. */
@Serializable
data class ChartPoint(val label: String, val value: Int, val year: String? = null)

@Serializable
data class StreakRun(val start: String, val end: String, val length: Int)

/** Uma coluna do gráfico de frequência: um mês, com as marcas por dia da semana (seg…dom). */
@Serializable
data class FreqColumn(val label: String, val year: String? = null, val counts: List<Int>)

@Serializable
data class HabitDetail(
    val habit: HabitView,
    /** Estabilidade hoje (0–100) e a variação em pontos contra um mês e um ano atrás. */
    val score: Int,
    val scoreMonth: Int?,
    val scoreYear: Int?,
    val total: Int,
    val scoreWeeks: List<ChartPoint>,
    val scoreMonths: List<ChartPoint>,
    val countWeeks: List<ChartPoint>,
    val countMonths: List<ChartPoint>,
    val countYears: List<ChartPoint>,
    /** Do início da semana (segunda) até hoje, no máximo 3 anos. */
    val calendar: List<DayMark>,
    /** As 10 maiores, da mais recente para a mais antiga. */
    val streaks: List<StreakRun>,
    val frequency: List<FreqColumn>,
)

@Serializable
data class HabitInput(
    val name: String,
    val description: String? = null,
    val kind: String = Habit.KIND_BOOLEAN,
    val targetValue: Double? = null,
    val targetUnit: String? = null,
    val targetType: String? = null,
    val freqNum: Int = 1,
    val freqDen: Int = 1,
    val weekdays: Int? = null,
    val color: String? = null,
    val reminderTime: String? = null,
)

class HabitRepository(
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val onChanged: () -> Unit = {},
) {
    private val dao = db.habits()

    fun today(): LocalDate = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate()

    suspend fun board(): HabitBoard = build(dao.all(), dao.allChecks())

    fun observeBoard(): Flow<HabitBoard> = combine(dao.observeAll(), dao.observeChecks()) { h, c -> build(h, c) }

    private fun build(habits: List<Habit>, checks: List<HabitCheck>): HabitBoard {
        val today = today()
        val byHabit = marksByHabit(checks)
        val views = habits.map { view(it, byHabit[it.id].orEmpty(), today) }
        return HabitBoard(today.toString(), views.filter { !it.archived }, views.filter { it.archived })
    }

    suspend fun get(id: Long): HabitView? {
        val h = dao.get(id) ?: return null
        return view(h, marks(dao.checks(id)), today())
    }

    suspend fun detail(id: Long): HabitDetail? {
        val h = dao.get(id) ?: return null
        val today = today()
        val marks = marks(dao.checks(id))
        val first = firstDay(h, marks, today)
        val scores = HabitMath.scores(h, marks, first, today)
        fun scoreAt(d: LocalDate): Double? =
            if (d.isBefore(first)) null else scores[java.time.temporal.ChronoUnit.DAYS.between(first, d).toInt().coerceAtMost(scores.lastIndex)]
        fun pct(v: Double) = Math.round(v * 100).toInt()
        val now = scoreAt(today) ?: 0.0
        val hitDays = marks.filter { (d, c) -> !d.isAfter(today) && HabitMath.hit(h, c) }.keys

        // Semanas (seg–dom) e meses, terminando no atual.
        val monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        val weeks = (11 downTo 0).map { monday.minusWeeks(it.toLong()) }
        val months = (11 downTo 0).map { YearMonth.from(today).minusMonths(it.toLong()) }
        fun weekPoint(i: Int, w: LocalDate, v: Int): ChartPoint {
            val newMonth = i == 0 || w.monthValue != weeks[i - 1].monthValue
            val label = if (newMonth && w.dayOfMonth <= 7) MONTHS_SHORT[w.monthValue - 1] + "." else w.dayOfMonth.toString()
            val year = if (i == 0 || w.year != weeks[i - 1].year) w.year.toString() else null
            return ChartPoint(label, v, year)
        }
        fun monthPoint(i: Int, m: YearMonth, v: Int): ChartPoint {
            val year = if (i == 0 || m.monthValue == 1) m.year.toString() else null
            return ChartPoint(MONTHS_SHORT[m.monthValue - 1] + ".", v, year)
        }

        val scoreWeeks = weeks.mapIndexed { i, w ->
            weekPoint(i, w, scoreAt(minOf(w.plusDays(6), today))?.let(::pct) ?: 0)
        }
        val scoreMonths = months.mapIndexed { i, m ->
            monthPoint(i, m, scoreAt(minOf(m.atEndOfMonth(), today))?.let(::pct) ?: 0)
        }
        val countWeeks = weeks.mapIndexed { i, w ->
            weekPoint(i, w, hitDays.count { !it.isBefore(w) && !it.isAfter(w.plusDays(6)) })
        }
        val countMonths = months.mapIndexed { i, m -> monthPoint(i, m, hitDays.count { YearMonth.from(it) == m }) }
        val countYears = (first.year..today.year).map { y -> ChartPoint(y.toString(), hitDays.count { it.year == y }) }

        val calStart = maxOf(first, today.minusYears(3))
            .with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        val calendar = generateSequence(calStart) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }
            .map { mark(h, marks, it, today) }.toList()

        val streaks = HabitMath.runs(h, marks, first, today)
            .sortedWith(compareByDescending<HabitMath.Run> { it.length }.thenByDescending { it.end })
            .take(10)
            .sortedByDescending { it.end }
            .map { StreakRun(it.start.toString(), it.end.toString(), it.length) }

        val frequency = months.mapIndexed { i, m ->
            val counts = IntArray(7)
            for (d in hitDays) if (YearMonth.from(d) == m) counts[d.dayOfWeek.value - 1]++
            FreqColumn(MONTHS_SHORT[m.monthValue - 1] + ".", if (i == 0 || m.monthValue == 1) m.year.toString() else null, counts.toList())
        }

        return HabitDetail(
            habit = view(h, marks, today),
            score = pct(now),
            scoreMonth = scoreAt(today.minusMonths(1))?.let { pct(now) - pct(it) },
            scoreYear = scoreAt(today.minusYears(1))?.let { pct(now) - pct(it) },
            total = hitDays.size,
            scoreWeeks = scoreWeeks, scoreMonths = scoreMonths,
            countWeeks = countWeeks, countMonths = countMonths, countYears = countYears,
            calendar = calendar, streaks = streaks, frequency = frequency,
        )
    }

    // ---------- cadastro ----------

    suspend fun create(input: HabitInput): HabitView {
        val v = validate(input)
        val t = now()
        val id = db.withTransaction {
            dao.insert(v.toHabit(Habit(name = v.name, position = dao.nextPosition(), createdAt = t, updatedAt = t)))
        }
        onChanged()
        return get(id)!!
    }

    suspend fun update(id: Long, input: HabitInput): HabitView? {
        val v = validate(input)
        val old = dao.get(id) ?: return null
        dao.update(v.toHabit(old).copy(updatedAt = now()))
        onChanged()
        return get(id)
    }

    suspend fun setArchived(id: Long, archived: Boolean): HabitView? {
        val old = dao.get(id) ?: return null
        if ((old.archivedAt != null) != archived) {
            dao.update(old.copy(archivedAt = if (archived) now() else null, updatedAt = now()))
            onChanged()
        }
        return get(id)
    }

    suspend fun setHidden(id: Long, hidden: Boolean): HabitView? {
        val old = dao.get(id) ?: return null
        if (old.hidden != hidden) dao.update(old.copy(hidden = hidden, updatedAt = now()))
        return get(id)
    }

    suspend fun delete(id: Long): Boolean = (dao.delete(id) > 0).also { if (it) onChanged() }

    // ---------- marcações ----------

    /** Marca um dia: status `done`/`skip`, ou null para limpar. */
    suspend fun mark(id: Long, date: String, status: String?, value: Double? = null): HabitView? {
        val h = dao.get(id) ?: return null
        val d = parseDay(date)
        when (status) {
            null -> dao.deleteCheck(id, d.toString())
            HabitCheck.STATUS_SKIP -> dao.putCheck(HabitCheck(id, d.toString(), HabitCheck.STATUS_SKIP))
            HabitCheck.STATUS_DONE -> {
                val v = if (h.kind == Habit.KIND_NUMERIC) {
                    val n = value ?: throw BadInput("Informe a quantidade.")
                    if (n < 0 || n.isNaN() || n > 1_000_000) throw BadInput("Quantidade inválida.")
                    n
                } else null
                dao.putCheck(HabitCheck(id, d.toString(), HabitCheck.STATUS_DONE, v))
            }
            else -> throw BadInput("Status inválido: $status")
        }
        onChanged()
        return get(id)
    }

    /** Toque no quadrado: vazio → feito → pulado → vazio. Nos numéricos, soma 1. */
    suspend fun cycle(id: Long, date: String): HabitView? {
        val h = dao.get(id) ?: return null
        if (h.kind == Habit.KIND_NUMERIC) return add(id, date, 1.0)
        val c = dao.check(id, parseDay(date).toString())
        val next = when (c?.status) {
            null -> HabitCheck.STATUS_DONE
            HabitCheck.STATUS_DONE -> HabitCheck.STATUS_SKIP
            else -> null
        }
        return mark(id, date, next)
    }

    /** −/+ dos numéricos. Chegar a 0 limpa o dia, a não ser em "no máximo" (0 é a meta). */
    suspend fun add(id: Long, date: String, delta: Double): HabitView? {
        val h = dao.get(id) ?: return null
        val c = dao.check(id, parseDay(date).toString())
        val v = maxOf(0.0, (c?.value ?: 0.0) + delta)
        return if (v == 0.0 && h.targetType != Habit.TARGET_AT_MOST) mark(id, date, null)
        else mark(id, date, HabitCheck.STATUS_DONE, v)
    }

    // ---------- montagem ----------

    private fun view(h: Habit, marks: Map<LocalDate, HabitCheck>, today: LocalDate): HabitView {
        val first = firstDay(h, marks, today)
        val s = HabitMath.streaks(h, marks, first, today)
        val todayMark = marks[today]
        val doneToday = HabitMath.hit(h, todayMark)
        val period = HabitMath.period(h)
        val periodHits = if (period == HabitMath.Period.DAY) 0
        else HabitMath.hits(h, marks, HabitMath.periodStart(h, today, today), today)

        val meta = when {
            h.kind == Habit.KIND_NUMERIC -> {
                val v = HabitMath.num(todayMark?.value ?: 0.0)
                val t = HabitMath.num(h.targetValue ?: 0.0)
                val unit = h.targetUnit?.let { " $it" }.orEmpty()
                if (h.targetType == Habit.TARGET_AT_MOST) "$v$unit · máx. $t"
                else "$v de $t$unit" + if (doneToday) " · meta batida" else ""
            }
            period != HabitMath.Period.DAY -> "$periodHits de ${h.freqNum} ${HabitMath.periodWord(h)}"
            todayMark?.status == HabitCheck.STATUS_SKIP -> "pulado hoje"
            s.current > 0 -> (if (doneToday) "feito · " else "") + "sequência de ${s.current} ${HabitMath.streakUnit(h, s.current)}"
            doneToday -> "feito"
            else -> "pendente"
        }
        val show = h.archivedAt == null && HabitMath.scheduled(h, today) &&
            (period == HabitMath.Period.DAY || doneToday || periodHits < h.freqNum)

        return HabitView(
            id = h.id, name = h.name, description = h.description, kind = h.kind,
            targetValue = h.targetValue, targetUnit = h.targetUnit, targetType = h.targetType,
            freqNum = h.freqNum, freqDen = h.freqDen, weekdays = h.weekdays, color = h.color,
            reminderTime = h.reminderTime, archived = h.archivedAt != null, hidden = h.hidden, source = h.source,
            freqLabel = HabitMath.freqLabel(h), goalLabel = HabitMath.goalLabel(h),
            streak = s.current,
            streakText = if (s.current > 0) "sequência de ${s.current} ${HabitMath.streakUnit(h, s.current)}" else "sem sequência",
            streakUnit = HabitMath.streakUnit(h, s.current),
            bestStreak = s.best,
            bestUnit = HabitMath.streakUnit(h, s.best),
            showToday = show, doneToday = doneToday, todayStatus = todayMark?.status, todayValue = todayMark?.value,
            todayMeta = meta,
            days = (6 downTo 0).map { mark(h, marks, today.minusDays(it.toLong()), today) },
        )
    }

    private fun mark(h: Habit, marks: Map<LocalDate, HabitCheck>, d: LocalDate, today: LocalDate): DayMark {
        val c = marks[d]
        return DayMark(
            date = d.toString(), status = c?.status, value = c?.value, hit = HabitMath.hit(h, c),
            scheduled = HabitMath.scheduled(h, d), future = d.isAfter(today),
        )
    }

    /** O hábito existe desde a criação ou a primeira marcação, o que vier antes. */
    private fun firstDay(h: Habit, marks: Map<LocalDate, HabitCheck>, today: LocalDate): LocalDate {
        val created = Instant.ofEpochMilli(h.createdAt).atZone(zone()).toLocalDate()
        return minOf(listOfNotNull(created, marks.keys.minOrNull()).min(), today)
    }

    private fun parseDay(s: String): LocalDate {
        val d = runCatching { LocalDate.parse(s) }.getOrNull() ?: throw BadInput("Data inválida: $s")
        if (d.isAfter(today())) throw BadInput("Não dá para marcar um dia que ainda não chegou.")
        return d
    }

    private fun marks(checks: List<HabitCheck>): Map<LocalDate, HabitCheck> =
        checks.mapNotNull { c -> runCatching { LocalDate.parse(c.date) }.getOrNull()?.let { it to c } }.toMap()

    private fun marksByHabit(checks: List<HabitCheck>): Map<Long, Map<LocalDate, HabitCheck>> =
        checks.groupBy { it.habitId }.mapValues { (_, list) -> marks(list) }

    private fun validate(i: HabitInput): HabitInput {
        val name = i.name.trim()
        if (name.isEmpty()) throw BadInput("O hábito precisa de um nome.")
        if (name.length > 200) throw BadInput("Nome longo demais.")
        val description = i.description?.trim()?.ifEmpty { null }
        if ((description?.length ?: 0) > 500) throw BadInput("Descrição longa demais.")
        if (i.kind !in setOf(Habit.KIND_BOOLEAN, Habit.KIND_NUMERIC)) throw BadInput("Tipo inválido.")
        val numeric = i.kind == Habit.KIND_NUMERIC
        if (numeric && (i.targetValue == null || i.targetValue <= 0 || i.targetValue > 1_000_000)) {
            throw BadInput("Informe a meta (um número maior que zero).")
        }
        val targetType = if (numeric) (i.targetType ?: Habit.TARGET_AT_LEAST) else null
        if (targetType != null && targetType !in setOf(Habit.TARGET_AT_LEAST, Habit.TARGET_AT_MOST)) {
            throw BadInput("Tipo de meta inválido.")
        }
        val unit = if (numeric) i.targetUnit?.trim()?.ifEmpty { null } else null
        if ((unit?.length ?: 0) > 30) throw BadInput("Unidade longa demais.")
        if (i.weekdays != null && i.weekdays !in 1..127) throw BadInput("Escolha pelo menos um dia.")
        val (num, den) = if (i.weekdays != null) 1 to 1 else i.freqNum to i.freqDen
        if (den !in 1..365 || num !in 1..den) throw BadInput("Frequência inválida.")
        val color = i.color?.trim()?.ifEmpty { null }
        if (color != null && !Regex("^#[0-9a-fA-F]{6}$").matches(color)) throw BadInput("Cor inválida.")
        val time = i.reminderTime?.trim()?.ifEmpty { null }?.let {
            runCatching { LocalTime.parse(it.padStart(5, '0')) }.getOrNull()?.toString()
                ?: throw BadInput("Hora inválida: $it")
        }
        return HabitInput(
            name = name, description = description, kind = i.kind,
            targetValue = if (numeric) i.targetValue else null, targetUnit = unit, targetType = targetType,
            freqNum = num, freqDen = den, weekdays = i.weekdays?.takeIf { it != 127 }, color = color?.uppercase(),
            reminderTime = time,
        )
    }

    private fun HabitInput.toHabit(base: Habit) = base.copy(
        name = name, description = description, kind = kind, targetValue = targetValue, targetUnit = targetUnit,
        targetType = targetType, freqNum = freqNum, freqDen = freqDen, weekdays = weekdays, color = color,
        reminderTime = reminderTime,
    )

    companion object {
        val MONTHS_SHORT = listOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")
    }
}
