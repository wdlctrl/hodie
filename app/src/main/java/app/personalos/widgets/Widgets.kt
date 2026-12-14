package app.personalos.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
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
import app.personalos.PersonalOsApp
import app.personalos.reminders.ReminderReceiver
import app.personalos.reminders.Reminders
import app.personalos.ui.Accent
import app.personalos.ui.MainActivity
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
        val app = context.applicationContext as PersonalOsApp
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
                style = TextStyle(color = W.c(W.text), fontSize = 16.sp, fontWeight = FontWeight.Normal),
                modifier = GlanceModifier.defaultWeight(),
            )
            val count = if (d.late > 0) "${d.open} · ${d.late} atr." else "${d.open}"
            Text(count, style = mono(11, if (d.late > 0) W.late else W.faint))
        }
        d.block?.let { b ->
            Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(GlanceModifier.size(6.dp).cornerRadius(3.dp).background(if (b.now) accent.main else W.box)) {}
                Spacer(GlanceModifier.width(8.dp))
                val line = if (b.now) "AGORA · ${b.title} · até ${b.end}" else "${b.start} · ${b.title}"
                Text(line.uppercase(), maxLines = 1, style = mono(11, if (b.now) accent.light else W.faint))
            }
        }
        Spacer(GlanceModifier.height(6.dp))
        if (d.tasks.isEmpty()) {
            Text(
                "nada para hoje.", style = TextStyle(color = W.c(W.muted), fontSize = 14.sp),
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
            GlanceModifier.height(40.dp).padding(end = 8.dp)
                .clickable(actionRunCallback<ToggleTaskAction>(actionParametersOf(ToggleTaskAction.TASK to t.id, ToggleTaskAction.DONE to !t.done)))
                .semantics { contentDescription = (if (t.done) "Reabrir " else "Concluir ") + t.title },
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(if (t.done) "[x]" else "[ ]", style = mono(13, if (t.done) accent else W.box))
        }
        Text(
            t.title, maxLines = 1,
            style = TextStyle(
                color = W.c(if (t.done) W.faint else W.text), fontSize = 14.sp,
                textDecoration = if (t.done) TextDecoration.LineThrough else TextDecoration.None,
            ),
            modifier = GlanceModifier.defaultWeight().height(40.dp).padding(top = 10.dp)
                .clickable(actionStartActivity(openIntent(context, "task:${t.id}"))),
        )
        if (t.meta != null) {
            Text(t.meta, maxLines = 1, style = mono(11, if (t.overdue) W.late else W.faint), modifier = GlanceModifier.padding(start = 6.dp, end = 8.dp))
        }
    }
}

/** Concluir ou reabrir pelo widget: o mesmo caminho do app (repetição, avisos, backup). */
class ToggleTaskAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[TASK] ?: return
        val app = context.applicationContext as PersonalOsApp
        runCatching { app.tasks.setDone(id, parameters[DONE] ?: true) }
        Widgets.refresh(context)
    }

    companion object {
        val TASK = ActionParameters.Key<Long>("task")
        val DONE = ActionParameters.Key<Boolean>("done")
    }
}

// ---------------------------------------------------------------- Captura

class CaptureWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as PersonalOsApp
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
            Text(">", style = mono(15, accent.main))
            Spacer(GlanceModifier.width(12.dp))
            Text("capturar tarefa, link, l: livro, h: hábito", maxLines = 1, style = mono(14, W.box), modifier = GlanceModifier.defaultWeight())
        }
    }
}

// ---------------------------------------------------------------- Atualização

object Widgets {
    /** Muda no alarme de bloco e de virada do dia: o widget recalcula "agora" e "hoje". */
    private val tick = MutableStateFlow(0)

    suspend fun loadToday(app: PersonalOsApp): TodayWidgetData {
        val lists = app.tasks.lists()
        val day = runCatching { app.blocks.day() }.getOrNull()
        val today = app.tasks.today()
        arm(app, WidgetData.nextRefresh(day, System.currentTimeMillis(), midnight(), app.agenda::at))
        return WidgetData.today(lists, day, app.ui.prefs.value.accent, today)
    }

    fun todayFlow(app: PersonalOsApp): Flow<TodayWidgetData> =
        combine(app.tasks.observeLists(), app.blocks.version, app.ui.prefs, tick) { _, _, _, _ -> }
            .map { loadToday(app) }
            .flowOn(Dispatchers.IO)

    /** Liga as atualizações: qualquer mudança de tarefa, bloco ou cor redesenha os widgets. */
    @OptIn(FlowPreview::class)
    fun start(app: PersonalOsApp) {
        app.appScope.launch {
            combine(app.tasks.observeLists(), app.blocks.version, app.ui.prefs) { _, _, _ -> }
                .debounce(400)
                .collect { refresh(app) }
        }
    }

    suspend fun refresh(context: Context) {
        tick.value++
        runCatching {
            TodayWidget().updateAll(context)
            CaptureWidget().updateAll(context)
        }
    }

    /** Próximo redesenho sozinho. RTC sem acordar o aparelho: com a tela apagada ninguém vê o widget. */
    private fun arm(context: Context, at: Long) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, REQUEST,
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_REFRESH),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        am.set(AlarmManager.RTC, at + 1_000, pi)
    }

    private fun midnight(): Long {
        val z = ZoneId.systemDefault()
        return java.time.LocalDate.now(z).plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()
    }

    const val ACTION_REFRESH = "app.personalos.WIDGET_REFRESH"
    private const val REQUEST = 7
}
