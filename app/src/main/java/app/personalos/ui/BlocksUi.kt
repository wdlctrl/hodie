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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalos.PersonalOsApp
import app.personalos.data.blocks.BlockGoalDay
import app.personalos.data.blocks.BlockRuleView
import app.personalos.data.blocks.BlockSettings
import app.personalos.data.blocks.BlocksDay
import app.personalos.data.blocks.DayBlock
import app.personalos.data.blocks.GoalBump
import app.personalos.data.blocks.GoalInput
import app.personalos.data.blocks.RuleInput
import app.personalos.data.db.BlockRule
import app.personalos.data.tasks.TagView
import app.personalos.data.tasks.TaskLists
import app.personalos.data.tasks.TaskView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime

/** Blocos do dia, recarregados como a agenda: a cada minuto, ao voltar, quando o calendário, as regras ou as tarefas mudam. */
@Composable
fun rememberBlocks(app: PersonalOsApp, lists: TaskLists?): BlocksDay? {
    var pulse by remember { mutableIntStateOf(0) }
    val hidden by app.agenda.hidden.collectAsStateWithLifecycle()
    val version by app.blocks.version.collectAsStateWithLifecycle()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { pulse++ }
    LaunchedEffect(Unit) {
        while (true) { delay(60_000 - System.currentTimeMillis() % 60_000); pulse++ }
    }
    val day by produceState<BlocksDay?>(null, pulse, hidden, version, lists) {
        value = withContext(Dispatchers.IO) { runCatching { app.blocks.day() }.getOrNull() }
    }
    LaunchedEffect(day?.permission) {
        if (day?.permission == true) app.agenda.changes().collect { pulse++ }
    }
    return day
}

private fun minutesOf(hm: String): Int = hm.split(':').let { it[0].toInt() * 60 + it[1].toInt() }

private val KIND_LABEL = mapOf(
    BlockRule.KIND_WORK to "execução", BlockRule.KIND_STUDY to "estudo",
    BlockRule.KIND_PLAN to "planejar", BlockRule.KIND_ROUTINE to "rotina",
)

/** A Hoje por blocos: o bloco atual aberto, os próximos em linha, a rotina em cinza. */
@Composable
fun TodayBlocks(app: PersonalOsApp, nav: Nav, day: BlocksDay, lists: TaskLists, today: LocalDate) {
    var showPast by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val tasks = remember(lists) { (lists.overdue + lists.today).associateBy { it.id } }
    val past = day.blocks.filter { it.state == "past" }
    val rest = day.blocks.filter { it.state != "past" }

    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("dia  ·  ${day.blocks.size} ${if (day.blocks.size == 1) "bloco" else "blocos"}", Modifier.weight(1f))
            if (past.isNotEmpty()) ConsoleButton(
                if (showPast) "[esconder passados]" else if (past.size == 1) "[1 já passou]" else "[${past.size} já passaram]",
            ) { showPast = !showPast }
        }
        Hairline(Modifier.padding(top = 2.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val at = day.plannedAt
            Text(
                if (at != null) "PLANEJADO ÀS ${clockOf(at)}" else "DIA AINDA NÃO PLANEJADO",
                style = mono(11, if (at != null) Pal.faint else Pal.muted), modifier = Modifier.weight(1f),
            )
            ConsoleButton(if (at != null) "[replanejar]" else "[planejar o dia]", Pal.accentLight, onClickLabel = "Abrir o planejar") {
                nav.push(Screen.Plan)
            }
        }
        Hairline()
        for (e in day.allDay) {
            Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("DIA INTEIRO", style = mono(10, Pal.box), modifier = Modifier.width(76.dp))
                Box(Modifier.size(6.dp).clip(CircleShape).background(hexColor(e.color)))
                Text(e.title, fontSize = 14.sp, color = Pal.soft, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp))
            }
            Hairline()
        }
        if (day.blocks.isEmpty()) {
            Text("nada na agenda hoje.", color = Pal.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp))
        }
        if (showPast) for (b in past) BlockLine(app, nav, b, tasks, today, open == id(b)) { open = if (open == id(b)) null else id(b) }
        for (b in rest) {
            if (b.state == "now" && b.kind != BlockRule.KIND_ROUTINE) NowCard(app, nav, b, tasks, today)
            else BlockLine(app, nav, b, tasks, today, open == id(b)) { open = if (open == id(b)) null else id(b) }
        }
    }
}

private fun id(b: DayBlock) = "${b.eventId}@${b.start}"

internal fun hexColor(hex: String): Color =
    runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Pal.faint)

/** O bloco de agora, aberto: tempo que falta, metas e tarefas. */
@Composable
private fun NowCard(app: PersonalOsApp, nav: Nav, b: DayBlock, tasks: Map<Long, TaskView>, today: LocalDate) {
    val now = LocalTime.now().let { it.hour * 60 + it.minute }
    val s = minutesOf(b.start)
    val e = minutesOf(b.end)
    val frac = if (e > s) ((now - s).toFloat() / (e - s)).coerceIn(0f, 1f) else 0f
    val left = (e - now).coerceAtLeast(0)
    val shape = RoundedCornerShape(12.dp)
    Column(Modifier.padding(vertical = 10.dp).fillMaxWidth().clip(shape).background(Pal.card).border(1.dp, Pal.border, shape)) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(Pal.line)) {
            Box(Modifier.fillMaxWidth(frac).height(2.dp).background(Pal.accent))
        }
        Column(Modifier.padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 6.dp)) {
            Row(Modifier.fillMaxWidth().padding(end = 6.dp)) {
                Text("AGORA", style = mono(11, Pal.accentLight), modifier = Modifier.weight(1f))
                Text("${b.start}–${b.end}  ·  FALTA ${duration(left).uppercase()}", style = mono(11))
            }
            Text(
                b.title.lowercase(), fontWeight = FontWeight.Light, fontSize = 30.sp, letterSpacing = (-0.6).sp,
                color = Pal.white, modifier = Modifier.padding(top = 2.dp).semantics { heading() },
            )
            BlockBody(app, nav, b, tasks, today)
        }
    }
}

/** Uma linha da linha do dia; os de execução abrem ao toque. */
@Composable
private fun BlockLine(
    app: PersonalOsApp, nav: Nav, b: DayBlock, tasks: Map<Long, TaskView>, today: LocalDate,
    expanded: Boolean, onToggle: () -> Unit,
) {
    val routine = b.kind == BlockRule.KIND_ROUTINE
    val dim = b.state == "past"
    val mine = b.taskIds.mapNotNull(tasks::get)
    val books = if (b.kind == BlockRule.KIND_STUDY) reading(app) else emptyList()
    val sub = when {
        mine.isNotEmpty() -> mine.firstOrNull { it.completedAt == null }?.title ?: mine.first().title
        b.goals.isNotEmpty() -> b.goals.joinToString("  ·  ") { "${it.name} ${it.count}/${it.target}" }
        b.steps.isNotEmpty() -> b.steps.joinToString("  ·  ") { it.title }
        books.isNotEmpty() -> books.joinToString("  ·  ")
        b.state == "now" -> "agora"
        else -> null
    }
    val right = when {
        mine.isNotEmpty() -> "${mine.count { it.completedAt != null }}/${mine.size}"
        b.goals.isNotEmpty() -> if (b.goals.all { it.count >= it.target }) "✓" else "${b.goals.size} ${if (b.goals.size == 1) "META" else "METAS"}"
        b.kind == BlockRule.KIND_PLAN -> "[PLANEJAR]"
        else -> null
    }
    val canOpen = !routine && (mine.isNotEmpty() || b.goals.isNotEmpty() || b.steps.isNotEmpty())
    val isPlan = b.kind == BlockRule.KIND_PLAN
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .then(
                    if (isPlan) Modifier.clickable(onClickLabel = "Abrir o planejar") { nav.push(Screen.Plan) }
                    else if (canOpen) Modifier.clickable(onClickLabel = if (expanded) "fechar" else "abrir", onClick = onToggle) else Modifier,
                )
                .padding(vertical = 8.dp)
                .semantics(mergeDescendants = true) { contentDescription = "${b.start} a ${b.end}, ${b.title}" + (sub?.let { ", $it" } ?: "") },
            verticalAlignment = Alignment.Top,
        ) {
            Text(b.start, style = mono(11, if (b.state == "now") Pal.accentLight else Pal.faint), modifier = Modifier.width(52.dp).padding(top = 3.dp))
            Box(
                Modifier.padding(top = 6.dp, end = 12.dp).size(7.dp).clip(CircleShape)
                    .then(if (routine) Modifier.background(Pal.decor) else Modifier.border(1.5.dp, if (dim) Pal.box else Pal.muted, CircleShape)),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    b.title.lowercase(), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (routine || dim) Pal.faint else Pal.text,
                )
                if (sub != null && !expanded) Text(sub.uppercase(), style = mono(11), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            }
            if (right != null) Text(right, style = mono(11, Pal.muted), modifier = Modifier.padding(start = 10.dp, top = 3.dp))
        }
        if (expanded) Column(Modifier.padding(start = 52.dp, bottom = 6.dp)) { BlockBody(app, nav, b, tasks, today) }
        Hairline()
    }
}

@Composable
private fun reading(app: PersonalOsApp): List<String> {
    val shelf by remember { app.books.observeShelf() }.collectAsStateWithLifecycle(null)
    return shelf?.reading?.map { it.title.lowercase() }.orEmpty()
}

/** Metas com [+1] e tarefas do bloco; no estudo, o que está lendo. */
@Composable
private fun BlockBody(app: PersonalOsApp, nav: Nav, b: DayBlock, tasks: Map<Long, TaskView>, today: LocalDate) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    for (g in b.goals) GoalRow(g) { delta ->
        scope.launch {
            error = runCatching { withContext(Dispatchers.IO) { app.blocks.bump(GoalBump(g.id, b.start, delta)) } }.exceptionOrNull()?.message
        }
    }
    error?.let { Text(it, color = Pal.danger, fontSize = 13.sp) }
    for (t in b.taskIds.mapNotNull(tasks::get)) {
        TaskRow(t, today, app, showTags = false, onOpen = { nav.push(Screen.TaskForm(t.id)) })
    }
    if (b.steps.isNotEmpty()) {
        Text("PRÓXIMOS PASSOS", style = mono(10, Pal.faint), modifier = Modifier.padding(top = 8.dp))
        for (s in b.steps) {
            TaskRow(s, today, app, showTags = false, onOpen = { nav.push(Screen.TaskForm(s.id)) })
        }
    }
    if (b.kind == BlockRule.KIND_STUDY) {
        val books = reading(app)
        Text(
            if (books.isEmpty()) "nenhum livro em lendo." else books.joinToString("  ·  "),
            fontSize = 14.sp, color = Pal.muted, modifier = Modifier.padding(vertical = 8.dp),
        )
    }
    if (b.goals.isEmpty() && b.taskIds.isEmpty() && b.kind == BlockRule.KIND_WORK) {
        Text(
            if (b.tag != null) "nenhuma tarefa de #${b.tag.name} para hoje." else "sem metas nem contexto. ajuste em ajustes › blocos.",
            fontSize = 13.sp, color = Pal.faint, modifier = Modifier.padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun GoalRow(g: BlockGoalDay, onBump: (Int) -> Unit) {
    val hit = g.count >= g.target
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (g.target <= 10) Row(Modifier.padding(end = 4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (i in 0 until g.target) {
                val shape = RoundedCornerShape(2.dp)
                Box(Modifier.size(8.dp).clip(shape).then(if (i < g.count) Modifier.background(Pal.accent) else Modifier.border(1.dp, Pal.decor, shape)))
            }
        }
        Text(g.name, fontSize = 15.sp, color = if (hit) Pal.muted else Pal.text, modifier = Modifier.weight(1f).padding(start = 8.dp))
        Text("${g.count}/${g.target}", style = mono(11, if (hit) Pal.accentLight else Pal.text))
        ConsoleButton("[−]", Pal.box, onClickLabel = "Tirar um de ${g.name}") { onBump(-1) }
        ConsoleButton("[+1]", Pal.accentLight, onClickLabel = "Somar um em ${g.name}") { onBump(1) }
    }
}

// ---------- Ajustes › blocos ----------

/** Ajustes: entrada para a tela de blocos. */
@Composable
fun BlockSettingsEntry(nav: Nav) {
    Column(Modifier.padding(top = 36.dp)) {
        SectionTitle("agenda · blocos")
        Hairline(Modifier.padding(top = 6.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClickLabel = "Abrir blocos") { nav.push(Screen.BlockSettings) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("como cada evento vira bloco", fontSize = 15.sp, modifier = Modifier.weight(1f))
            Text("[abrir]", style = mono(11, Pal.muted))
        }
    }
}

@Composable
fun BlockSettingsScreen(app: PersonalOsApp, nav: Nav) {
    BackHandler { nav.back() }
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf<BlockSettings?>(null) }
    var tags by remember { mutableStateOf<List<TagView>>(emptyList()) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        settings = withContext(Dispatchers.IO) { app.blocks.settings() }
        tags = app.tasks.tags()
    }
    fun save(r: BlockRuleView, input: RuleInput) {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { app.blocks.setRule(r.key, input) } }
                .onSuccess { settings = it; error = null; tags = app.tasks.tags() }
                .onFailure { error = it.message }
        }
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp, 0.dp, 20.dp, 32.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ConsoleButton("[← ajustes]", onClickLabel = "Voltar") { nav.back() }
                Box(Modifier.weight(1f))
                Text("AGENDA › BLOCOS", style = mono(11))
            }
            Text(
                "blocos", fontWeight = FontWeight.ExtraLight, fontSize = 53.sp, letterSpacing = (-2.1).sp, lineHeight = 60.sp,
                color = Pal.white, modifier = Modifier.semantics { heading() },
            )
            Text(
                "cada evento da agenda vira um bloco pelo nome. o que não estiver marcado fica como rotina, só na linha do dia.",
                fontSize = 14.sp, color = Pal.muted, lineHeight = 20.sp, modifier = Modifier.padding(top = 8.dp),
            )
            error?.let { Text(it, color = Pal.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
        }
        val s = settings
        if (s == null) return@LazyColumn
        if (!s.permission) {
            item { Text("sem acesso ao calendário. permita na hoje, em [permitir].", fontSize = 14.sp, color = Pal.muted, modifier = Modifier.padding(top = 20.dp)) }
            return@LazyColumn
        }
        if (s.rules.isEmpty()) {
            item { Text("nenhum evento com hora nas últimas 4 semanas.", fontSize = 14.sp, color = Pal.muted, modifier = Modifier.padding(top = 20.dp)) }
        }
        val groups = listOf(
            "execução" to listOf(BlockRule.KIND_WORK),
            "especiais" to listOf(BlockRule.KIND_STUDY, BlockRule.KIND_PLAN),
            "rotina  ·  só na linha do dia" to listOf(BlockRule.KIND_ROUTINE),
        )
        for ((title, kinds) in groups) {
            val list = s.rules.filter { it.kind in kinds }
            if (list.isEmpty()) continue
            item(key = "h-$title") {
                SectionTitle(title, Modifier.padding(top = 28.dp, bottom = 6.dp))
                Hairline()
            }
            items(list, key = { it.key }) { r ->
                RuleRow(r, tags, open == r.key, onToggle = { open = if (open == r.key) null else r.key }, onSave = { save(r, it) })
            }
        }
    }
}

private fun inputOf(r: BlockRuleView) = RuleInput(r.name, r.kind, r.tag?.name, r.goals.map { GoalInput(it.id, it.name, it.target) })

@Composable
private fun RuleRow(r: BlockRuleView, tags: List<TagView>, expanded: Boolean, onToggle: () -> Unit, onSave: (RuleInput) -> Unit) {
    val routine = r.kind == BlockRule.KIND_ROUTINE
    val label = when (r.kind) {
        BlockRule.KIND_WORK -> listOfNotNull(
            r.tag?.let { "#${it.name}" },
            r.goals.size.takeIf { it > 0 }?.let { "$it ${if (it == 1) "meta" else "metas"}" },
        ).joinToString("  ·  ").ifEmpty { "execução" }
        BlockRule.KIND_STUDY -> "estudo  ·  #${r.tag?.name ?: "estudos"}"
        else -> KIND_LABEL[r.kind].orEmpty()
    }
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClickLabel = if (expanded) "fechar" else "editar", onClick = onToggle).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(r.name.lowercase(), fontSize = if (routine) 15.sp else 17.sp, color = if (routine) Pal.muted else Pal.text)
                if (r.seen > 0) Text("${r.seen}× NAS ÚLTIMAS SEMANAS", style = mono(10), modifier = Modifier.padding(top = 2.dp))
            }
            Text(label.uppercase(), style = mono(11, if (routine) Pal.box else Pal.accentLight))
        }
        if (expanded) RuleEditor(r, tags, onSave)
        Hairline()
    }
}

@Composable
private fun RuleEditor(r: BlockRuleView, tags: List<TagView>, onSave: (RuleInput) -> Unit) {
    val input = inputOf(r)
    var newGoal by remember(r.key) { mutableStateOf("") }
    Column(Modifier.padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("TIPO", style = mono(11))
        SegmentRow(
            listOf(BlockRule.KIND_ROUTINE to "rotina", BlockRule.KIND_WORK to "execução", BlockRule.KIND_STUDY to "estudo", BlockRule.KIND_PLAN to "planejar"),
            r.kind,
        ) { onSave(input.copy(kind = it)) }
        Text(
            when (r.kind) {
                BlockRule.KIND_WORK -> "mostra as tarefas do contexto e as metas de contagem."
                BlockRule.KIND_STUDY -> "mostra o que você está lendo e o próximo passo dos projetos e áreas do contexto."
                BlockRule.KIND_PLAN -> "a hora de planejar o dia (o modo planejar vem na próxima etapa)."
                else -> "só aparece na linha do dia, em cinza."
            },
            fontSize = 12.sp, color = Pal.muted,
        )
        if (r.kind == BlockRule.KIND_STUDY) {
            Text("CONTEXTO  ·  SEM ESCOLHA, VALE A #ESTUDOS", style = mono(11), modifier = Modifier.padding(top = 6.dp))
            ChipFlow {
                for (t in tags) TagChip(t.name, r.tag?.id == t.id) {
                    onSave(input.copy(tag = if (r.tag?.id == t.id) null else t.name))
                }
            }
        }
        if (r.kind == BlockRule.KIND_WORK) {
            Text("CONTEXTO  ·  TAREFAS COM ESTA TAG", style = mono(11), modifier = Modifier.padding(top = 6.dp))
            ChipFlow {
                for (t in tags) TagChip(t.name, r.tag?.id == t.id) {
                    onSave(input.copy(tag = if (r.tag?.id == t.id) null else t.name))
                }
            }
            if (tags.isEmpty()) Text("nenhuma tag ainda. crie uma numa tarefa (ex.: #gng).", fontSize = 12.sp, color = Pal.muted)

            Text("METAS  ·  CONTAGEM POR BLOCO", style = mono(11), modifier = Modifier.padding(top = 6.dp))
            r.goals.forEachIndexed { i, g ->
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(g.name, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    fun with(target: Int) = input.copy(goals = input.goals.mapIndexed { j, x -> if (j == i) x.copy(target = target) else x })
                    ConsoleButton("[−]", onClickLabel = "Diminuir alvo de ${g.name}") { if (g.target > 1) onSave(with(g.target - 1)) }
                    Text("${g.target}", style = mono(12, Pal.text), modifier = Modifier.padding(horizontal = 4.dp))
                    ConsoleButton("[+]", onClickLabel = "Aumentar alvo de ${g.name}") { if (g.target < 99) onSave(with(g.target + 1)) }
                    ConsoleButton("[tirar]", Pal.box, onClickLabel = "Tirar a meta ${g.name}") {
                        onSave(input.copy(goals = input.goals.filterIndexed { j, _ -> j != i }))
                    }
                }
            }
            Field("nova meta (ex.: fechar cards)", newGoal, { newGoal = it }, onSubmit = {
                if (newGoal.isNotBlank()) {
                    onSave(input.copy(goals = input.goals + GoalInput(name = newGoal.trim(), target = 3)))
                    newGoal = ""
                }
            })
            Text("começa com alvo 3; ajuste com [−] e [+].", fontSize = 12.sp, color = Pal.muted)
        }
    }
}
