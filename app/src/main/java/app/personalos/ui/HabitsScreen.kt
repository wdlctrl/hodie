package app.personalos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalos.PersonalOsApp
import app.personalos.data.db.Habit
import app.personalos.data.db.HabitCheck
import app.personalos.data.habits.DayMark
import app.personalos.data.habits.HabitDetail
import app.personalos.data.habits.HabitMath
import app.personalos.data.habits.HabitView
import app.personalos.data.tasks.BadInput
import kotlinx.coroutines.launch
import java.time.LocalDate

private val WD_SHORT = listOf("seg", "ter", "qua", "qui", "sex", "sáb", "dom")
private val EMPTY_LINE = Color(0xFF3A4046)

fun dayLabel(date: String): String {
    val d = LocalDate.parse(date)
    return "${WD_SHORT[d.dayOfWeek.value - 1]} ${d.dayOfMonth}"
}

fun markWord(m: DayMark, h: HabitView): String = when {
    h.kind == Habit.KIND_NUMERIC && m.value != null -> HabitMath.num(m.value) + (h.targetUnit?.let { " $it" } ?: "")
    m.status == HabitCheck.STATUS_DONE -> "feito"
    m.status == HabitCheck.STATUS_SKIP -> "pulado"
    !m.scheduled -> "fora da agenda"
    else -> "vazio"
}

/** Quadrado de um dia: cheio = feito, tracejado = pulado, contorno = vazio. */
@Composable
fun DayBox(m: DayMark, numeric: Boolean, side: Dp, today: Boolean = false, text: String? = null) {
    val shape = RoundedCornerShape(side * 0.28f)
    val dashed = m.status == HabitCheck.STATUS_SKIP
    val base = Modifier.size(side).clip(shape)
    val look = when {
        m.future -> Modifier
        m.hit -> Modifier.background(Pal.accent)
        dashed -> Modifier.drawBehind {
            drawRoundRect(
                Pal.muted, cornerRadius = CornerRadius(side.toPx() * 0.28f),
                style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
            )
        }
        today -> Modifier.border(1.5.dp, Pal.text, shape)
        numeric && m.value != null -> Modifier.border(1.5.dp, Pal.box, shape)
        !m.scheduled -> Modifier.background(Pal.panel)
        else -> Modifier.border(1.5.dp, EMPTY_LINE, shape)
    }
    Box(base.then(look), contentAlignment = Alignment.Center) {
        val label = text ?: if (numeric && m.value != null) HabitMath.num(m.value) else if (dashed) "–" else null
        if (label != null) {
            Text(
                label, fontSize = if (text != null) 13.sp else 10.sp, fontWeight = if (m.hit) FontWeight.SemiBold else FontWeight.Normal,
                color = when { m.future -> Pal.box; m.hit -> Pal.onAccent; dashed && text == null -> Pal.muted; else -> Pal.soft },
                maxLines = 1,
            )
        }
    }
}

/** Ação de tocar num dia: booleano gira (feito → pulado → vazio); numérico abre o campo. */
class HabitActions(private val app: PersonalOsApp, private val scope: kotlinx.coroutines.CoroutineScope) {
    var editing by mutableStateOf<Pair<HabitView, DayMark>?>(null)
    var error by mutableStateOf<String?>(null)
    var after: () -> Unit = {}

    fun tap(h: HabitView, m: DayMark) {
        if (m.future) return
        if (h.kind == Habit.KIND_NUMERIC) editing = h to m
        else run { app.habits.cycle(h.id, m.date) }
    }

    fun toggleToday(h: HabitView) = run {
        app.habits.mark(h.id, app.habits.today().toString(), if (h.doneToday) null else HabitCheck.STATUS_DONE)
    }

    fun add(h: HabitView, delta: Double) = run { app.habits.add(h.id, app.habits.today().toString(), delta) }

    fun run(block: suspend () -> Unit) {
        scope.launch {
            try { block(); error = null; after() } catch (e: BadInput) { error = e.message }
        }
    }

    @Composable
    fun Dialog() {
        val (h, m) = editing ?: return
        ValueDialog(
            title = "${h.name} · ${dayLabel(m.date)}",
            unit = h.targetUnit, goal = h.goalLabel, initial = m.value,
            onSave = { v ->
                editing = null
                run { app.habits.mark(h.id, m.date, if (v == null) null else HabitCheck.STATUS_DONE, v) }
            },
            onSkip = { editing = null; run { app.habits.mark(h.id, m.date, HabitCheck.STATUS_SKIP) } },
            onDismiss = { editing = null },
        )
    }
}

@Composable
fun ValueDialog(
    title: String, unit: String?, goal: String?, initial: Double?,
    onSave: (Double?) -> Unit, onSkip: () -> Unit, onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial?.let(HabitMath::num).orEmpty()) }
    val value = text.replace(',', '.').toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 18.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                goal?.let { Text("Meta: $it", color = Pal.muted, fontSize = 13.sp) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StepButton("−", "Menos um") { text = HabitMath.num(maxOf(0.0, (value ?: 0.0) - 1)) }
                    Box(
                        Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(12.dp)).background(Pal.raised)
                            .border(1.dp, Pal.border, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicTextField(
                            value = text, onValueChange = { text = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(9) },
                            singleLine = true,
                            textStyle = TextStyle(color = Pal.text, fontSize = 20.sp, textAlign = TextAlign.Center),
                            cursorBrush = SolidColor(Pal.accent),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Quantidade" + (unit?.let { " em $it" } ?: "") },
                        )
                    }
                    StepButton("+", "Mais um") { text = HabitMath.num((value ?: 0.0) + 1) }
                }
                unit?.let { Text(it, color = Pal.muted, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterHorizontally)) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(value) }, enabled = text.isEmpty() || value != null) { Text("Salvar") } },
        dismissButton = {
            Row {
                TextButton(onClick = onSkip) { Text("Pular dia", color = Pal.muted) }
                TextButton(onClick = { onSave(null) }) { Text("Limpar", color = Pal.muted) }
            }
        },
    )
}

@Composable
fun StepButton(symbol: String, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(Pal.raised).border(1.dp, Pal.border, RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Text(symbol, fontSize = 20.sp, color = Pal.text) }
}

// ---------------- lista ----------------

@Composable
fun HabitsScreen(app: PersonalOsApp, nav: Nav) {
    val scope = rememberCoroutineScope()
    val board by remember { app.habits.observeBoard() }.collectAsStateWithLifecycle(null)
    val actions = remember { HabitActions(app, scope) }
    var showArchived by remember { mutableStateOf(false) }
    var showHidden by remember { mutableStateOf(false) }
    val b = board ?: return
    val hiddenCount = b.habits.count { it.hidden }
    val shown = if (showHidden) b.habits else b.habits.filter { !it.hidden }
    val days = b.habits.firstOrNull()?.days?.map { it.date }
        ?: (6 downTo 0).map { LocalDate.parse(b.date).minusDays(it.toLong()).toString() }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ConsoleLabel("${b.habits.size} ${if (b.habits.size == 1) "hábito" else "hábitos"}", "[novo hábito]") { nav.push(Screen.HabitForm()) }
        }
        actions.error?.let { e -> item { Text(e, color = Pal.danger, fontSize = 13.sp) } }

        if (b.habits.isEmpty()) {
            item {
                Text(
                    "Nenhum hábito ainda. Toque em + para criar, use \"h: nome\" na Inbox ou importe o backup do Loop pelo painel, em \"Backup e importação…\".",
                    color = Pal.muted,
                )
            }
        } else {
            item {
                Row(verticalAlignment = Alignment.Bottom) {
                    Spacer(Modifier.weight(1f))
                    // Hoje à esquerda.
                    days.reversed().forEachIndexed { i, d ->
                        val date = LocalDate.parse(d)
                        Text(
                            if (i == 0) "hoje\n${date.dayOfMonth}" else "${WD_SHORT[date.dayOfWeek.value - 1]}\n${date.dayOfMonth}",
                            fontSize = 11.sp, lineHeight = 14.sp, textAlign = TextAlign.Center,
                            color = if (i == 0) Pal.text else Pal.muted, fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.width(34.dp),
                        )
                    }
                }
            }
            item {
                Column(Modifier.fillMaxWidth()) {
                    shown.forEachIndexed { i, h ->
                        if (i > 0) HorizontalDivider(color = Pal.line)
                        Row(Modifier.padding(end = 0.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                h.name, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button) { nav.push(Screen.HabitDetail(h.id)) }
                                    .padding(vertical = 13.dp, horizontal = 0.dp),
                            )
                            for ((j, m) in h.days.reversed().withIndex()) {
                                Box(
                                    Modifier.width(34.dp).height(44.dp)
                                        .clickable(role = Role.Button) { actions.tap(h, m) }
                                        .semantics {
                                            contentDescription = "${h.name}, ${dayLabel(m.date)}: ${markWord(m, h)}. Tocar muda."
                                        },
                                    contentAlignment = Alignment.Center,
                                ) { DayBox(m, h.kind == Habit.KIND_NUMERIC, 18.dp, today = j == 0 && m.status == null) }
                            }
                        }
                    }
                }
            }
            if (hiddenCount > 0) item {
                ConsoleLabel(
                    if (hiddenCount == 1) "1 hábito oculto" else "$hiddenCount hábitos ocultos",
                    if (showHidden) "[esconder]" else "[mostrar]", color = Pal.box,
                ) { showHidden = !showHidden }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Legend(DayMark("", HabitCheck.STATUS_DONE, hit = true), "feito")
                    Legend(DayMark("", HabitCheck.STATUS_SKIP), "pulado (não quebra a sequência)")
                }
            }
        }

        if (b.archived.isNotEmpty()) {
            item {
                Text(
                    (if (b.archived.size == 1) "1 hábito arquivado" else "${b.archived.size} hábitos arquivados") + if (showArchived) " ▴" else " ▾",
                    fontSize = 13.sp, color = Pal.muted,
                    modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { showArchived = !showArchived }.padding(vertical = 12.dp),
                )
            }
            if (showArchived) {
                item {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.card)) {
                        b.archived.forEachIndexed { i, h ->
                            if (i > 0) HorizontalDivider(color = Pal.line)
                            Text(
                                h.name, color = Pal.soft,
                                modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { nav.push(Screen.HabitDetail(h.id)) }.padding(14.dp),
                            )
                        }
                    }
                }
            }
        }
    }
    actions.Dialog()
}

@Composable
private fun Legend(m: DayMark, label: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        DayBox(m, false, 14.dp, text = "")
        Text(label, fontSize = 12.sp, color = Pal.muted)
    }
}

// ---------------- Hoje ----------------

/**
 * Hábitos da Hoje: só o dia de hoje, um por linha. Toque marca (numérico: abre a quantidade); segurar abre o detalhe.
 * Os ocultos contam no total, mas só aparecem depois de "[mostrar]".
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TodayHabits(app: PersonalOsApp, nav: Nav) {
    val scope = rememberCoroutineScope()
    val board by remember { app.habits.observeBoard() }.collectAsStateWithLifecycle(null)
    val actions = remember { HabitActions(app, scope) }
    var showHidden by remember { mutableStateOf(false) }
    val all = board?.habits?.filter { it.showToday } ?: return
    if (all.isEmpty()) return
    val hidden = all.count { it.hidden }
    val list = if (showHidden) all else all.filter { !it.hidden }

    Column {
        SectionTitle("hábitos · hoje · ${all.count { it.doneToday }}/${all.size}")
        actions.error?.let { Text(it, color = Pal.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
        Hairline(Modifier.padding(top = 6.dp))
        for (h in list) {
            val numeric = h.kind == Habit.KIND_NUMERIC
            Row(
                Modifier.fillMaxWidth().heightIn(min = 46.dp)
                    .combinedClickable(
                        role = if (numeric) Role.Button else Role.Checkbox,
                        onClickLabel = if (numeric) "anotar quantidade" else if (h.doneToday) "desmarcar" else "marcar",
                        onLongClickLabel = "abrir detalhes",
                        onLongClick = { nav.push(Screen.HabitDetail(h.id)) },
                        onClick = { if (numeric) actions.tap(h, h.days.last()) else actions.toggleToday(h) },
                    )
                    .semantics { contentDescription = "${h.name}: ${h.todayMeta}" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(h.name, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                when {
                    numeric -> Text(
                        HabitMath.num(h.todayValue ?: 0.0) + "/" + HabitMath.num(h.targetValue ?: 0.0),
                        style = mono(11, if (h.doneToday) Pal.accentLight else Pal.muted),
                    )
                    h.freqDen > 1 && !h.doneToday -> Text(h.todayMeta.uppercase(), style = mono(11, Pal.faint))
                    else -> {}
                }
                if (!numeric) {
                    val boxShape = RoundedCornerShape(4.dp)
                    Box(
                        Modifier.size(18.dp).clip(boxShape)
                            .then(if (h.doneToday) Modifier.background(Pal.accent) else Modifier.border(1.5.dp, Pal.box, boxShape)),
                        contentAlignment = Alignment.Center,
                    ) { if (h.doneToday) Text("✓", fontSize = 12.sp, color = Pal.onAccent, fontWeight = FontWeight.Bold) }
                }
            }
            Hairline()
        }
        if (hidden > 0) {
            ConsoleLabel(
                if (hidden == 1) "1 hábito oculto" else "$hidden hábitos ocultos",
                if (showHidden) "[esconder]" else "[mostrar]", color = Pal.box,
            ) { showHidden = !showHidden }
        }
    }
    actions.Dialog()
}
