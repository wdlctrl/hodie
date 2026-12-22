package app.hodie.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextDecoration
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import app.hodie.HodieApp
import app.hodie.R
import app.hodie.data.blocks.BlocksDay
import app.hodie.data.blocks.GoalBump
import app.hodie.data.db.HabitCheck
import app.hodie.reminders.ReminderReceiver
import app.hodie.reminders.Reminders
import app.hodie.ui.Accent
import app.hodie.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** Cores dos widgets: as do app (preto, zinc e o destaque escolhido). */
private object W {
    val bg = Color(0xFF000000)
    val border = Color(0xFF27272A)
    val text = Color(0xFFF4F4F5)
    val muted = Color(0xFFA1A1AA)
    val faint = Color(0xFF71717A)
    val box = Color(0xFF52525B)
    val late = Color(0xFFF87171)
    fun c(color: Color) = ColorProvider(color)
}

private fun mono(size: Int, color: Color, weight: FontWeight = FontWeight.Normal) =
    TextStyle(color = W.c(color), fontSize = size.sp, fontFamily = FontFamily.Monospace, fontWeight = weight)

/** Abre o app com um pedido ("capture", "task:12"), pelo mesmo caminho da notificação do planejar. */
private fun openIntent(context: Context, what: String?) =
    Intent(context, MainActivity::class.java)
        .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .apply { if (what != null) putExtra(Reminders.EXTRA_OPEN, what) }

// ---------------------------------------------------------------- Hoje

class TodayWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as HodieApp
        val first = withContext(Dispatchers.IO) { Widgets.loadToday(app) }
        provideContent {
            val data by remember { Widgets.todayFlow(app) }.collectAsState(first)
            TodayContent(data)
        }
    }
}

class TodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = TodayWidget()
}

@Composable
internal fun TodayContent(d: TodayWidgetData) {
    val context = LocalContext.current
    val accent = Accent.byId(d.accent)
    Column(GlanceModifier.fillMaxSize().background(W.bg).cornerRadius(16.dp).padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 4.dp)) {
        Row(
            GlanceModifier.fillMaxWidth().padding(end = 8.dp).clickable(actionStartActivity(openIntent(context, null))),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                d.date, maxLines = 1,
                style = TextStyle(color = W.c(W.text), fontSize = 20.sp, fontWeight = FontWeight.Normal),
                modifier = GlanceModifier.defaultWeight(),
            )
            val count = if (d.late > 0) "${d.open} · ${d.late} atr." else "${d.open}"
            Text(count, style = mono(14, if (d.late > 0) W.late else W.faint))
        }
        d.block?.let { b ->
            Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(GlanceModifier.size(6.dp).cornerRadius(3.dp).background(if (b.now) accent.main else W.box)) {}
                Spacer(GlanceModifier.width(8.dp))
                val line = if (b.now) "AGORA · ${b.title} · até ${b.end}" else "${b.start} · ${b.title}"
                Text(line.uppercase(), maxLines = 1, style = mono(14, if (b.now) accent.light else W.faint))
            }
        }
        Spacer(GlanceModifier.height(6.dp))
        if (d.tasks.isEmpty()) {
            Text(
                "nada para hoje.", style = TextStyle(color = W.c(W.muted), fontSize = 17.sp),
                modifier = GlanceModifier.padding(vertical = 8.dp).clickable(actionStartActivity(openIntent(context, null))),
            )
        } else {
            LazyColumn(GlanceModifier.fillMaxSize()) {
                items(d.tasks, itemId = { it.id }) { t -> TaskLine(t, accent.light) }
            }
        }
    }
}

@Composable
private fun TaskLine(t: WidgetTask, accent: Color) {
    val context = LocalContext.current
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // Alvo de toque largo: a caixa inteira, não só os colchetes.
        Box(
            GlanceModifier.height(48.dp).padding(end = 8.dp)
                .clickable(actionRunCallback<ToggleTaskAction>(actionParametersOf(ToggleTaskAction.TASK to t.id, ToggleTaskAction.DONE to !t.done)))
                .semantics { contentDescription = (if (t.done) "Reabrir " else "Concluir ") + t.title },
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(if (t.done) "[x]" else "[ ]", style = mono(16, if (t.done) accent else W.muted))
        }
        Text(
            t.title, maxLines = 1,
            style = TextStyle(
                color = W.c(if (t.done) W.faint else W.text), fontSize = 17.sp,
                textDecoration = if (t.done) TextDecoration.LineThrough else TextDecoration.None,
            ),
            modifier = GlanceModifier.defaultWeight().height(48.dp).padding(top = 12.dp)
                .clickable(actionStartActivity(openIntent(context, "task:${t.id}"))),
        )
        if (t.meta != null) {
            Text(t.meta, maxLines = 1, style = mono(14, if (t.overdue) W.late else W.faint), modifier = GlanceModifier.padding(start = 6.dp, end = 8.dp))
        }
    }
}

/** Concluir ou reabrir pelo widget: o mesmo caminho do app (repetição, avisos, backup). */
class ToggleTaskAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[TASK] ?: return
        val app = context.applicationContext as HodieApp
        runCatching { app.tasks.setDone(id, parameters[DONE] ?: true) }
        Widgets.refresh(context)
    }

    companion object {
        val TASK = ActionParameters.Key<Long>("task")
        val DONE = ActionParameters.Key<Boolean>("done")
    }
}

// ---------------------------------------------------------------- Hábitos

class HabitsWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as HodieApp
        val first = withContext(Dispatchers.IO) { Widgets.loadHabits(app) }
        provideContent {
            val data by remember { Widgets.habitsFlow(app) }.collectAsState(first)
            HabitsContent(data)
        }
    }
}

class HabitsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HabitsWidget()
}

/** Baixo (4×1): só os hábitos, sem título. Largo: duas colunas. */
@Composable
internal fun HabitsContent(d: HabitsWidgetData) {
    val context = LocalContext.current
    val accent = Accent.byId(d.accent)
    val size = LocalSize.current
    val open = actionStartActivity(openIntent(context, "habits"))
    Column(GlanceModifier.fillMaxSize().background(W.bg).cornerRadius(16.dp).padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 4.dp)) {
        if (size.height >= 100.dp) Row(
            GlanceModifier.fillMaxWidth().padding(top = 4.dp, end = 6.dp, bottom = 4.dp).clickable(open),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("HÁBITOS", style = mono(14, W.faint), modifier = GlanceModifier.defaultWeight())
            val all = d.habits.isNotEmpty() && d.done == d.habits.size
            Text("${d.done}/${d.habits.size}", style = mono(14, if (all) accent.light else W.faint))
        }
        if (d.habits.isEmpty()) {
            Text(
                "nenhum hábito para hoje.", style = TextStyle(color = W.c(W.muted), fontSize = 17.sp),
                modifier = GlanceModifier.padding(vertical = 8.dp).clickable(open),
            )
        } else {
            // Nome comprido não cabe em meia largura: uma coluna.
            val columns = if (size.width >= 250.dp && d.habits.all { it.name.length <= 14 }) 2 else 1
            LazyColumn(GlanceModifier.fillMaxSize()) {
                items(d.habits.chunked(columns), itemId = { it.first().id }) { row ->
                    Row(GlanceModifier.fillMaxWidth()) {
                        for (h in row) HabitCell(h, accent.light, GlanceModifier.defaultWeight())
                        if (row.size < columns) Spacer(GlanceModifier.defaultWeight())
                    }
                }
            }
        }
    }
}

/** A célula inteira é o alvo: marca ou desmarca; num numérico, abre o app no valor. */
@Composable
private fun HabitCell(h: WidgetHabit, accent: Color, modifier: GlanceModifier) {
    val context = LocalContext.current
    val action = if (h.count != null) actionStartActivity(openIntent(context, "habit:${h.id}"))
    else actionRunCallback<ToggleHabitAction>(actionParametersOf(ToggleHabitAction.HABIT to h.id, ToggleHabitAction.DONE to !h.done))
    val label = if (h.count != null) "Anotar ${h.name}: ${h.count}" else (if (h.done) "Desmarcar " else "Marcar ") + h.name
    Row(
        modifier.height(48.dp).padding(end = 8.dp).clickable(action).semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(h.count ?: if (h.done) "[x]" else if (h.skipped) "[-]" else "[ ]", maxLines = 1, style = mono(16, if (h.done) accent else W.muted))
        Spacer(GlanceModifier.width(8.dp))
        Text(h.name, maxLines = 1, style = TextStyle(color = W.c(if (h.done || h.skipped) W.faint else W.text), fontSize = 17.sp), modifier = GlanceModifier.defaultWeight())
    }
}

class ToggleHabitAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[HABIT] ?: return
        val app = context.applicationContext as HodieApp
        val status = if (parameters[DONE] != false) HabitCheck.STATUS_DONE else null
        runCatching { app.habits.mark(id, app.habits.today().toString(), status) }
        Widgets.refresh(context)
    }

    companion object {
        val HABIT = ActionParameters.Key<Long>("habit")
        val DONE = ActionParameters.Key<Boolean>("done")
    }
}

// ---------------------------------------------------------------- Bloco agora

class BlockWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as HodieApp
        val first = withContext(Dispatchers.IO) { Widgets.loadBlock(app) }
        provideContent {
            val data by remember { Widgets.blockFlow(app) }.collectAsState(first)
            BlockContent(data)
        }
    }
}

class BlockWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BlockWidget()
}

@Composable
internal fun BlockContent(d: BlockWidgetData) {
    val context = LocalContext.current
    val accent = Accent.byId(d.accent)
    val open = actionStartActivity(openIntent(context, null))
    Column(GlanceModifier.fillMaxSize().background(W.bg).cornerRadius(16.dp).padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)) {
        if (d.title == null) {
            Text(
                if (d.setup) "sem blocos. configure em ajustes › blocos." else "sem mais blocos hoje.",
                style = TextStyle(color = W.c(W.muted), fontSize = 17.sp), modifier = GlanceModifier.fillMaxSize().clickable(open),
            )
            return@Column
        }
        Column(GlanceModifier.fillMaxWidth().clickable(open)) {
            Text(
                if (d.now) "AGORA · ATÉ ${d.end}" else "ÀS ${d.start}", maxLines = 1,
                style = mono(13, if (d.now) accent.light else W.faint), // 13: "AGORA · ATÉ 12:00" cabe em 2 células
            )
            Text(d.title.lowercase(), maxLines = 2, style = TextStyle(color = W.c(W.text), fontSize = 22.sp), modifier = GlanceModifier.padding(top = 2.dp))
            if (d.endsAt != null) Countdown(d.endsAt)
        }
        Spacer(GlanceModifier.height(4.dp))
        if (d.plan) Box(
            GlanceModifier.fillMaxWidth().height(48.dp).clickable(actionStartActivity(openIntent(context, "plan"))),
            contentAlignment = Alignment.CenterStart,
        ) { Text("[planejar o dia]", style = mono(16, accent.light)) }
        if (d.goals.isNotEmpty() || d.tasks.isNotEmpty()) LazyColumn(GlanceModifier.fillMaxSize()) {
            // Ids negativos: uma meta e uma tarefa podem ter o mesmo número.
            items(d.goals, itemId = { -it.id - 1 }) { g -> GoalLine(g, d.start, d.now, accent.light) }
            items(d.tasks, itemId = { it.id }) { t -> TaskLine(t, accent.light) }
        }
    }
}

/** Contagem regressiva feita pelo sistema: anda sozinha, sem acordar o app. */
@Composable
private fun Countdown(endsAt: Long) {
    val context = LocalContext.current
    val base = SystemClock.elapsedRealtime() + (endsAt - System.currentTimeMillis()).coerceAtLeast(0)
    AndroidRemoteViews(
        RemoteViews(context.packageName, R.layout.widget_countdown).apply {
            setChronometer(R.id.widget_countdown, base, "falta %s", true)
            setChronometerCountDown(R.id.widget_countdown, true)
        },
    )
}

/** [+1] só no bloco que está correndo. */
@Composable
private fun GoalLine(g: WidgetGoal, start: String, now: Boolean, accent: Color) {
    val hit = g.count >= g.target
    Row(GlanceModifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
        // Contagem embaixo do nome: em 2 células, lado a lado com o [+1] não sobraria nome.
        Column(GlanceModifier.defaultWeight()) {
            Text(g.name, maxLines = 1, style = TextStyle(color = W.c(if (hit) W.faint else W.text), fontSize = 17.sp))
            Text("${g.count}/${g.target}", style = mono(14, if (hit) accent else W.muted))
        }
        if (now) Box(
            GlanceModifier.height(48.dp).padding(horizontal = 6.dp)
                .clickable(actionRunCallback<BumpGoalAction>(actionParametersOf(BumpGoalAction.GOAL to g.id, BumpGoalAction.START to start)))
                .semantics { contentDescription = "Somar um em ${g.name}" },
            contentAlignment = Alignment.Center,
        ) { Text("[+1]", style = mono(16, accent)) }
    }
}

class BumpGoalAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val goal = parameters[GOAL] ?: return
        val start = parameters[START] ?: return
        val app = context.applicationContext as HodieApp
        withContext(Dispatchers.IO) { runCatching { app.blocks.bump(GoalBump(goal, start, 1)) } }
        Widgets.refresh(context)
    }

    companion object {
        val GOAL = ActionParameters.Key<Long>("goal")
        val START = ActionParameters.Key<String>("start")
    }
}

// ---------------------------------------------------------------- Captura

class CaptureWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as HodieApp
        provideContent {
            val prefs by app.ui.prefs.collectAsState()
            CaptureContent(prefs.accent)
        }
    }
}

class CaptureWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CaptureWidget()
}

/** Igual à barra de captura da Hoje. Widget não aceita digitação: o toque abre o app com o teclado aberto. */
@Composable
internal fun CaptureContent(accentId: String) {
    val context = LocalContext.current
    val accent = Accent.byId(accentId)
    Box(
        GlanceModifier.fillMaxSize().background(W.border).cornerRadius(14.dp).padding(1.dp)
            .clickable(actionStartActivity(openIntent(context, "capture")))
            .semantics { contentDescription = "Capturar no hodie" },
    ) {
        Row(
            GlanceModifier.fillMaxSize().background(W.bg).cornerRadius(13.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(">", style = mono(18, accent.main))
            Spacer(GlanceModifier.width(12.dp))
            Text("capturar tarefa ou link…", maxLines = 1, style = mono(17, W.faint), modifier = GlanceModifier.defaultWeight())
        }
    }
}

// ---------------------------------------------------------------- Atualização

object Widgets {
    /** Muda no alarme de bloco e de virada do dia: o widget recalcula "agora" e "hoje". */
    private val tick = MutableStateFlow(0)

    suspend fun loadToday(app: HodieApp): TodayWidgetData {
        val lists = app.tasks.lists()
        return WidgetData.today(lists, day(app), app.ui.prefs.value.accent, app.tasks.today())
    }

    suspend fun loadHabits(app: HodieApp): HabitsWidgetData {
        day(app) // rearma: os hábitos de hoje mudam na virada do dia
        return WidgetData.habits(app.habits.board(), app.ui.prefs.value.accent)
    }

    suspend fun loadBlock(app: HodieApp): BlockWidgetData =
        WidgetData.block(day(app), app.tasks.lists(), app.ui.prefs.value.accent, app.tasks.today(), app.agenda::at)

    /** O dia em blocos, armando o próximo redesenho. O alarme é um só para todos os widgets. */
    private suspend fun day(app: HodieApp): BlocksDay? {
        val day = runCatching { app.blocks.day() }.getOrNull()
        arm(app, WidgetData.nextRefresh(day, System.currentTimeMillis(), midnight(), app.agenda::at))
        return day
    }

    fun todayFlow(app: HodieApp): Flow<TodayWidgetData> =
        combine(app.tasks.observeLists(), app.blocks.version, app.ui.prefs, tick) { _, _, _, _ -> }
            .map { loadToday(app) }
            .flowOn(Dispatchers.IO)

    fun habitsFlow(app: HodieApp): Flow<HabitsWidgetData> =
        combine(app.habits.observeBoard(), app.ui.prefs, tick) { _, _, _ -> }
            .map { loadHabits(app) }
            .flowOn(Dispatchers.IO)

    fun blockFlow(app: HodieApp): Flow<BlockWidgetData> =
        combine(app.tasks.observeLists(), app.blocks.version, app.ui.prefs, tick) { _, _, _, _ -> }
            .map { loadBlock(app) }
            .flowOn(Dispatchers.IO)

    /** Liga as atualizações: qualquer mudança de tarefa, hábito, bloco ou cor redesenha os widgets. */
    @OptIn(FlowPreview::class)
    fun start(app: HodieApp) {
        app.appScope.launch {
            combine(app.tasks.observeLists(), app.habits.observeBoard(), app.blocks.version, app.ui.prefs) { _, _, _, _ -> }
                .debounce(400)
                .collect { refresh(app) }
        }
    }

    suspend fun refresh(context: Context) {
        tick.value++
        for (w in listOf(TodayWidget(), HabitsWidget(), BlockWidget(), CaptureWidget())) runCatching { w.updateAll(context) }
    }

    /** Próximo redesenho sozinho. RTC sem acordar o aparelho: com a tela apagada ninguém vê o widget. */
    private fun arm(context: Context, at: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, REQUEST,
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        // Exato quando dá: o impreciso pode atrasar muito e o "agora" ficaria no bloco errado.
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExact(AlarmManager.RTC, at + 1_000, pi)
        else am.set(AlarmManager.RTC, at + 1_000, pi)
    }

    private fun midnight(): Long {
        val z = ZoneId.systemDefault()
        return java.time.LocalDate.now(z).plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
    }

    const val ACTION_REFRESH = "app.hodie.WIDGET_REFRESH"
    private const val REQUEST = 7
}
