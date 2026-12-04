package app.personalos.data.agenda

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Evento como vem do calendário do Android (uma ocorrência; recorrentes já expandidos). */
data class RawEvent(
    val id: Long,
    val calendarId: Long,
    val title: String?,
    val location: String?,
    /** Início e fim em ms. Dia inteiro: meia-noite em UTC, fim exclusivo. */
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    /** ARGB, ou null para usar a do calendário. */
    val color: Int?,
    /** Recusado pelo dono da agenda ou cancelado: fica de fora. */
    val declined: Boolean = false,
)

@Serializable
data class CalendarInfo(
    val id: Long,
    val name: String,
    val account: String,
    /** "#RRGGBB" */
    val color: String,
    val hidden: Boolean,
)

@Serializable
data class AgendaEvent(
    val id: Long,
    val calendarId: Long,
    val title: String,
    val location: String? = null,
    val color: String,
    /** "HH:MM"; null no dia inteiro. Se começou ontem, "00:00". */
    val start: String? = null,
    /** "HH:MM"; "24:00" se passa da meia-noite. */
    val end: String? = null,
    /** past · now · next · later (dia inteiro: sempre "allday"). */
    val state: String,
    /** Duração em minutos dentro do dia (só eventos com hora). */
    val minutes: Int = 0,
)

@Serializable
data class AgendaDay(
    val date: String,
    /** false: o app ainda não tem permissão de ler o calendário. */
    val permission: Boolean = true,
    val allDay: List<AgendaEvent> = emptyList(),
    val events: List<AgendaEvent> = emptyList(),
)

/** Monta o dia a partir dos eventos crus. Puro: testável sem Android. */
object AgendaBuilder {
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    fun build(
        day: LocalDate,
        raw: List<RawEvent>,
        calendars: Map<Long, CalendarInfo>,
        now: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
    ): AgendaDay {
        val dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val visible = raw.filter { !it.declined && calendars[it.calendarId]?.hidden != true }
        fun colorOf(e: RawEvent) = e.color?.let(::hex) ?: calendars[e.calendarId]?.color ?: "#71717A"
        fun titleOf(e: RawEvent) = e.title?.trim().takeUnless { it.isNullOrEmpty() } ?: "(sem título)"

        val allDay = visible.filter { it.allDay }
            .filter {
                // Dia inteiro vem em UTC: compara datas, não instantes.
                val first = Instant.ofEpochMilli(it.begin).atOffset(ZoneOffset.UTC).toLocalDate()
                val last = Instant.ofEpochMilli(it.end).atOffset(ZoneOffset.UTC).toLocalDate()
                !day.isBefore(first) && day.isBefore(last.coerceAtLeast(first.plusDays(1)))
            }
            .distinctBy { it.id to it.begin }
            .sortedBy { titleOf(it).lowercase() }
            .map { AgendaEvent(it.id, it.calendarId, titleOf(it), it.location?.takeIf(String::isNotBlank), colorOf(it), state = "allday") }

        val timed = visible.filter { !it.allDay && it.begin < dayEnd && it.end.coerceAtLeast(it.begin + 1) > dayStart }
            .distinctBy { it.id to it.begin }
            .sortedWith(compareBy({ it.begin }, { it.end }))
        val nowMs = now.toEpochMilli()
        var nextGiven = false
        val events = timed.map { e ->
            val s = maxOf(e.begin, dayStart)
            val f = minOf(maxOf(e.end, e.begin), dayEnd)
            val state = when {
                maxOf(e.end, e.begin) <= nowMs -> "past"
                e.begin <= nowMs -> "now"
                !nextGiven -> { nextGiven = true; "next" }
                else -> "later"
            }
            AgendaEvent(
                e.id, e.calendarId, titleOf(e), e.location?.takeIf(String::isNotBlank), colorOf(e),
                start = hm(s, zone), end = if (f >= dayEnd) "24:00" else hm(f, zone),
                state = state, minutes = ((f - s) / 60_000).toInt(),
            )
        }
        // "Próximo" só faz sentido em hoje.
        val today = now.atZone(zone).toLocalDate()
        val fixed = if (day == today) events else events.map { it.copy(state = if (day.isBefore(today)) "past" else "later") }
        return AgendaDay(day.toString(), true, allDay, fixed)
    }

    private fun hm(ms: Long, zone: ZoneId): String = LocalTime.ofInstant(Instant.ofEpochMilli(ms), zone).format(HM)

    fun hex(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)
}
