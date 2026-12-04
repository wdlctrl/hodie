package app.personalos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalos.PersonalOsApp
import app.personalos.data.db.Habit
import app.personalos.data.habits.ChartPoint
import app.personalos.data.habits.DayMark
import app.personalos.data.habits.HabitDetail
import app.personalos.data.habits.StreakRun
import java.time.LocalDate

private val WD = listOf("seg", "ter", "qua", "qui", "sex", "sáb", "dom")
private val MONTHS_SHORT = listOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")

/** "24 de nov. de 2026" */
fun longDate(iso: String): String {
    val d = LocalDate.parse(iso)
    return "${d.dayOfMonth} de ${MONTHS_SHORT[d.monthValue - 1]}. de ${d.year}"
}

private fun signed(v: Int?) = when {
    v == null -> "–"
    v > 0 -> "+$v%"
    else -> "$v%"
}

/** Detalhe do hábito, no formato do Loop: visão geral, estabilidade, histórico, calendário, sequências e frequência. */
@Composable
fun HabitDetailScreen(app: PersonalOsApp, id: Long, nav: Nav) {
    BackHandler(onBack = nav::back)
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<HabitDetail?>(null) }
    val actions = remember { HabitActions(app, scope) }
    actions.after = { reload++ }
    val board by remember { app.habits.observeBoard() }.collectAsStateWithLifecycle(null)

    LaunchedEffect(reload, board) {
        detail = app.habits.detail(id) ?: return@LaunchedEffect nav.back()
    }
    val d = detail ?: return
    val h = d.habit

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = nav::back) { Text("‹", fontSize = 24.sp, color = Pal.text, modifier = Modifier.semantics { contentDescription = "Voltar para Hábitos" }) }
            Text(h.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box(
                Modifier.height(40.dp).clip(RoundedCornerShape(10.dp)).background(Pal.card).border(1.dp, Pal.border, RoundedCornerShape(10.dp))
                    .clickable(role = Role.Button) { nav.push(Screen.HabitForm(id)) }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Editar") }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            // Cabeçalho: pergunta, frequência e lembrete.
            Column(
                Modifier.fillMaxWidth().background(Pal.panel).padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                h.description?.let { Text(it, fontSize = 18.sp, color = Pal.accent) }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        listOfNotNull(h.goalLabel, h.freqLabel).joinToString(", ").replaceFirstChar(Char::uppercase),
                        color = Pal.soft, fontSize = 14.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        BellIcon(Pal.soft, 14.dp)
                        Text(h.reminderTime ?: "Desligado", color = Pal.soft, fontSize = 14.sp)
                    }
                    if (h.archived) Text("arquivado", color = Pal.late, fontSize = 14.sp)
                }
            }
            actions.error?.let { Text(it, color = Pal.danger, fontSize = 13.sp, modifier = Modifier.padding(16.dp)) }

            Section("Visão geral") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ScoreRing(d.score / 100f, Modifier.size(44.dp))
                    Figure("${d.score}%", "Estabilidade", Modifier.weight(1.2f))
                    Figure(signed(d.scoreMonth), "Mês", Modifier.weight(1f))
                    Figure(signed(d.scoreYear), "Ano", Modifier.weight(1f))
                    Figure("${d.total}", "Total", Modifier.weight(1f))
                }
                Text(
                    "Sequência atual: ${h.streak} ${h.streakUnit} · melhor: ${h.bestStreak} ${h.bestUnit}",
                    fontSize = 13.sp, color = Pal.muted, modifier = Modifier.padding(top = 10.dp),
                )
            }

            var scoreMode by remember { mutableStateOf("Semana") }
            Section("Estabilidade", picker = { Picker(listOf("Semana", "Mês"), scoreMode) { scoreMode = it } }) {
                LineChart(if (scoreMode == "Semana") d.scoreWeeks else d.scoreMonths)
            }

            var countMode by remember { mutableStateOf("Mês") }
            Section("Histórico", picker = { Picker(listOf("Semana", "Mês", "Ano"), countMode) { countMode = it } }) {
                BarChart(
                    when (countMode) { "Semana" -> d.countWeeks; "Ano" -> d.countYears; else -> d.countMonths },
                )
            }

            Section("Calendário") {
                Heatmap(d.calendar, h.kind == Habit.KIND_NUMERIC) { m -> actions.tap(h, m) }
                Text(
                    if (h.kind == Habit.KIND_NUMERIC) "Toque num dia para anotar a quantidade, pular ou limpar."
                    else "Toque num dia para marcar, pular ou limpar.",
                    fontSize = 12.sp, color = Pal.muted, modifier = Modifier.padding(top = 8.dp),
                )
            }

            if (d.streaks.isNotEmpty()) {
                Section("Sequências mais longas") { Streaks(d.streaks, h.freqNum < h.freqDen && h.weekdays == null) }
            }

            Section("Frequência") { Frequency(d) }

            Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (h.source == "loop") "Importado do Loop" else "", fontSize = 12.sp, color = Pal.muted, modifier = Modifier.weight(1f))
                Box(
                    Modifier.height(44.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, Pal.border, RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button) { actions.run { app.habits.setArchived(id, !h.archived) } }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(if (h.archived) "Desarquivar" else "Arquivar", color = Pal.soft) }
            }
        }
    }
    actions.Dialog()
}

@Composable
private fun Section(title: String, picker: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    HorizontalDivider(color = Pal.bg, thickness = 6.dp)
    Column(Modifier.fillMaxWidth().background(Pal.card).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 32.dp).padding(bottom = 10.dp)) {
            Text(title, fontSize = 18.sp, color = Pal.accent, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f).semantics { heading() })
            picker?.invoke()
        }
        content()
    }
}

@Composable
private fun Picker(options: List<String>, selected: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            "$selected ▾", color = Pal.soft, fontSize = 15.sp,
            modifier = Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.DropdownList) { open = true }
                .padding(horizontal = 10.dp, vertical = 12.dp),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (o in options) DropdownMenuItem(text = { Text(o) }, onClick = { onPick(o); open = false })
        }
    }
}

@Composable
private fun Figure(value: String, label: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, fontSize = 18.sp, color = Pal.accent, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(label, fontSize = 13.sp, color = Pal.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ScoreRing(fraction: Float, modifier: Modifier) {
    Canvas(modifier.semantics { contentDescription = "Estabilidade ${(fraction * 100).toInt()}%" }) {
        val stroke = size.minDimension * 0.16f
        val inset = stroke / 2
        val arcSize = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke)
        drawArc(Pal.raised, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
        drawArc(Pal.accent, -90f, 360f * fraction, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
    }
}

/** Rótulos do eixo X: mês ou dia, e o ano embaixo quando muda. */
@Composable
private fun XLabels(points: List<ChartPoint>, leftPad: androidx.compose.ui.unit.Dp = 0.dp) {
    Row(Modifier.fillMaxWidth().padding(start = leftPad, top = 4.dp)) {
        for (p in points) {
            Text(
                p.label + (p.year?.let { "\n$it" } ?: ""),
                fontSize = 11.sp, lineHeight = 13.sp, color = Pal.muted, textAlign = TextAlign.Center, maxLines = 2,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun LineChart(points: List<ChartPoint>) {
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(color = Pal.muted, fontSize = 11.sp)
    Column(Modifier.semantics { contentDescription = "Estabilidade: " + points.joinToString { "${it.label} ${it.value}%" } }) {
        Canvas(Modifier.fillMaxWidth().height(180.dp)) {
            val top = 8.dp.toPx()
            val bottom = size.height - 4.dp.toPx()
            val y = { v: Int -> bottom - (bottom - top) * v / 100f }
            for (g in 0..100 step 20) {
                drawLine(Pal.line, Offset(0f, y(g)), Offset(size.width, y(g)), strokeWidth = 1.dp.toPx())
                if (g > 0) drawText(measurer, "$g%", Offset(4.dp.toPx(), y(g) + 2.dp.toPx()), labelStyle)
            }
            if (points.isEmpty()) return@Canvas
            val step = size.width / points.size
            val xs = points.indices.map { step * it + step / 2 }
            val path = Path()
            points.forEachIndexed { i, p -> if (i == 0) path.moveTo(xs[i], y(p.value)) else path.lineTo(xs[i], y(p.value)) }
            drawPath(path, Pal.accent, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
            points.forEachIndexed { i, p -> drawCircle(Pal.accent, 4.5.dp.toPx(), Offset(xs[i], y(p.value))) }
        }
        XLabels(points)
    }
}

@Composable
private fun BarChart(points: List<ChartPoint>) {
    val measurer = rememberTextMeasurer()
    val max = (points.maxOfOrNull { it.value } ?: 0).coerceAtLeast(1)
    Column(Modifier.semantics { contentDescription = "Histórico: " + points.joinToString { "${it.label} ${it.value}" } }) {
        Canvas(Modifier.fillMaxWidth().height(170.dp)) {
            val top = 18.dp.toPx()
            val bottom = size.height
            for (g in 0..4) {
                val gy = bottom - (bottom - top) * g / 4f
                drawLine(Pal.line, Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1.dp.toPx())
            }
            if (points.isEmpty()) return@Canvas
            val step = size.width / points.size
            val barW = minOf(step * 0.45f, 18.dp.toPx())
            points.forEachIndexed { i, p ->
                if (p.value == 0) return@forEachIndexed
                val cx = step * i + step / 2
                val hgt = (bottom - top) * p.value / max
                drawRect(Pal.accent, Offset(cx - barW / 2, bottom - hgt), androidx.compose.ui.geometry.Size(barW, hgt))
                val layout = measurer.measure(p.value.toString(), TextStyle(color = Pal.accent, fontSize = 11.sp))
                drawText(layout, topLeft = Offset(cx - layout.size.width / 2f, bottom - hgt - layout.size.height - 2.dp.toPx()))
            }
        }
        XLabels(points)
    }
}

/** Grade de semanas (colunas) × dias (seg…dom), a mais recente à direita. */
@Composable
private fun Heatmap(days: List<DayMark>, numeric: Boolean, onTap: (DayMark) -> Unit) {
    val weeks = days.chunked(7)
    val scroll = rememberScrollState()
    LaunchedEffect(days.size) { scroll.scrollTo(scroll.maxValue) }
    Row {
        Row(Modifier.weight(1f).horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            weeks.forEachIndexed { wi, week ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    // Rótulo do mês na semana em que ele começa.
                    val first = LocalDate.parse(week.first().date)
                    val starts = wi == 0 || week.any { LocalDate.parse(it.date).dayOfMonth == 1 }
                    val labelDay = week.firstOrNull { LocalDate.parse(it.date).dayOfMonth == 1 }?.let { LocalDate.parse(it.date) } ?: first
                    Text(
                        if (starts) MONTHS_SHORT[labelDay.monthValue - 1] + "." + if (labelDay.monthValue == 1 || wi == 0) " ${labelDay.year}" else "" else "",
                        fontSize = 11.sp, color = Pal.muted, maxLines = 1, softWrap = false,
                        modifier = Modifier.width(30.dp).height(16.dp),
                    )
                    for (m in week) {
                        val day = LocalDate.parse(m.date).dayOfMonth
                        Box(
                            Modifier.size(30.dp).clip(RoundedCornerShape(6.dp)).background(if (m.hit) Pal.accent else Pal.raised)
                                .clickable(role = Role.Button) { onTap(m) }
                                .semantics { contentDescription = "${longDate(m.date)}: ${if (m.hit) "feito" else if (m.status == "skip") "pulado" else if (m.value != null) "${m.value}" else "vazio"}" },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (m.status == "skip") DayBox(m, numeric, 30.dp, text = day.toString())
                            else Text(day.toString(), fontSize = 12.sp, color = if (m.hit) Pal.onAccent else Pal.muted, fontWeight = if (m.hit) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
        Column(Modifier.padding(start = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Spacer(Modifier.height(16.dp))
            for (w in WD) Box(Modifier.height(30.dp), contentAlignment = Alignment.CenterStart) { Text("$w.", fontSize = 12.sp, color = Pal.muted) }
        }
    }
}

@Composable
private fun Streaks(runs: List<StreakRun>, periods: Boolean) {
    val max = runs.maxOf { it.length }.coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (r in runs) {
            val f = r.length.toFloat() / max
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.semantics {
                    contentDescription = "${r.length} ${if (periods) "períodos" else "dias"}, de ${longDate(r.start)} a ${longDate(r.end)}"
                },
            ) {
                Text(shortDate(r.start), fontSize = 12.sp, color = Pal.muted, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                BoxWithConstraints(Modifier.weight(1.2f).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.width(maxWidth * (0.25f + 0.75f * f)).height(24.dp).clip(RoundedCornerShape(3.dp))
                            .background(Pal.accent.copy(alpha = 0.3f + 0.7f * f)),
                        contentAlignment = Alignment.Center,
                    ) { Text("${r.length}", fontSize = 13.sp, color = if (f > 0.6f) Pal.onAccent else Pal.text) }
                }
                Text(shortDate(r.end), fontSize = 12.sp, color = Pal.muted, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** "24 nov. 2026" (cabe na coluna das sequências). */
private fun shortDate(iso: String): String {
    val d = LocalDate.parse(iso)
    return "${d.dayOfMonth} ${MONTHS_SHORT[d.monthValue - 1]}. ${d.year}"
}

/** Bolinhas por dia da semana × mês; o tamanho é a quantidade de marcas. */
@Composable
private fun Frequency(d: HabitDetail) {
    val cols = d.frequency
    val max = cols.maxOfOrNull { c -> c.counts.max() }?.coerceAtLeast(1) ?: 1
    Column(Modifier.semantics { contentDescription = "Frequência por dia da semana nos últimos 12 meses" }) {
        for (wd in 0 until 7) {
            Row(Modifier.height(30.dp), verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.weight(1f).height(30.dp)) {
                    drawLine(Pal.line, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = 1.dp.toPx())
                    val step = size.width / cols.size
                    cols.forEachIndexed { i, c ->
                        val n = c.counts[wd]
                        if (n == 0) return@forEachIndexed
                        val r = 2.dp.toPx() + 8.dp.toPx() * n / max
                        drawCircle(Pal.accent.copy(alpha = 0.55f + 0.45f * n / max), r, Offset(step * i + step / 2, size.height / 2))
                    }
                }
                Text("${WD[wd]}.", fontSize = 12.sp, color = Pal.muted, modifier = Modifier.width(40.dp).padding(start = 8.dp))
            }
        }
        Row(Modifier.padding(end = 40.dp)) { XLabels(cols.map { ChartPoint(it.label, 0, it.year) }) }
    }
}
