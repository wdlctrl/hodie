package app.hodie.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hodie.server.ServerService
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hodie.HodieApp

class MainActivity : ComponentActivity() {

    private var pendingOpen by mutableStateOf<String?>(null)

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        val app = application as HodieApp
        takeOpen(intent)
        Accent.current = Accent.byId(app.ui.prefs.value.accent)
        setContent {
            // Ler o fluxo aqui dentro (e não num SideEffect) faz a troca de cor redesenhar o app na hora.
            LaunchedEffect(Unit) { app.ui.prefs.collect { Accent.current = Accent.byId(it.accent) } }
            AppTheme {
                Surface(Modifier.fillMaxSize(), color = Pal.bg) { Locked(app) }
            }
        }
    }

    /** O app por baixo da trava. Travado desde a abertura, nem chega a montar as telas. */
    @Composable
    private fun Locked(app: HodieApp) {
        val locked = app.lock.locked
        val opened = remember { booleanArrayOf(false) }
        if (!locked) opened[0] = true
        LaunchedEffect(app.lock.enabled) { hideFromRecents(app.lock.enabled) }
        // O pedido de fora (notificação, widget) espera destravar: a captura abriria o teclado por baixo.
        val asked = pendingOpen
        LaunchedEffect(asked, locked) {
            if (asked != null && !locked) { app.openRequest.value = asked; pendingOpen = null }
        }
        if (opened[0]) AppRoot(app)
        if (locked) {
            Box(Modifier.fillMaxSize().background(Pal.bg)) // cobre já neste quadro, antes da janela da trava
            LockScreen(app.lock)
        }
    }

    /** Com a trava ligada, a miniatura dos recentes não mostra a tela. */
    private fun hideFromRecents(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!on)
        // Antes do Android 13 só existe a opção que também bloqueia capturas de tela.
        else if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onStart() {
        (application as HodieApp).lock.enter()
        super.onStart()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) (application as HodieApp).lock.leave()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        takeOpen(intent)
    }

    /** Notificação do planejar e widgets: o pedido de tela vai para o AppRoot quando a trava deixar. */
    private fun takeOpen(intent: android.content.Intent?) {
        val what = intent?.getStringExtra(app.hodie.reminders.Reminders.EXTRA_OPEN) ?: return
        pendingOpen = what
        intent.removeExtra(app.hodie.reminders.Reminders.EXTRA_OPEN)
    }
}

sealed interface Screen {
    data object Today : Screen
    data object Tasks : Screen
    data class Module(val name: String, val hint: String) : Screen
    data class TaskForm(val id: Long? = null, val parentId: Long? = null, val kind: String? = null) : Screen
    data class Project(val id: Long) : Screen
    data class ShoppingList(val id: Long) : Screen
    data object Habits : Screen
    data class HabitDetail(val id: Long) : Screen
    data class HabitForm(val id: Long? = null) : Screen
    data object Books : Screen
    data class BookForm(val id: Long? = null) : Screen
    data object Links : Screen
    data class LinkDetail(val id: Long? = null) : Screen
    data class Settings(val page: SettingsPage = SettingsPage.Panel) : Screen
    data object Plan : Screen
}

/** Módulos na ordem do panorama. */
private val MODULES = listOf(
    "hoje" to Screen.Today,
    "tasks" to Screen.Tasks,
    "livros" to Screen.Books,
    "links" to Screen.Links,
    "hábitos" to Screen.Habits,
)

/** Navegação simples por pilha: o panorama troca a base; formulários e Ajustes empilham por cima. */
class Nav {
    val stack = mutableStateListOf<Screen>(Screen.Today)
    val current get() = stack.last()
    val root get() = stack.first()
    fun tab(s: Screen) { stack.clear(); stack.add(s) }
    fun push(s: Screen) { stack.add(s) }
    /** Troca a tela de cima, sem empilhar (categorias de Ajustes). */
    fun swap(s: Screen) { stack[stack.lastIndex] = s }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
}

@Composable
fun AppRoot(app: HodieApp) {
    val nav = remember { Nav() }
    val current = nav.current
    if (nav.stack.size == 1 && current != Screen.Today) BackHandler { nav.tab(Screen.Today) }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        if (nav.stack.size == 1) Panorama(nav)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (current) {
                Screen.Today -> TodayScreen(app, nav)
                Screen.Tasks -> TasksScreen(app, nav)
                is Screen.Module -> ModulePlaceholder(current)
                is Screen.TaskForm -> TaskFormScreen(app, current, onDone = nav::back)
                is Screen.Project -> ProjectScreen(app, current.id, nav)
                is Screen.ShoppingList -> ShoppingListScreen(app, current.id, nav)
                Screen.Habits -> HabitsScreen(app, nav)
                is Screen.HabitDetail -> HabitDetailScreen(app, current.id, nav)
                is Screen.HabitForm -> HabitFormScreen(app, current, onDone = nav::back)
                Screen.Books -> BooksScreen(app, nav)
                is Screen.BookForm -> BookFormScreen(app, current, onDone = nav::back)
                Screen.Links -> LinksScreen(app, nav)
                is Screen.LinkDetail -> LinkDetailScreen(app, current, onDone = nav::back)
                is Screen.Settings -> SettingsScreen(app, current.page, nav)
                Screen.Plan -> PlanScreen(app, nav)
            }
        }
    }
    // Travado, ninguém autoriza navegador nem restauração.
    if (!app.lock.locked) PanelRequests(app)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val habitActions = remember { HabitActions(app, scope) }
    habitActions.Dialog()
    val open by app.openRequest.collectAsStateWithLifecycle()
    LaunchedEffect(open) {
        val what = open ?: return@LaunchedEffect
        when {
            what == "plan" -> {
                if (nav.current != Screen.Plan) nav.push(Screen.Plan)
                app.openRequest.value = null
            }
            // Widget de captura: a Hoje recebe o pedido e abre o teclado.
            what == "capture" -> if (nav.stack.size > 1 || nav.root != Screen.Today) nav.tab(Screen.Today)
            what == "habits" -> { nav.tab(Screen.Habits); app.openRequest.value = null }
            // Hábito numérico no widget: abre direto no valor.
            what.startsWith("habit:") -> {
                nav.tab(Screen.Today)
                what.removePrefix("habit:").toLongOrNull()?.let { app.habits.get(it) }?.let { habitActions.tap(it, it.days.last()) }
                app.openRequest.value = null
            }
            // Toque numa tarefa do widget Hoje.
            what.startsWith("task:") -> {
                what.removePrefix("task:").toLongOrNull()?.let { id ->
                    nav.tab(Screen.Today)
                    nav.push(Screen.TaskForm(id))
                }
                app.openRequest.value = null
            }
        }
    }
}

/**
 * Topo das telas principais, como no akoue: o estado do painel, [ajustes] e os módulos em fila,
 * o atual grande e primeiro, os outros em cinza logo depois.
 */
@Composable
private fun Panorama(nav: Nav) {
    val server by ServerService.state.collectAsStateWithLifecycle()
    val on = server is ServerService.State.Running
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).heightIn(min = 44.dp).clickable(onClickLabel = "Abrir o painel") { nav.push(Screen.Settings(SettingsPage.Panel)) },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(if (on) Pal.accent else Pal.box))
                Text(if (on) "PAINEL: LIGADO" else "PAINEL: DESLIGADO", style = mono(11))
            }
            ConsoleButton("[ajustes]", onClickLabel = "Abrir ajustes") { nav.push(Screen.Settings()) }
        }
        PanoramaRow(MODULES, nav.root) { nav.tab(it) }
    }
}

/** Nomes em fila que desliza para o lado: o atual grande e primeiro, os outros em cinza. Módulos e Ajustes. */
@Composable
internal fun <T : Any> PanoramaRow(entries: List<Pair<String, T>>, selected: T, onPick: (T) -> Unit) {
    val i = entries.indexOfFirst { it.second == selected }.coerceAtLeast(0)
    val order = entries.drop(i) + entries.take(i)
    key(selected) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            for ((k, entry) in order.withIndex()) {
                val (label, value) = entry
                val current = k == 0
                Text(
                    label,
                    fontWeight = FontWeight.ExtraLight,
                    fontSize = if (current) 53.sp else 30.sp,
                    letterSpacing = if (current) (-2.1).sp else (-0.9).sp,
                    lineHeight = if (current) 60.sp else 36.sp,
                    color = if (current) Pal.white else Pal.box,
                    modifier = Modifier.alignByBaseline()
                        .clickable(role = Role.Tab) { if (!current) onPick(value) }
                        .semantics { this.selected = current; if (current) heading() },
                )
            }
        }
    }
}

@Composable
private fun ModulePlaceholder(m: Screen.Module) {
    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(m.name, fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
        Text(m.hint, color = Pal.muted)
    }
}
