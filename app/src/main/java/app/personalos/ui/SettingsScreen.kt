package app.personalos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalos.PersonalOsApp
import app.personalos.server.ServerService
import kotlinx.coroutines.launch

/** Ajustes: cor de destaque, agenda, blocos, backup automático, hábitos ocultos e atalho para o painel. */
@Composable
fun SettingsScreen(app: PersonalOsApp, nav: Nav) {
    BackHandler { nav.back() }
    val scope = rememberCoroutineScope()
    val prefs by app.ui.prefs.collectAsStateWithLifecycle()
    val server by ServerService.state.collectAsStateWithLifecycle()
    var backupKey by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val board by androidx.compose.runtime.remember { app.habits.observeBoard() }.collectAsStateWithLifecycle(null)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 0.dp, 20.dp, 32.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ConsoleButton("[← voltar]", onClickLabel = "Voltar") { nav.back() }
                Box(Modifier.weight(1f))
                Text("AJUSTES", style = mono(11))
            }
            Text(
                "ajustes", fontWeight = FontWeight.ExtraLight, fontSize = 53.sp, letterSpacing = (-2.1).sp, lineHeight = 60.sp,
                color = Pal.white, modifier = Modifier.semantics { heading() },
            )
        }
        item {
            Column(Modifier.padding(top = 28.dp)) {
                SectionTitle("aparência · cor de destaque")
                Hairline(Modifier.padding(top = 6.dp))
                Row(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (o in Accent.options) {
                        val on = o.id == prefs.accent
                        Column(
                            Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                                .clickable(role = Role.RadioButton, onClickLabel = "Usar ${o.label}") {
                                    scope.launch { app.ui.update(prefs.copy(accent = o.id)) }
                                }
                                .semantics { selected = on }
                                .padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                Modifier.size(52.dp).clip(CircleShape)
                                    .then(if (on) Modifier.border(1.dp, Pal.text, CircleShape) else Modifier)
                                    .padding(5.dp).clip(CircleShape).background(o.main),
                            )
                            Text(o.label, style = mono(11, if (on) Pal.text else Pal.faint), modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
                Text("vale para o app e para o painel. o texto sobre o destaque fica sempre preto.", fontSize = 12.sp, color = Pal.muted)
            }
        }
        item { AgendaCalendarsSection(app) }
        item { BlockSettingsEntry(nav) }
        item { RecoveryKeySection(app, onChanged = { backupKey++ }) }
        item { DatabaseCipherSection(app) }
        item { key(backupKey) { BackupSection(app) } }
        val habits = board?.habits.orEmpty()
        if (habits.isNotEmpty()) item {
            Column(Modifier.padding(top = 36.dp)) {
                SectionTitle("privacidade · hábitos ocultos")
                Hairline(Modifier.padding(top = 6.dp))
                for (h in habits) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable(role = Role.Switch, onClickLabel = if (h.hidden) "mostrar" else "ocultar") {
                                scope.launch { app.habits.setHidden(h.id, !h.hidden) }
                            }
                            .semantics { selected = h.hidden },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(h.name, fontSize = 15.sp, color = if (h.hidden) Pal.faint else Pal.text, modifier = Modifier.weight(1f))
                        Text(if (h.hidden) "[oculto]" else "[visível]", style = mono(11, if (h.hidden) Pal.accentLight else Pal.faint))
                    }
                    Hairline()
                }
                Text(
                    "um hábito oculto continua contando, mas não aparece na hoje nem no painel, e o nome não vai nas notificações. em hábitos ele fica atrás de [mostrar].",
                    fontSize = 12.sp, color = Pal.muted, modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
        item {
            Column(Modifier.padding(top = 36.dp)) {
                SectionTitle("painel no computador")
                Hairline(Modifier.padding(top = 6.dp))
                val on = server is ServerService.State.Running
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { nav.push(Screen.Server) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(if (on) Pal.accent else Pal.box))
                    Text(if (on) "ligado" else "desligado", fontSize = 15.sp, modifier = Modifier.padding(start = 10.dp).weight(1f))
                    Text("[abrir]", style = mono(11, Pal.muted))
                }
            }
        }
    }
}
