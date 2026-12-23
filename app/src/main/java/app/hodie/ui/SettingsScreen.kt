package app.hodie.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hodie.BuildConfig
import app.hodie.HodieApp
import kotlinx.coroutines.launch

/** As categorias de Ajustes, na ordem da fila. */
enum class SettingsPage(val title: String) {
    Panel("painel"), Accent("aparência"), Calendars("calendários"), Blocks("blocos"), Habits("hábitos"),
    Backup("backup"), Security("segurança"),
}

private val PAGES = SettingsPage.entries.map { it.title to it }

/** Ajustes: as categorias em fila, como os módulos, e a atual embaixo. */
@Composable
fun SettingsScreen(app: HodieApp, page: SettingsPage, nav: Nav) {
    BackHandler { nav.back() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            ConsoleButton("[← voltar]", onClickLabel = "Voltar") { nav.back() }
            Box(Modifier.weight(1f))
            Text("AJUSTES", style = mono(11))
        }
        PanoramaRow(PAGES, page) { nav.swap(Screen.Settings(it)) }
        key(page) {
            // Os blocos podem ser muitos: têm a própria lista.
            if (page == SettingsPage.Blocks) BlockSettingsSection(app)
            else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
                when (page) {
                    SettingsPage.Accent -> AccentSection(app)
                    SettingsPage.Calendars -> AgendaCalendarsSection(app)
                    SettingsPage.Habits -> HiddenHabitsSection(app)
                    SettingsPage.Backup -> BackupSection(app)
                    SettingsPage.Security -> {
                        AppLockSection(app)
                        RecoveryKeySection(app)
                        DatabaseCipherSection(app)
                    }
                    SettingsPage.Panel -> PanelSection(app)
                    SettingsPage.Blocks -> {}
                }
            }
        }
    }
}

@Composable
private fun AccentSection(app: HodieApp) {
    Column(Modifier.padding(top = 20.dp)) {
        SectionTitle("cor de destaque")
        Hairline(Modifier.padding(top = 6.dp))
        AccentPicker(app)
        Text("vale para o app e para o painel.", fontSize = 13.sp, color = Pal.muted)
        Text("HODIE ${BuildConfig.VERSION_NAME}", style = mono(11, Pal.box), modifier = Modifier.padding(top = 36.dp))
    }
}

@Composable
private fun AccentPicker(app: HodieApp) {
    val scope = rememberCoroutineScope()
    val prefs by app.ui.prefs.collectAsStateWithLifecycle()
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
}

@Composable
private fun HiddenHabitsSection(app: HodieApp) {
    val scope = rememberCoroutineScope()
    val board by remember { app.habits.observeBoard() }.collectAsStateWithLifecycle(null)
    val habits = board?.habits ?: return
    Column(Modifier.padding(top = 20.dp)) {
        Text(
            "um hábito oculto continua contando, mas não aparece na hoje nem no painel, e o nome não vai nas notificações. em hábitos ele fica atrás de [mostrar].",
            fontSize = 14.sp, color = Pal.muted, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 20.dp),
        )
        SectionTitle("hábitos ocultos")
        if (habits.isEmpty()) Text("nenhum hábito ainda.", fontSize = 14.sp, color = Pal.muted) else Hairline(Modifier.padding(top = 6.dp))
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
    }
}
