package app.personalos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalos.PersonalOsApp
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.Material
import app.personalos.data.tasks.MaterialBookRequest
import app.personalos.data.tasks.MaterialLinkRequest
import app.personalos.data.tasks.TaskBoard
import app.personalos.data.tasks.TaskInput
import app.personalos.data.tasks.TaskLists
import app.personalos.data.tasks.TaskView
import kotlinx.coroutines.launch
import java.time.LocalDate

/** "2/5" num projeto; numa área, quantos passos abertos. */
internal fun projectCount(p: TaskView): String {
    val done = p.subtasks.count { it.completedAt != null }
    return if (p.kind == "area") "${p.subtasks.size - done}" else "$done/${p.subtasks.size}"
}

/** O contexto de um projeto é a primeira tag. */
internal fun contextOf(p: TaskView): String? = p.tags.firstOrNull()?.name

/** Hoje: os projetos ativos, cada um com o próximo passo. */
@Composable
fun TodayProjects(app: PersonalOsApp, nav: Nav, lists: TaskLists, today: LocalDate) {
    val scope = rememberCoroutineScope()
    val active = lists.projects.filter { it.completedAt == null && !it.later }
    if (active.isEmpty()) return
    Column {
        SectionTitle("projetos  ·  ${active.size} ${if (active.size == 1) "ativo" else "ativos"}")
        Hairline(Modifier.padding(top = 6.dp))
        for (p in active) {
            val next = TaskBoard.nextStep(p)
            Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 36.dp)
                        .clickable(role = Role.Button, onClickLabel = "Abrir o projeto") { nav.push(Screen.Project(p.id)) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(p.title, fontSize = 15.sp, color = Pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(listOfNotNull(p.client, projectCount(p).takeIf { p.kind != "area" }).joinToString("  ·  ").uppercase(), style = mono(11))
                }
                if (next != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 0.dp)) {
                        CheckSquare(false, "Concluir ${next.title}", size = 18.dp, onToggle = { scope.launch { app.tasks.setDone(next.id, true) } })
                        Text(
                            next.title, fontSize = 14.sp, color = Pal.soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).clickable { nav.push(Screen.TaskForm(next.id)) }.padding(vertical = 8.dp),
                        )
                        next.dueDate?.let { d ->
                            Text(
                                (if (d == today.toString()) "hoje" else Format.ddmm(LocalDate.parse(d))).uppercase(),
                                style = mono(11, if (next.overdue) Pal.late else Pal.faint),
                            )
                        }
                    }
                } else {
                    ConsoleButton("sem próximo passo  [definir]", onClickLabel = "Abrir o projeto") { nav.push(Screen.Project(p.id)) }
                }
            }
            Hairline()
        }
    }
}

/** Aba "projetos" de Tasks: contexto › cliente › projeto. */
internal fun androidx.compose.foundation.lazy.LazyListScope.projectTree(
    lists: TaskLists, nav: Nav, showClosed: Boolean, onToggleClosed: () -> Unit,
) {
    val open = lists.projects.filter { it.completedAt == null }
    val closed = lists.projects.filter { it.completedAt != null }
    if (lists.projects.isEmpty()) item {
        Text(
            "nenhum projeto ainda. um projeto junta os passos de uma entrega; o contexto vem da tag (ex.: gng) e os passos entram nos blocos dele.",
            color = Pal.muted, fontSize = 14.sp,
        )
    }
    val byContext = open.groupBy { contextOf(it) ?: "" }.toList()
        .sortedWith(compareBy({ it.first.isEmpty() }, { it.first.lowercase() }))
    for ((ctx, ps) in byContext) item(key = "ctx-$ctx") {
        Column {
            SectionTitle(ctx.ifEmpty { "sem contexto" })
            Hairline(Modifier.padding(top = 6.dp))
            val byClient = ps.groupBy { it.client.orEmpty() }.toList()
                .sortedWith(compareBy({ it.first.isNotEmpty() }, { it.first.lowercase() }))
            for ((client, cps) in byClient) {
                if (client.isNotEmpty()) Text(client, fontSize = 13.sp, color = Pal.muted, modifier = Modifier.padding(top = 10.dp))
                for (p in cps) ProjectLine(p, indent = client.isNotEmpty()) { nav.push(Screen.Project(p.id)) }
            }
        }
    }
    if (closed.isNotEmpty()) item(key = "closed") {
        Column {
            ConsoleLabel(
                "${closed.size} ${if (closed.size == 1) "concluído" else "concluídos"}",
                if (showClosed) "[esconder]" else "[mostrar]", onAction = onToggleClosed,
            )
            if (showClosed) for (p in closed) ProjectLine(p, indent = false) { nav.push(Screen.Project(p.id)) }
        }
    }
}

@Composable
private fun ProjectLine(p: TaskView, indent: Boolean, onOpen: () -> Unit) {
    val dim = p.later || p.completedAt != null
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Abrir", onClick = onOpen)
            .padding(start = if (indent) 14.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            p.title, fontSize = 15.sp, color = if (dim) Pal.faint else Pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textDecoration = if (p.completedAt != null) TextDecoration.LineThrough else null, modifier = Modifier.weight(1f),
        )
        Text((if (p.later && p.completedAt == null) "depois" else projectCount(p)).uppercase(), style = mono(11))
    }
}

/** Um projeto: passos a fazer (o primeiro é o próximo) por etapa, feitas, material, nota e ações. */
@Composable
fun ProjectScreen(app: PersonalOsApp, id: Long, nav: Nav) {
    BackHandler { nav.back() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lists by remember { app.tasks.observeLists() }.collectAsStateWithLifecycle(null)
    val material by remember(id) { app.material.observe(id) }.collectAsStateWithLifecycle(Material())
    var draft by rememberSaveable { mutableStateOf("") }
    /** Onde o campo de cima põe: "step" no fim, "stage" cria etapa, ou o id da etapa escolhida. */
    var target by rememberSaveable { mutableStateOf<Long?>(null) }
    var stageMode by rememberSaveable { mutableStateOf(false) }
    var arranging by rememberSaveable { mutableStateOf(false) }
    var showDone by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<TaskView?>(null) }
    var removingStage by remember { mutableStateOf<TaskView?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val p = lists?.projects?.firstOrNull { it.id == id }
    // Apagado (ou virou tarefa): volta.
    androidx.compose.runtime.LaunchedEffect(lists, p) { if (lists != null && p == null) nav.back() }
    if (p == null) return
    val today = app.tasks.today()
    val open = p.subtasks.filter { it.completedAt == null }
    val done = p.subtasks.filter { it.completedAt != null }
    val isArea = p.kind == "area"
    val closed = p.completedAt != null
    val targetStage = p.stages.firstOrNull { it.id == target }
    fun act(block: suspend () -> Unit) = scope.launch {
        error = try { block(); null } catch (e: BadInput) { e.message }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = nav::back) { Text("‹", fontSize = 24.sp, color = Pal.text, modifier = Modifier.semantics { contentDescription = "Voltar" }) }
            Text(listOfNotNull(contextOf(p) ?: "sem contexto", p.client).joinToString("  ›  ").uppercase(), style = mono(11), modifier = Modifier.weight(1f))
            ConsoleButton("[editar]", onClickLabel = "Editar o projeto") { nav.push(Screen.TaskForm(p.id)) }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(20.dp, 0.dp, 20.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                Column {
                    Text(
                        p.title, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraLight, letterSpacing = (-0.8).sp,
                        color = if (closed) Pal.box else Pal.white, textDecoration = if (closed) TextDecoration.LineThrough else null,
                    )
                    val meta = listOfNotNull(
                        if (isArea) "área" else "projeto",
                        if (isArea) "${open.size} ${if (open.size == 1) "aberta" else "abertas"}" else "${done.size}/${p.subtasks.size}",
                        p.stages.size.takeIf { it > 0 }?.let { "$it ${if (it == 1) "etapa" else "etapas"}" },
                        p.dueDate?.takeIf { !isArea }?.let { "prazo ${Format.ddmm(LocalDate.parse(it))}" },
                        "para depois".takeIf { p.later },
                        "concluído".takeIf { closed },
                    ).joinToString("  ·  ")
                    Text(meta.uppercase(), style = mono(11, if (p.later || closed) Pal.faint else Pal.accentLight), modifier = Modifier.padding(top = 6.dp))
                    if (!isArea && p.subtasks.isNotEmpty()) {
                        val frac = done.size.toFloat() / p.subtasks.size
                        Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(3.dp).background(Pal.line)) {
                            Box(Modifier.fillMaxWidth(frac).height(3.dp).background(Pal.accent))
                        }
                    }
                }
            }
            if (!closed) item {
                Column(Modifier.padding(top = 12.dp)) {
                    val label = when {
                        stageMode -> "nova etapa"
                        targetStage != null -> "novo passo em ${targetStage.title.lowercase()}"
                        else -> "novo passo em ${p.title.lowercase()}"
                    }
                    Field(label, draft, { draft = it; error = null }, onSubmit = {
                        val t = draft.trim()
                        if (t.isNotEmpty()) act {
                            if (stageMode) {
                                app.tasks.create(TaskInput(t, parentId = p.id, kind = "stage")); stageMode = false
                            } else app.tasks.create(TaskInput(t, parentId = p.id, stageId = targetStage?.id))
                            draft = ""
                        }
                    })
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (stageMode) ConsoleButton("[cancelar etapa]") { stageMode = false }
                        else ConsoleButton("[+ etapa]", onClickLabel = "Criar uma etapa") { stageMode = true; target = null }
                        if (targetStage != null && !stageMode) ConsoleButton("[no fim do projeto]") { target = null }
                        if (open.size + p.stages.size > 1) ConsoleButton(
                            if (arranging) "[pronto]" else "[organizar]", if (arranging) Pal.accentLight else Pal.muted,
                            onClickLabel = if (arranging) "Parar de organizar" else "Mudar a ordem dos passos e das etapas",
                        ) { arranging = !arranging }
                    }
                }
                error?.let { Text(it, color = Pal.danger, fontSize = 13.sp) }
            }
            item {
                Column(Modifier.padding(top = 14.dp)) {
                    SectionTitle("a fazer  ·  ${open.size}")
                    Hairline(Modifier.padding(top = 6.dp))
                    if (open.isEmpty() && p.stages.isEmpty()) Text(
                        if (p.subtasks.isEmpty()) "nenhum passo ainda. o primeiro vira o próximo passo." else "todos os passos feitos.",
                        color = Pal.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp),
                    )
                    val next = open.firstOrNull()?.id
                    // A ordem do projeto: os passos antes da primeira etapa, depois cada etapa com os dela.
                    val rows = buildList<TaskView> {
                        addAll(open.filter { it.stageId == null })
                        for (st in p.stages) { add(st); addAll(open.filter { it.stageId == st.id }) }
                    }
                    for (r in rows) {
                        if (r.kind == "stage") {
                            val mine = p.subtasks.filter { it.stageId == r.id }
                            StageHeader(
                                r, mine.count { it.completedAt != null }, mine.size, chosen = target == r.id, arranging = arranging,
                                onPick = { target = if (target == r.id) null else r.id; stageMode = false },
                                onMove = { d -> act { app.tasks.move(r.id, d) } },
                                onRename = { renaming = r },
                                onRemove = { removingStage = r },
                            )
                        } else Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                TaskRow(r, today, app, showTags = false, showProject = false, onOpen = { nav.push(Screen.TaskForm(r.id)) })
                                if (r.id == next && !p.later && !arranging) Text("PRÓXIMO", style = mono(10, Pal.accentLight), modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp))
                            }
                            if (arranging) MoveButtons(r.title) { d -> act { app.tasks.move(r.id, d) } }
                        }
                        Hairline()
                    }
                }
            }
            if (done.isNotEmpty()) item {
                Column(Modifier.padding(top = 10.dp)) {
                    ConsoleLabel("feitas  ·  ${done.size}", if (showDone) "[esconder]" else "[mostrar]") { showDone = !showDone }
                    if (showDone) for (s in done) { TaskRow(s, today, app, showTags = false, showProject = false, onOpen = { nav.push(Screen.TaskForm(s.id)) }); Hairline() }
                }
            }
            item {
                Column(Modifier.padding(top = 18.dp)) {
                    ConsoleLabel("material  ·  ${material.links.size + material.books.size}", "[+ ligar]") { picking = true }
                    Hairline(Modifier.padding(top = 6.dp))
                    if (material.links.isEmpty() && material.books.isEmpty()) Text(
                        "nada ligado. ligue links e livros de consulta deste ${if (isArea) "área" else "projeto"}.",
                        fontSize = 14.sp, color = Pal.muted, modifier = Modifier.padding(vertical = 10.dp),
                    )
                    for (l in material.links) MaterialRow(
                        icon = { SiteIcon(app, l.domain) }, title = l.title ?: l.url, sub = l.domain,
                        openLabel = "Abrir o link", onOpen = { openUrl(context, l.url) },
                        onRemove = { act { app.material.removeLink(p.id, l.id) } },
                    )
                    for (b in material.books) MaterialRow(
                        icon = { Text("LIVRO", style = mono(9, Pal.faint)) }, title = b.title,
                        sub = listOfNotNull(b.author, BOOK_STATUS[b.status]).joinToString("  ·  "),
                        openLabel = "Abrir o livro", onOpen = { nav.push(Screen.BookForm(b.id)) },
                        onRemove = { act { app.material.removeBook(p.id, b.id) } },
                    )
                }
            }
            item {
                Column(Modifier.padding(top = 18.dp)) {
                    SectionTitle("nota")
                    Hairline(Modifier.padding(top = 6.dp))
                    Text(p.notes ?: "sem nota.", fontSize = 14.sp, lineHeight = 21.sp, color = Pal.muted, modifier = Modifier.padding(vertical = 10.dp))
                    if (p.tags.isNotEmpty()) Text(p.tags.joinToString(" ") { "#${it.name}" }.uppercase(), style = mono(11))
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        if (!closed) ConsoleButton(if (p.later) "[voltar para ativos]" else "[deixar para depois]") {
                            scope.launch { app.tasks.setLater(p.id, !p.later) }
                        }
                        ConsoleButton(
                            if (closed) "[reabrir]" else if (isArea) "[encerrar área]" else "[concluir projeto]",
                            if (!closed && open.isEmpty()) Pal.accentLight else Pal.muted,
                        ) { scope.launch { app.tasks.setDone(p.id, !closed) } }
                    }
                }
            }
        }
    }

    renaming?.let { st ->
        var name by remember(st.id) { mutableStateOf(st.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Renomear etapa") },
            text = { Field("nome da etapa", name, { name = it }) },
            confirmButton = {
                TextButton(onClick = {
                    val n = name.trim()
                    renaming = null
                    if (n.isNotEmpty()) act { app.tasks.update(st.id, TaskInput(n)) }
                }) { Text("Salvar") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancelar") } },
        )
    }
    removingStage?.let { st ->
        AlertDialog(
            onDismissRequest = { removingStage = null },
            title = { Text("Tirar a etapa \"${st.title}\"?") },
            text = { Text("Só a etapa sai. Os passos dela continuam no projeto, junto da etapa de cima.") },
            confirmButton = {
                TextButton(onClick = { removingStage = null; act { app.tasks.delete(st.id) } }) { Text("Tirar", color = Pal.danger) }
            },
            dismissButton = { TextButton(onClick = { removingStage = null }) { Text("Cancelar") } },
        )
    }
    if (picking) MaterialPicker(app, p, material, onDismiss = { picking = false }) { block -> act(block) }
}

private val BOOK_STATUS = mapOf("reading" to "lendo", "queue" to "próximo", "finished" to "lido", "abandoned" to "abandonado")

@Composable
private fun StageHeader(
    st: TaskView, done: Int, total: Int, chosen: Boolean, arranging: Boolean,
    onPick: () -> Unit, onMove: (Int) -> Unit, onRename: () -> Unit, onRemove: () -> Unit,
) {
    val complete = total > 0 && done == total
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(top = 10.dp)
            .then(if (arranging) Modifier else Modifier.clickable(onClickLabel = if (chosen) "Parar de pôr passos aqui" else "Pôr os passos novos nesta etapa", onClick = onPick)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (if (complete) "✓ " else "") + st.title.uppercase(), style = mono(11, if (chosen) Pal.accentLight else if (complete) Pal.faint else Pal.soft, FontWeight.Medium),
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (arranging) {
            ConsoleButton("[renomear]", onClickLabel = "Renomear ${st.title}", onClick = onRename)
            ConsoleButton("[tirar]", Pal.box, onClickLabel = "Tirar a etapa ${st.title}", onClick = onRemove)
            MoveButtons(st.title, onMove)
        } else Text(if (chosen) "PASSOS NOVOS AQUI" else "$done/$total", style = mono(11, if (chosen) Pal.accentLight else Pal.faint))
    }
}

@Composable
private fun MoveButtons(title: String, onMove: (Int) -> Unit) {
    Row {
        ConsoleButton("[↑]", onClickLabel = "Subir $title") { onMove(-1) }
        ConsoleButton("[↓]", onClickLabel = "Descer $title") { onMove(1) }
    }
}

@Composable
private fun MaterialRow(
    icon: @Composable () -> Unit, title: String, sub: String,
    openLabel: String, onOpen: () -> Unit, onRemove: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = openLabel, onClick = onOpen).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(40.dp)) { icon() }
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, color = Pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sub.isNotEmpty()) Text(sub.uppercase(), style = mono(11), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            }
        }
        ConsoleButton("[×]", Pal.box, onClickLabel = "Desligar $title", onClick = onRemove)
    }
    Hairline()
}

/** Ligar material: um endereço novo, ou buscar entre os links e livros salvos. */
@Composable
private fun MaterialPicker(
    app: PersonalOsApp, p: TaskView, current: Material,
    onDismiss: () -> Unit, run: (suspend () -> Unit) -> Unit,
) {
    var q by rememberSaveable { mutableStateOf("") }
    val board by remember { app.links.observeBoard() }.collectAsStateWithLifecycle(null)
    val shelf by remember { app.books.observeShelf() }.collectAsStateWithLifecycle(null)
    val query = q.trim()
    val isUrl = query.startsWith("http://") || query.startsWith("https://") || Regex("^[\\w-]+(\\.[\\w-]+)+(/.*)?$").matches(query)
    val norm = Format.fold(query)
    val linkedL = current.links.mapTo(HashSet()) { it.id }
    val linkedB = current.books.mapTo(HashSet()) { it.id }
    val links = board?.let { it.unread + it.archived }.orEmpty()
        .filter { it.id !in linkedL && (norm.isEmpty() || Format.fold(it.title.orEmpty() + " " + it.url).contains(norm)) }.take(8)
    val books = shelf?.let { it.reading + it.queue + it.finished }.orEmpty()
        .filter { it.id !in linkedB && (norm.isEmpty() || Format.fold(it.title + " " + it.author.orEmpty()).contains(norm)) }.take(8)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ligar a ${p.title}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Field("buscar ou colar um endereço", q, { q = it })
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (isUrl) item {
                        PickRow("salvar e ligar", query) {
                            onDismiss(); run { app.material.addLink(p.id, MaterialLinkRequest(url = query)) }
                        }
                    }
                    if (books.isNotEmpty()) item { SectionTitle("livros", Modifier.padding(top = 10.dp)) }
                    for (b in books) item(key = "b${b.id}") {
                        PickRow(b.title, b.author.orEmpty()) { onDismiss(); run { app.material.addBook(p.id, MaterialBookRequest(b.id)) } }
                    }
                    if (links.isNotEmpty()) item { SectionTitle("links", Modifier.padding(top = 10.dp)) }
                    for (l in links) item(key = "l${l.id}") {
                        PickRow(l.title ?: l.url, l.domain) { onDismiss(); run { app.material.addLink(p.id, MaterialLinkRequest(linkId = l.id)) } }
                    }
                    if (!isUrl && books.isEmpty() && links.isEmpty()) item {
                        Text("nada encontrado.", fontSize = 14.sp, color = Pal.muted, modifier = Modifier.padding(vertical = 10.dp))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Fechar") } },
    )
}

@Composable
private fun PickRow(title: String, sub: String, onPick: () -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Ligar", onClick = onPick).padding(vertical = 8.dp)) {
        Text(title, fontSize = 15.sp, color = Pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub.isNotEmpty()) Text(sub.uppercase(), style = mono(10), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
