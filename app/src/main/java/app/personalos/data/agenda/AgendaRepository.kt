package app.personalos.data.agenda

import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Setting
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** De onde vêm os eventos. No app, o calendário do Android; nos testes, uma lista. */
interface AgendaSource {
    fun hasPermission(): Boolean
    /** id → (nome, conta, cor ARGB) */
    fun calendars(): List<Triple<Long, Pair<String, String>, Int>>
    fun events(from: Long, to: Long): List<RawEvent>
    /** Emite quando o calendário muda (sincronização, evento novo). */
    fun changes(): Flow<Unit>
}

/** Agenda do dia (só leitura) e quais calendários ficam de fora. */
class AgendaRepository(
    private val db: AppDatabase,
    private val source: AgendaSource,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
    private val clock: () -> Instant = { Instant.now() },
) {
    private val hiddenState = MutableStateFlow<Set<Long>>(emptySet())
    /** Muda quando a escolha de calendários muda (para as telas recarregarem). */
    val hidden: StateFlow<Set<Long>> = hiddenState

    suspend fun load() {
        hiddenState.value = parse(db.settings().get(Setting.AGENDA_HIDDEN))
    }

    fun changes(): Flow<Unit> = source.changes()

    fun calendars(): List<CalendarInfo> {
        if (!source.hasPermission()) return emptyList()
        val hidden = hiddenState.value
        return source.calendars().map { (id, na, color) ->
            CalendarInfo(id, na.first, na.second, AgendaBuilder.hex(color), id in hidden)
        }.sortedWith(compareBy({ it.account.lowercase() }, { it.name.lowercase() }))
    }

    fun day(date: LocalDate = clock().atZone(zone()).toLocalDate()): AgendaDay {
        if (!source.hasPermission()) return AgendaDay(date.toString(), permission = false)
        val z = zone()
        // Margem de um dia dos dois lados: eventos de dia inteiro vêm em UTC.
        val from = date.minusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
        val to = date.plusDays(2).atStartOfDay(z).toInstant().toEpochMilli()
        val cals = calendars().associateBy { it.id }
        return AgendaBuilder.build(date, source.events(from, to), cals, clock(), z)
    }

    /** Títulos dos eventos com hora entre as datas (um por ocorrência), sem recusados e sem calendários ocultos. */
    fun titles(from: LocalDate, to: LocalDate): List<String> {
        if (!source.hasPermission()) return emptyList()
        val z = zone()
        val hidden = hiddenState.value
        return source.events(from.atStartOfDay(z).toInstant().toEpochMilli(), to.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli())
            .filter { !it.allDay && !it.declined && it.calendarId !in hidden }
            .distinctBy { it.id to it.begin }
            .mapNotNull { it.title?.trim()?.takeIf(String::isNotEmpty) }
    }

    fun today(): LocalDate = clock().atZone(zone()).toLocalDate()

    /** "HH:MM" de hoje em ms. */
    fun at(hm: String): Long = today().atTime(java.time.LocalTime.parse(hm)).atZone(zone()).toInstant().toEpochMilli()

    suspend fun setHidden(ids: Set<Long>) {
        db.settings().put(Setting(Setting.AGENDA_HIDDEN, ids.sorted().joinToString(",")))
        hiddenState.value = ids
    }

    private fun parse(v: String?): Set<Long> =
        v.orEmpty().split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
}
