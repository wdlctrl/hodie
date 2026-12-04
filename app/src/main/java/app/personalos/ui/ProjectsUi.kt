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
import androidx.compose.foundation.lazy.LazyColumn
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

/** Um projeto: passos a fazer (o primeiro é o próximo), feitas, nota e ações. */
@Composable
fun ProjectScreen(app: PersonalOsApp, id: Long, nav: Nav) {
    BackHandler { nav.back() }
    val scope = rememberCoroutineScope()
    val lists by remember { app.tasks.observeLists() }.collectAsStateWithLifecycle(null)
    var draft by rememberSaveable { mutableStateOf("") }
    var showDone by rememberSaveable { mutableStateOf(false) }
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
                Box(Modifier.padding(top = 12.dp)) {
                    Field("novo passo em ${p.title.lowercase()}", draft, { draft = it; error = null }, onSubmit = {
                        val t = draft.trim()
                        if (t.isNotEmpty()) scope.launch {
                            try { app.tasks.create(TaskInput(t, parentId = p.id)); draft = "" } catch (e: BadInput) { error = e.message }
                        }
                    })
                }
                error?.let { Text(it, color = Pal.danger, fontSize = 13.sp) }
            }
            item {
                Column(Modifier.padding(top = 14.dp)) {
                    SectionTitle("a fazer  ·  ${open.size}")
                    Hairline(Modifier.padding(top = 6.dp))
                    if (open.isEmpty()) Text(
                        if (p.subtasks.isEmpty()) "nenhum passo ainda. o primeiro vira o próximo passo." else "todos os passos feitos.",
                        color = Pal.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp),
                    )
                    open.forEachIndexed { i, s ->
                        Box {
                            TaskRow(s, today, app, showTags = false, showProject = false, onOpen = { nav.push(Screen.TaskForm(s.id)) })
                            if (i == 0 && !p.later) Text("PRÓXIMO", style = mono(10, Pal.accentLight), modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp))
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
}
