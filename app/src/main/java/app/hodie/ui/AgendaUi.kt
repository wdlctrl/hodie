package app.hodie.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hodie.HodieApp
import app.hodie.data.agenda.AgendaDay
import app.hodie.data.agenda.AgendaEvent
import app.hodie.data.agenda.CalendarInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun eventColor(hex: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Pal.faint)

/** "1h30", "45 min" */
internal fun duration(min: Int): String = when {
    min < 60 -> "$min min"
    min % 60 == 0 -> "${min / 60}h"
    else -> "${min / 60}h${"%02d".format(min % 60)}"
}

/** Recarrega a agenda: a cada minuto (o "agora" anda), quando o calendário muda, ao voltar ao app e ao trocar calendários. */
@Composable
private fun rememberAgenda(app: HodieApp, tick: Int): AgendaDay? {
    var pulse by remember { mutableIntStateOf(0) }
    val hidden by app.agenda.hidden.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { pulse++ }
    LaunchedEffect(Unit) {
        while (true) { delay(60_000 - System.currentTimeMillis() % 60_000); pulse++ }
    }
    val day by produceState<AgendaDay?>(null, pulse, tick, hidden) {
        value = withContext(Dispatchers.IO) { app.agenda.day() }
    }
    LaunchedEffect(day?.permission) {
        if (day?.permission == true) app.agenda.changes().collect { pulse++ }
    }
    return day
}

@Composable
fun TodayAgenda(app: HodieApp) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var asked by remember { mutableStateOf(false) }
    var showPast by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked = true; tick++ }
    val day = rememberAgenda(app, tick) ?: return

    Column {
        if (!day.permission) {
            SectionTitle("agenda")
            Hairline(Modifier.padding(top = 6.dp))
            Text(
                if (asked) "sem acesso ao calendário. libere em ajustes do android > apps > hodie > permissões."
                else "para ver seus eventos aqui, o app precisa ler o calendário do aparelho (só leitura).",
                color = Pal.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 12.dp),
            )
            Row {
                ConsoleButton("[permitir]", Pal.accentLight, onClickLabel = "Permitir ler o calendário") {
                    ask.launch(Manifest.permission.READ_CALENDAR)
                }
                if (asked) ConsoleButton("[abrir ajustes do android]", onClickLabel = "Abrir as permissões do app") {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                }
            }
            return@Column
        }

        val past = day.events.filter { it.state == "past" }
        val rest = day.events.filter { it.state != "past" }
        val now = day.events.firstOrNull { it.state == "now" }
        SectionTitle(
            listOfNotNull(
                "agenda",
                if (day.events.isEmpty() && day.allDay.isEmpty()) null else "${day.events.size} ${if (day.events.size == 1) "evento" else "eventos"}",
                now?.let { "agora: ${it.title}" },
            ).joinToString("  ·  "),
        )
        Hairline(Modifier.padding(top = 6.dp))

        for (e in day.allDay) {
            Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("DIA INTEIRO", style = mono(10, Pal.box), modifier = Modifier.width(76.dp))
                Box(Modifier.size(6.dp).clip(CircleShape).background(eventColor(e.color)))
                Text(e.title, fontSize = 14.sp, color = Pal.soft, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp))
            }
        }
        if (day.allDay.isNotEmpty()) Hairline()

        if (day.events.isEmpty()) {
            Text(
                if (day.allDay.isEmpty()) "nada na agenda hoje." else "nenhum evento com hora.",
                color = Pal.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        if (past.isNotEmpty()) {
            if (showPast) for (e in past) { AgendaRow(e); Hairline() }
            ConsoleLabel(
                if (past.size == 1) "1 já passou" else "${past.size} já passaram",
                if (showPast) "[esconder]" else "[mostrar]", color = Pal.box,
            ) { showPast = !showPast }
            if (rest.isNotEmpty()) Hairline()
        }
        for (e in rest) { AgendaRow(e); Hairline() }
    }
}

@Composable
private fun AgendaRow(e: AgendaEvent) {
    val isNow = e.state == "now"
    val dim = e.state == "past"
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 8.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "${e.start} às ${e.end}, ${e.title}" + if (isNow) ", agora" else ""
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(e.start.orEmpty(), style = mono(12, if (isNow) Pal.accentLight else if (dim) Pal.box else Pal.muted), modifier = Modifier.width(52.dp))
        Box(Modifier.width(2.dp).height(32.dp).clip(RoundedCornerShape(1.dp)).background(if (isNow) Pal.accent else eventColor(e.color).copy(alpha = if (dim) 0.4f else 1f)))
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                e.title, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (dim) Pal.faint else if (isNow) Pal.white else Pal.text,
                fontWeight = if (isNow) FontWeight.Medium else FontWeight.Normal,
            )
            val meta = listOfNotNull(
                if (isNow) "agora" else if (e.state == "next") "próximo" else null,
                "até ${e.end}",
                duration(e.minutes).takeIf { e.minutes > 0 },
                e.location,
            ).joinToString(" · ")
            Text(meta, fontSize = 12.sp, color = if (isNow) Pal.accentLight else Pal.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Ajustes: quais calendários do aparelho aparecem na agenda. */
@Composable
fun AgendaCalendarsSection(app: HodieApp) {
    val scope = rememberCoroutineScope()
    val hidden by app.agenda.hidden.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ } // voltou das permissões do android
    val calendars by produceState<List<CalendarInfo>?>(null, hidden, tick) {
        value = withContext(Dispatchers.IO) { app.agenda.calendars() }
    }
    val list = calendars ?: return
    Column(Modifier.padding(top = 20.dp)) {
        Text(
            "os marcados aparecem na hoje e no painel. só leitura; eventos recusados ficam de fora.",
            fontSize = 14.sp, color = Pal.muted, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 20.dp),
        )
        Hairline()
        if (list.isEmpty()) {
            CalendarAccess { tick++ }
            return@Column
        }
        for (c in list) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .clickable(role = Role.Switch, onClickLabel = if (c.hidden) "mostrar" else "esconder") {
                        scope.launch { app.agenda.setHidden(if (c.hidden) hidden - c.id else hidden + c.id) }
                    }
                    .semantics { selected = !c.hidden },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(eventColor(c.color).copy(alpha = if (c.hidden) 0.35f else 1f)))
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(c.name, fontSize = 15.sp, color = if (c.hidden) Pal.faint else Pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(c.account, fontSize = 12.sp, color = Pal.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(if (c.hidden) "[fora]" else "[na hoje]", style = mono(11, if (c.hidden) Pal.faint else Pal.accentLight))
            }
            Hairline()
        }
    }
}

/** Sem calendários na lista: ou falta a permissão, que dá para pedir aqui mesmo, ou não há nenhum. */
@Composable
private fun CalendarAccess(onChanged: () -> Unit) {
    val context = LocalContext.current
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked = true; onChanged() }
    if (context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
        Text("nenhum calendário neste aparelho.", fontSize = 14.sp, color = Pal.muted, modifier = Modifier.padding(top = 12.dp))
        return
    }
    Text("o app ainda não pode ler o calendário do aparelho.", fontSize = 14.sp, color = Pal.muted, modifier = Modifier.padding(top = 12.dp))
    ConsoleButton("[permitir]", Pal.accentLight, onClickLabel = "Permitir ler o calendário") { ask.launch(Manifest.permission.READ_CALENDAR) }
    if (asked) ConsoleButton("[abrir ajustes do android]", onClickLabel = "Abrir as permissões do app") {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    }
}
