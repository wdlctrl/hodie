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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalos.PersonalOsApp
import app.personalos.data.blocks.PlanBlock
import app.personalos.data.blocks.PlanDay
import app.personalos.data.blocks.PlanDone
import app.personalos.data.blocks.PlanGoalRequest
import app.personalos.data.blocks.PlanItem
import app.personalos.data.blocks.PlanNewTask
import app.personalos.data.blocks.PlanTaskRequest
import app.personalos.data.db.BlockRule
import app.personalos.data.tasks.TaskView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val HM = DateTimeFormatter.ofPattern("HH:mm")
internal fun clockOf(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(HM)

/** Planejar o dia: põe as tarefas nos blocos, acerta o alvo das metas e fecha o dia. */
@Composable
fun PlanScreen(app: PersonalOsApp, nav: Nav) {
    BackHandler { nav.back() }
    val scope = rememberCoroutineScope()
    val version by app.blocks.version.collectAsStateWithLifecycle()
    var plan by remember { mutableStateOf<PlanDay?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    LaunchedEffect(version) {
        runCatching { withContext(Dispatchers.IO) { app.plan.day() } }
            .onSuccess { plan = it }.onFailure { error = it.message }
    }
    fun run(block: suspend () -> PlanDay) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { block() } }
                .onSuccess { plan = it; error = null }
                .onFailure { error = it.message }
        }
    }
    fun act(id: Long, action: String, start: String? = null) { open = null; run { app.plan.task(PlanTaskRequest(id, action, start)) } }

    val today = app.tasks.today()
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(20.dp, 0.dp, 20.dp, 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    ConsoleButton("[← hoje]", onClickLabel = "Voltar") { nav.back() }
                    Box(Modifier.weight(1f))
                    Text(clockOf(System.currentTimeMillis()), style = mono(11))
                }
                Text(
                    "planejar", fontWeight = FontWeight.ExtraLight, fontSize = 53.sp, letterSpacing = (-2.1).sp, lineHeight = 60.sp,
                    color = Pal.white, modifier = Modifier.semantics { heading() },
                )
                Text(Format.longDate(today), fontWeight = FontWeight.Light, fontSize = 22.sp, modifier = Modifier.padding(top = 4.dp))
                error?.let { Text(it, color = Pal.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            }
            val p = plan ?: return@LazyColumn
            if (!p.permission) {
                item { Text("sem acesso ao calendário. permita na hoje, em [permitir].", color = Pal.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 20.dp)) }
                return@LazyColumn
            }
            if (p.blocks.isEmpty()) {
                item {
                    Text(
                        "nenhum bloco de execução ou estudo pela frente hoje. marque os tipos em ajustes › blocos.",
                        color = Pal.muted, fontSize = 14.sp, modifier = Modifier.padding(top = 20.dp),
                    )
                }
            }

            val groups = listOf(
                Triple("yesterday", "de ontem", Pal.late),
                Triple("today", "para hoje", Pal.faint),
                Triple("context", "sem data, do contexto", Pal.faint),
            )
            for ((g, title, color) in groups) {
                val list = p.pending.filter { it.group == g }
                if (list.isEmpty()) continue
                item(key = "g-$g") {
                    SectionTitle("$title  ·  ${list.size}", Modifier.padding(top = 26.dp, bottom = 6.dp), color)
                    Hairline()
                }
                items(list, key = { "p-${it.task.id}" }) { item ->
                    PendingRow(item, p.blocks, today, open == item.task.id, onToggle = { open = if (open == item.task.id) null else item.task.id }, onAct = ::act)
                }
            }

            item(key = "blocks") {
                SectionTitle("blocos de hoje  ·  ${p.blocks.size}", Modifier.padding(top = 30.dp, bottom = 6.dp))
                Hairline()
            }
            items(p.blocks, key = { "b-${it.start}" }) { b ->
                PlanBlockCard(
                    b,
                    onTarget = { goalId, target -> run { app.plan.goal(PlanGoalRequest(goalId, b.start, target)) } },
                    onRemove = { act(it, "unplan") },
                    onNew = { title -> run { app.plan.newTask(PlanNewTask(title, b.start)) } },
                )
            }
            if (p.loose.isNotEmpty()) {
                item(key = "loose") {
                    SectionTitle("hoje, sem bloco  ·  ${p.loose.size}", Modifier.padding(top = 26.dp, bottom = 6.dp))
                    Hairline()
                }
                items(p.loose, key = { "l-${it.id}" }) { t ->
                    PlannedTask(t) { act(t.id, "unplan") }
                }
            }
            if (p.routine.isNotEmpty()) item(key = "routine") {
                Text(
                    ("rotina  ·  " + p.routine.joinToString("  ·  ")).uppercase(), style = mono(11, Pal.box),
                    modifier = Modifier.padding(top = 26.dp),
                )
            }
        }

        val p = plan
        if (p != null && p.permission) {
            Column(Modifier.fillMaxWidth().background(Pal.panel)) {
                Hairline()
                Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    val goals = p.blocks.sumOf { it.goals.size }
                    val inBlocks = p.blocks.sumOf { it.tasks.size }
                    val left = p.pending.count { it.group != "context" }
                    Column(Modifier.weight(1f)) {
                        Text("$goals ${if (goals == 1) "META" else "METAS"}  ·  $inBlocks EM BLOCOS  ·  ${p.loose.size} SEM BLOCO", style = mono(11, Pal.muted))
                        if (left > 0) Text("$left SEM LUGAR", style = mono(11, Pal.late), modifier = Modifier.padding(top = 2.dp))
                        else if (p.plannedAt != null) Text("PLANEJADO ÀS ${clockOf(p.plannedAt)}", style = mono(11), modifier = Modifier.padding(top = 2.dp))
                    }
                    Box(
                        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(8.dp)).background(Pal.accent)
                            .clickable(role = Role.Button, onClickLabel = "Fechar o dia planejado") {
                                scope.launch {
                                    runCatching { withContext(Dispatchers.IO) { app.plan.done(PlanDone()) } }
                                        .onSuccess { nav.back() }.onFailure { error = it.message }
                                }
                            }
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("[dia planejado]", style = mono(12, Pal.onAccent)) }
                }
            }
        }
    }
}

private fun blockName(b: PlanBlock) = "${b.start} ${b.title.lowercase()}"

@Composable
private fun PendingRow(
    item: PlanItem, blocks: List<PlanBlock>, today: LocalDate, expanded: Boolean,
    onToggle: () -> Unit, onAct: (Long, String, String?) -> Unit,
) {
    val t = item.task
    val meta = listOfNotNull(
        t.project?.let { "› $it" },
        when (item.wasAt) { null -> null; "" -> "estava sem bloco"; else -> "estava em ${item.wasAt}" },
        Format.taskMeta(t, today).ifEmpty { null },
        t.tags.joinToString(" ") { "#${it.name}" }.ifEmpty { null },
    ).joinToString("  ·  ")
    val suggested = blocks.firstOrNull { it.start == item.suggest }
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClickLabel = if (expanded) "fechar" else "escolher onde", onClick = onToggle).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(t.title, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (meta.isNotEmpty()) Text(meta, fontSize = 12.sp, color = if (t.overdue) Pal.late else Pal.faint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
            if (!expanded && suggested != null) ConsoleButton("[→ ${suggested.start}]", Pal.accentLight, onClickLabel = "Pôr em ${blockName(suggested)}") {
                onAct(t.id, "block", suggested.start)
            }
        }
        if (expanded) {
            ChipFlow {
                val ordered = listOfNotNull(suggested) + blocks.filter { it != suggested }
                for (b in ordered) ActionChip("→ ${blockName(b)}", b == suggested) { onAct(t.id, "block", b.start) }
                ActionChip("hoje sem bloco") { onAct(t.id, "today", null) }
                ActionChip("amanhã") { onAct(t.id, "tomorrow", null) }
                if (item.group != "context") ActionChip("voltar p/ lista") { onAct(t.id, "backlog", null) }
            }
            Box(Modifier.padding(bottom = 10.dp))
        }
        Hairline()
    }
}

@Composable
private fun ActionChip(label: String, accent: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier.heightIn(min = 40.dp).clip(shape).border(1.dp, if (accent) Pal.accentLight else Pal.border, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = mono(12, if (accent) Pal.accentLight else Pal.muted)) }
}

@Composable
private fun PlanBlockCard(b: PlanBlock, onTarget: (Long, Int) -> Unit, onRemove: (Long) -> Unit, onNew: (String) -> Unit) {
    var text by remember(b.start) { mutableStateOf("") }
    Column(Modifier.padding(top = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${b.start}–${b.end}", style = mono(11), modifier = Modifier.padding(end = 12.dp))
            Text(b.title.lowercase(), fontSize = 18.sp, fontWeight = FontWeight.Light, modifier = Modifier.weight(1f))
            Text(
                listOfNotNull(
                    b.tag?.let { "#${it.name}" } ?: if (b.kind == BlockRule.KIND_STUDY) "estudo" else null,
                    "${b.tasks.size} ${if (b.tasks.size == 1) "tarefa" else "tarefas"}".takeIf { b.tasks.isNotEmpty() },
                ).joinToString("  ·  ").uppercase(),
                style = mono(11, Pal.box),
            )
        }
        Column(Modifier.padding(start = 12.dp, top = 4.dp)) {
            for (g in b.goals) {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("META", style = mono(10, Pal.box), modifier = Modifier.padding(end = 10.dp))
                    Text(g.name, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    ConsoleButton("[−]", onClickLabel = "Diminuir o alvo de ${g.name} hoje") { if (g.target > 1) onTarget(g.id, g.target - 1) }
                    Text("${g.target}", style = mono(12, Pal.text), modifier = Modifier.padding(horizontal = 4.dp))
                    ConsoleButton("[+]", onClickLabel = "Aumentar o alvo de ${g.name} hoje") { if (g.target < 99) onTarget(g.id, g.target + 1) }
                }
            }
            for (t in b.tasks) PlannedTask(t) { onRemove(t.id) }
            if (b.kind == BlockRule.KIND_WORK) {
                Box(Modifier.padding(top = 6.dp)) {
                    Field(
                        "nova tarefa em ${b.title.lowercase()}…", text, { text = it },
                        onSubmit = { if (text.isNotBlank()) { onNew(text.trim()); text = "" } },
                    )
                }
            }
        }
        Hairline(Modifier.padding(top = 12.dp))
    }
}

@Composable
private fun PlannedTask(t: TaskView, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            t.title, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            color = if (t.completedAt != null) Pal.faint else Pal.text, modifier = Modifier.weight(1f),
        )
        ConsoleButton("[tirar]", Pal.box, onClickLabel = "Tirar ${t.title} do plano") { onRemove() }
    }
}
