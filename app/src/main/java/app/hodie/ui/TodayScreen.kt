package app.hodie.ui

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hodie.HodieApp
import app.hodie.data.db.Capture
import app.hodie.data.inbox.CaptureResult
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import app.hodie.data.inbox.InboxItem
import app.hodie.data.tasks.BadInput
import app.hodie.data.tasks.TaskView
import app.hodie.server.ServerService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

val MODULE_LABEL = linkedMapOf(
    Capture.MODULE_TASK to "Tasks", Capture.MODULE_BOOK to "Livros",
    Capture.MODULE_LINK to "Links", Capture.MODULE_HABIT to "Hábitos",
    Capture.MODULE_LIST to "Listas",
)

/** "sex 04/12 · 10:00", "sem data · Backlog", "Frank Herbert"… */
fun inboxDetail(item: InboxItem, today: LocalDate): String = when (item.module) {
    Capture.MODULE_TASK -> listOfNotNull(
        item.title,
        item.dueDate?.let { Format.day(LocalDate.parse(it), today) } ?: "sem data · Backlog",
        item.dueTime,
        item.recurrenceLabel?.let { "↻ " + it.replaceFirstChar(Char::lowercase) },
        "avisa".takeIf { item.remind },
    ).joinToString(" · ")
    Capture.MODULE_BOOK -> item.author ?: "na fila de leitura"
    Capture.MODULE_HABIT -> "novo hábito diário"
    Capture.MODULE_LIST -> listOfNotNull(item.list ?: "lista padrão", item.title.ifEmpty { null }).joinToString(" · ")
    else -> item.domain.orEmpty()
}

@Composable
fun TodayScreen(app: HodieApp, nav: Nav) {
    val scope = rememberCoroutineScope()
    val lists by remember { app.tasks.observeLists() }.collectAsStateWithLifecycle(null)
    val today = app.tasks.today()
    var text by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<CaptureResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val preview = remember(text) { app.inbox.preview(text) }

    fun submit() {
        if (text.isBlank()) return
        scope.launch {
            try {
                saved = app.inbox.capture(text, Capture.ORIGIN_APP)
                text = ""
                error = null
            } catch (e: BadInput) {
                error = e.message
            }
        }
    }

    // Vindo do widget de captura: foco no campo, com o teclado aberto.
    val captureFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val open by app.openRequest.collectAsStateWithLifecycle()
    LaunchedEffect(open) {
        if (open == "capture") {
            delay(150)
            runCatching { captureFocus.requestFocus() }
            keyboard?.show()
            app.openRequest.value = null
        }
    }

    val habitBoard by remember { app.habits.observeBoard() }.collectAsStateWithLifecycle(null)
    val blocksDay = rememberBlocks(app, lists)

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp, 4.dp, 20.dp, 24.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                item {
                    Column {
                        Text(Format.longDate(today), fontWeight = FontWeight.Light, fontSize = 22.sp, letterSpacing = (-0.2).sp)
                        val l = lists
                        val hs = habitBoard?.habits?.filter { it.showToday }.orEmpty()
                        if (l != null) {
                            val n = l.overdue.size + l.today.count { it.completedAt == null }
                            val parts = listOfNotNull(
                                "$n ${if (n == 1) "tarefa" else "tarefas"}",
                                hs.takeIf { it.isNotEmpty() }?.let { "${it.count { h -> h.doneToday }}/${it.size} hábitos" },
                            )
                            Text(parts.joinToString("  ·  ").uppercase(), style = mono(11), modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
                val l = lists
                val blocks = if (l != null) blocksDay else null
                val byBlocks = blocks != null && blocks.permission && blocks.configured
                // Enquanto os blocos carregam, nada; sem regras (ou sem permissão), a agenda simples.
                if (byBlocks && l != null) item { TodayBlocks(app, nav, blocks!!, l, today) } else if (blocks != null) item { TodayAgenda(app) }
                if (l != null) {
                    val inBlocks = if (byBlocks) blocks!!.blocks.flatMapTo(HashSet()) { it.taskIds } else emptySet()
                    val items = (l.overdue + l.today).filter { it.id !in inBlocks }
                    if (!byBlocks || items.isNotEmpty()) item {
                        Column {
                            val late = items.count { it.overdue }
                            SectionTitle(
                                if (byBlocks) "sem bloco  ·  ${items.size}" + if (late > 0) "  ·  $late ${if (late == 1) "atrasada" else "atrasadas"}" else "" else lateTitle(late),
                                color = if (late > 0) Pal.late else Pal.faint,
                            )
                            Hairline(Modifier.padding(top = 6.dp))
                            if (items.isEmpty()) {
                                Text("nada para hoje.", color = Pal.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 14.dp))
                            }
                            for (t in items) {
                                TaskRow(t, today, app, showTags = false, onOpen = { nav.push(Screen.TaskForm(t.id)) })
                                Hairline()
                            }
                        }
                    }
                }
                if (l != null) item { TodayProjects(app, nav, l, today) }
                item { TodayHabits(app, nav) }
                item { TodayReading(app, nav) }
            }

            saved?.let { s ->
                CaptureToast(
                    s, today,
                    onMove = { module -> scope.launch { saved = runCatching { app.inbox.move(s.captureId, module) }.getOrElse { e -> error = e.message; s } } },
                    onClose = { saved = null },
                    modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
                )
            }
        }
        // Captura embaixo, na zona do polegar.
        Column(Modifier.fillMaxWidth().background(Pal.panel)) {
            Hairline()
            Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                CaptureField(
                    text = text,
                    onText = { text = it; error = null },
                    onSubmit = ::submit,
                    hint = error ?: preview?.let { "→ ${MODULE_LABEL[it.module]} · ${inboxDetail(it, today)}" },
                    isError = error != null,
                    focus = captureFocus,
                )
            }
        }
    }
}

private fun lateTitle(late: Int): String = when {
    late == 0 -> "tarefas"
    late == 1 -> "tarefas  ·  1 atrasada"
    else -> "tarefas  ·  $late atrasadas"
}

@Composable
fun CaptureField(
    text: String, onText: (String) -> Unit, onSubmit: () -> Unit, hint: String?, isError: Boolean,
    focus: FocusRequester? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(10.dp)).background(Pal.field)
                .border(1.dp, Pal.border, RoundedCornerShape(10.dp))
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(">", style = mono(14, Pal.accent), modifier = Modifier.padding(end = 10.dp))
            Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
                if (text.isEmpty()) Text("capturar tarefa, link, l: livro, h: hábito, c: compras", style = mono(14, Pal.box), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    value = text,
                    onValueChange = onText,
                    singleLine = true,
                    textStyle = mono(14, Pal.text),
                    cursorBrush = SolidColor(Pal.accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSubmit() }),
                    modifier = Modifier.fillMaxWidth()
                        .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                        .semantics { contentDescription = "Capturar" },
                )
            }
            if (text.isNotBlank()) ConsoleButton("[salvar]", Pal.accentLight, onClickLabel = "Salvar captura", onClick = onSubmit)
        }
        if (hint != null) {
            Text(hint, style = mono(11, if (isError) Pal.danger else Pal.faint), modifier = Modifier.padding(start = 4.dp))
        }
    }
}

@Composable
internal fun CaptureToast(
    s: CaptureResult, today: LocalDate,
    onMove: (String) -> Unit, onClose: () -> Unit, modifier: Modifier,
) {
    var picking by remember(s.captureId) { mutableStateOf(false) }
    LaunchedEffect(s, picking) {
        if (!picking) { delay(6_000); onClose() }
    }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pal.panel).border(1.dp, Pal.border, RoundedCornerShape(12.dp))
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Salvo em ${MODULE_LABEL[s.item.module]} · ${inboxDetail(s.item, today)}",
                color = Pal.text, fontSize = 14.sp, modifier = Modifier.weight(1f),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            ConsoleButton("[alterar]", Pal.accentLight) { picking = !picking }
            ConsoleButton("[×]", onClickLabel = "Fechar") { onClose() }
        }
        AnimatedVisibility(picking) {
            Row(Modifier.fillMaxWidth().padding(end = 10.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((id, label) in MODULE_LABEL) {
                    val on = id == s.item.module
                    Box(
                        Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                            .then(if (on) Modifier.background(Pal.text) else Modifier.border(1.dp, Pal.border, RoundedCornerShape(10.dp)))
                            .clickable(role = Role.Button) { picking = false; onMove(id) },
                        contentAlignment = Alignment.Center,
                    ) { Text(label.lowercase(), fontSize = 13.sp, color = if (on) Pal.bg else Pal.muted) }
                }
            }
        }
    }
}

/** Linha de tarefa: concluir, título (abre o formulário), prioridade, quando, tags e subtarefas. */
@Composable
fun TaskRow(
    t: TaskView, today: LocalDate, app: HodieApp,
    showTags: Boolean = true, doneMeta: Boolean = false, showProject: Boolean = true, onOpen: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val done = t.completedAt != null
    var expanded by remember(t.id) { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            val prio = if (t.priority > 0 && !done) ", prioridade ${Format.PRIORITY[t.priority]}" else ""
            CheckSquare(
                done, (if (done) "Reabrir " else "Concluir ") + t.title + prio,
                color = if (done) Pal.box else priorityColor(t.priority),
                onToggle = { scope.launch { app.tasks.setDone(t.id, !done) } },
            )
            Column(
                Modifier.weight(1f).clickable(onClick = onOpen).padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    t.title, fontSize = 15.sp, lineHeight = 20.sp,
                    color = if (done) Pal.faint else Pal.text,
                    textDecoration = if (done) TextDecoration.LineThrough else null,
                )
                val base = if (doneMeta && t.completedAt != null) Format.doneMeta(t.completedAt, today) else Format.taskMeta(t, today)
                val meta = listOfNotNull(t.project?.takeIf { showProject }?.let { "› $it" }, base.ifEmpty { null }).joinToString(" · ")
                val tags = if (showTags) t.tags else emptyList()
                val icons = t.attachments.isNotEmpty() || (!done && (t.recurrence != null || t.remind))
                if (meta.isNotEmpty() || tags.isNotEmpty() || icons) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        val metaColor = if (t.overdue && !done) Pal.late else Pal.muted
                        if (meta.isNotEmpty()) {
                            Text(meta, fontSize = 12.sp, color = metaColor, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        }
                        if (!done && t.recurrence != null) {
                            Box(Modifier.semantics { contentDescription = "repete: " + (t.recurrenceLabel ?: "") }) { RepeatIcon(metaColor) }
                        }
                        if (!done && t.remind) {
                            Box(Modifier.semantics { contentDescription = "com aviso" }) { BellIcon(metaColor) }
                        }
                        if (t.attachments.isNotEmpty()) {
                            Box(Modifier.semantics { contentDescription = "com anexo" }) { ClipIcon(metaColor) }
                        }
                        for (tag in tags) Text("#${tag.name}", fontSize = 12.sp, color = Pal.muted)
                    }
                }
            }
            if (t.subtasks.isNotEmpty()) {
                val n = t.subtasks.count { it.completedAt != null }
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.semantics {
                    contentDescription = (if (expanded) "Esconder" else "Mostrar") + " subtarefas de ${t.title}, $n de ${t.subtasks.size} feitas"
                }) { Text("$n/${t.subtasks.size} ${if (expanded) "▴" else "▾"}", color = Pal.muted, fontSize = 13.sp) }
            }
        }
        if (expanded) {
            Column(Modifier.padding(start = 36.dp)) {
                for (s in t.subtasks) {
                    val sd = s.completedAt != null
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CheckSquare(sd, (if (sd) "Reabrir " else "Concluir ") + s.title, size = 18.dp, onToggle = {
                            scope.launch { app.tasks.setDone(s.id, !sd) }
                        })
                        Text(
                            s.title, fontSize = 14.sp,
                            color = if (sd) Pal.faint else Pal.soft,
                            textDecoration = if (sd) TextDecoration.LineThrough else null,
                        )
                    }
                }
            }
        }
    }
}
