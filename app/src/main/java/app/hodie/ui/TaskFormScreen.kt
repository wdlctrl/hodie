package app.hodie.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hodie.HodieApp
import app.hodie.data.tasks.BadInput
import app.hodie.data.tasks.Recurrence
import app.hodie.data.tasks.TaskInput
import app.hodie.data.tasks.TaskView
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Regra de repetição a partir da escolha do formulário, ancorada na data da tarefa. */
fun repeatRule(mode: String, due: LocalDate, custom: String?): String? = when (mode) {
    "daily" -> "FREQ=DAILY"
    "weekly" -> Recurrence(Recurrence.Freq.WEEKLY, byDay = setOf(due.dayOfWeek)).format()
    "monthly" -> "FREQ=MONTHLY;BYMONTHDAY=${due.dayOfMonth}"
    "custom" -> custom
    else -> null
}

fun repeatMode(rule: String?): String {
    val r = Recurrence.parse(rule) ?: return if (rule.isNullOrBlank()) "none" else "custom"
    return when {
        r.interval != 1 -> "custom"
        r.freq == Recurrence.Freq.DAILY -> "daily"
        r.freq == Recurrence.Freq.WEEKLY && r.byDay.size <= 1 -> "weekly"
        r.freq == Recurrence.Freq.MONTHLY -> "monthly"
        else -> "custom"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskFormScreen(app: HodieApp, screen: Screen.TaskForm, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    val scope = rememberCoroutineScope()
    val today = app.tasks.today()

    var loaded by remember { mutableStateOf(screen.id == null) }
    var task by remember { mutableStateOf<TaskView?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var title by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var due by remember { mutableStateOf<LocalDate?>(null) }
    var time by remember { mutableStateOf<String?>(null) }
    var remind by remember { mutableStateOf(false) }
    var repeat by remember { mutableStateOf("none") }
    var customRule by remember { mutableStateOf<String?>(null) }
    var priority by remember { mutableIntStateOf(0) }
    val tags = remember { mutableStateListOf<String>() }
    var allTags by remember { mutableStateOf(listOf<String>()) }
    var newTag by remember { mutableStateOf("") }
    val pendingSubs = remember { mutableStateListOf<String>() }
    val pendingFiles = remember { mutableStateListOf<PickedFile>() }
    /** Criada num salvar que falhou depois (num anexo): salvar de novo atualiza em vez de duplicar. */
    var createdId by remember { mutableStateOf<Long?>(null) }
    var saving by remember { mutableStateOf(false) }
    var newSub by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf(screen.kind ?: "task") }
    var client by remember { mutableStateOf("") }
    val isProject = kind != "task"

    LaunchedEffect(Unit) { allTags = app.tasks.tags().map { it.name } }
    LaunchedEffect(reload) {
        val id = screen.id ?: return@LaunchedEffect
        val t = app.tasks.get(id) ?: return@LaunchedEffect onDone()
        task = t
        if (!loaded) {
            title = t.title; notes = t.notes.orEmpty()
            due = t.dueDate?.let(LocalDate::parse); time = t.dueTime
            remind = t.remind; priority = t.priority
            repeat = repeatMode(t.recurrence); customRule = t.recurrence
            tags.clear(); tags.addAll(t.tags.map { it.name })
            kind = t.kind ?: "task"; client = t.client.orEmpty()
            loaded = true
        }
    }
    if (!loaded) return

    fun save() = scope.launch {
        val parent = task?.parentId ?: screen.parentId
        // Projeto: a data é o prazo; sem hora, aviso, repetição nem prioridade.
        val date = if (isProject) due else due ?: if (repeat != "none" || time != null) today else null
        val input = TaskInput(
            title = title, notes = notes, dueDate = date?.toString(), dueTime = if (isProject) null else time,
            priority = if (isProject) 0 else priority, remind = !isProject && remind,
            recurrence = if (isProject) null else date?.let { repeatRule(repeat, it, customRule) },
            tags = tags.toList(), parentId = parent,
            kind = if (parent == null) kind else null,
            client = if (parent == null) (if (isProject) client.trim() else "") else null,
        )
        if (saving) return@launch
        saving = true
        try {
            val id = screen.id ?: createdId
            val taskId = if (id == null) app.tasks.create(input).id.also { createdId = it } else id.also { app.tasks.update(it, input) }
            while (pendingSubs.isNotEmpty()) {
                app.tasks.create(TaskInput(pendingSubs.first(), parentId = taskId))
                pendingSubs.removeAt(0)
            }
            val failed = mutableListOf<String>()
            for (f in pendingFiles.toList()) {
                val e = attach(app, taskId, f)
                if (e == null) pendingFiles.remove(f) else failed += e
            }
            if (failed.isEmpty()) onDone()
            else error = "A tarefa foi salva, mas sem estes anexos:\n" + failed.joinToString("\n") + "\nTire-os da lista ou salve de novo."
        } catch (e: BadInput) {
            error = e.message
        } finally {
            saving = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDone) { Text("‹", fontSize = 24.sp, color = Pal.text, modifier = Modifier.semantics { contentDescription = "Voltar" }) }
            Text(
                when {
                    screen.id == null && screen.parentId != null -> "Novo passo"
                    screen.id == null -> when (kind) { "project" -> "Novo projeto"; "area" -> "Nova área"; else -> "Nova tarefa" }
                    else -> when (kind) { "project" -> "Projeto"; "area" -> "Área"; else -> "Tarefa" }
                },
                fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
            )
            Box(
                Modifier.height(40.dp).clip(RoundedCornerShape(10.dp)).background(Pal.accent)
                    .clickable(role = Role.Button) { save() }.padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Salvar", color = Pal.onAccent, fontWeight = FontWeight.SemiBold) }
        }
        HorizontalDivider(color = Pal.line)

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Field("Título", title, { title = it; error = null }, big = true)
            error?.let { Text(it, color = Pal.danger, fontSize = 13.sp) }

            if (task?.parentId == null && screen.parentId == null) {
                Labeled("Tipo") {
                    SegmentRow(listOf("task" to "Tarefa", "project" to "Projeto", "area" to "Área"), kind) { kind = it }
                    Text(
                        when (kind) {
                            "project" -> "Tem fim e mostra o progresso. O contexto vem das tags (ex.: gng): os passos herdam e entram nos blocos dele."
                            "area" -> "Contínua, sem %: teologia, filosofia. Os passos herdam as tags."
                            else -> "Uma tarefa solta (pode ter subtarefas)."
                        },
                        fontSize = 12.sp, color = Pal.muted, modifier = Modifier.padding(top = 6.dp),
                    )
                }
                if (isProject) Field("Cliente (opcional)", client, { client = it })
            }

            if (isProject) Labeled("Prazo") {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Segment(due?.let { Format.day(it, today) } ?: "Escolher data…", due != null, Modifier.weight(1f)) { pickDate = true }
                    Segment("Sem prazo", due == null, Modifier.weight(1f)) { due = null }
                }
            }

            if (!isProject) Labeled("Quando") {
                val tomorrow = today.plusDays(1)
                val mode = when (due) { null -> "sem"; today -> "hoje"; tomorrow -> "amanha"; else -> "outra" }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Segment("Hoje · ${Format.ddmm(today)}", mode == "hoje", Modifier.weight(1f)) { due = today }
                        Segment("Amanhã", mode == "amanha", Modifier.weight(1f)) { due = tomorrow }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Segment(if (mode == "outra") Format.day(due!!, today) else "Escolher data…", mode == "outra", Modifier.weight(1f)) { pickDate = true }
                        Segment("Sem data", mode == "sem", Modifier.weight(1f)) { due = null; remind = false; time = null }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Segment(time?.let { "às $it" } ?: "Sem hora", time != null, Modifier.weight(1f)) { pickTime = true }
                        if (time != null) TextButton(onClick = { time = null }) { Text("Tirar hora", color = Pal.muted) }
                    }
                }
            }

            // Avisar no dia
            val hasDate = due != null || time != null || repeat != "none"
            if (!isProject) Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.card)
                    .clickable(enabled = hasDate, role = Role.Switch) { remind = !remind }
                    .semantics { stateDescription = if (remind && hasDate) "ligado" else "desligado" }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Avisar no dia")
                    Text(
                        when {
                            !hasDate -> "precisa de uma data"
                            remind -> "notificação às " + (time ?: "09:00")
                            else -> "sem notificação"
                        },
                        fontSize = 12.sp, color = Pal.muted,
                    )
                }
                val on = remind && hasDate
                Box(Modifier.width(46.dp).height(28.dp).clip(RoundedCornerShape(99.dp)).background(if (on) Pal.accent else Pal.box)) {
                    Box(Modifier.padding(start = if (on) 21.dp else 3.dp, top = 3.dp).size(22.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color.White))
                }
            }

            if (!isProject) Labeled("Repetir") {
                val options = buildList {
                    add("none" to "Não"); add("daily" to "Diária"); add("weekly" to "Semanal"); add("monthly" to "Mensal")
                    if (repeat == "custom") add("custom" to "Outra")
                }
                SegmentRow(options, repeat) { repeat = it }
                val anchor = due ?: today
                val hint = when (repeat) {
                    "daily" -> "Todo dia. Ao concluir, cria a do dia seguinte."
                    "weekly" -> (if (anchor.dayOfWeek.value >= 6) "Todo " else "Toda ") + weekdayName(anchor) + ". Ao concluir, cria a da semana seguinte."
                    "monthly" -> "Todo dia ${anchor.dayOfMonth}. Ao concluir, cria a do mês seguinte (bom para contas)."
                    "custom" -> (Recurrence.parse(customRule)?.label() ?: "Regra importada: $customRule") + "."
                    else -> null
                }
                hint?.let { Text(it, fontSize = 12.sp, color = Pal.muted, modifier = Modifier.padding(top = 6.dp)) }
            }

            if (!isProject) Labeled("Prioridade") {
                PriorityPicker(priority) { priority = it }
            }

            Labeled("Tags") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipFlow {
                        for (name in (allTags + tags).distinctBy { it.lowercase() }) {
                            val on = tags.any { it.equals(name, ignoreCase = true) }
                            TagChip(name, on) { if (on) tags.removeAll { it.equals(name, true) } else tags.add(name) }
                        }
                    }
                    Field("Nova tag", newTag, { newTag = it }, onSubmit = {
                        val n = newTag.trim().removePrefix("#")
                        if (n.isNotEmpty() && tags.none { it.equals(n, true) }) tags.add(n)
                        newTag = ""
                    })
                }
            }

            Field("Notas", notes, { notes = it }, singleLine = false)

            AttachmentsSection(app, screen.id, task?.attachments.orEmpty(), pendingFiles) { reload++ }

            if (task?.parentId == null && screen.parentId == null) {
                val subs = task?.subtasks.orEmpty()
                Labeled((if (isProject) "Passos" else "Subtarefas") + if (subs.isNotEmpty()) " · ${subs.count { it.completedAt != null }} de ${subs.size}" else "") {
                    Column {
                        for (s in subs) {
                            val sd = s.completedAt != null
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CheckSquare(sd, (if (sd) "Reabrir " else "Concluir ") + s.title, size = 20.dp, onToggle = {
                                    scope.launch { app.tasks.setDone(s.id, !sd); reload++ }
                                })
                                Text(s.title, Modifier.weight(1f), color = if (sd) Pal.faint else Pal.text, textDecoration = if (sd) TextDecoration.LineThrough else null)
                                TextButton(onClick = { scope.launch { app.tasks.delete(s.id); reload++ } }) { Text("✕", color = Pal.muted, modifier = Modifier.semantics { contentDescription = "Apagar ${s.title}" }) }
                            }
                        }
                        for (s in pendingSubs) Text("• $s", color = Pal.soft, modifier = Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp))
                        Field(if (isProject) "Adicionar passo" else "Adicionar subtarefa", newSub, { newSub = it }, onSubmit = {
                            val s = newSub.trim()
                            if (s.isNotEmpty()) {
                                val id = screen.id
                                if (id == null) pendingSubs.add(s)
                                else scope.launch { app.tasks.create(TaskInput(s, parentId = id)); reload++ }
                            }
                            newSub = ""
                        })
                    }
                }
            }

            if (screen.id != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Box(
                        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                            .border(1.dp, androidx.compose.ui.graphics.Color(0xFF5A2E2E), RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button) { confirmDelete = true }.padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text("Excluir", color = Pal.danger) }
                }
            }
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (due ?: today).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { due = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancelar") } },
        ) { DatePicker(state) }
    }
    if (pickTime) {
        val (h, m) = (time ?: "09:00").split(':').map(String::toInt)
        val state = rememberTimePickerState(initialHour = h, initialMinute = m, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = {
                    time = "%02d:%02d".format(state.hour, state.minute)
                    if (due == null) due = today
                    pickTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancelar") } },
            text = { TimePicker(state) },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Excluir tarefa?") },
            text = { Text(if (task?.subtasks.isNullOrEmpty()) "\"$title\" some de vez." else "\"$title\" e ${if (isProject) "os passos" else "as subtarefas"} somem de vez.") },
            confirmButton = {
                TextButton(onClick = { scope.launch { app.tasks.delete(screen.id!!); confirmDelete = false; onDone() } }) {
                    Text("Excluir", color = Pal.danger)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

private fun weekdayName(d: LocalDate) =
    listOf("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo")[d.dayOfWeek.value - 1]

@Composable
internal fun Labeled(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, fontSize = 12.sp, color = Pal.muted)
        content()
    }
}

@Composable
internal fun Field(
    label: String, value: String, onChange: (String) -> Unit,
    big: Boolean = false, singleLine: Boolean = true, onSubmit: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (onSubmit == null) Text(label, fontSize = 12.sp, color = Pal.muted)
        Box(
            Modifier.fillMaxWidth().heightIn(min = if (singleLine) 48.dp else 96.dp)
                .clip(RoundedCornerShape(12.dp)).background(Pal.card).border(1.dp, Pal.border, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 13.dp),
        ) {
            if (value.isEmpty() && onSubmit != null) Text(label, color = Pal.faint, fontSize = 15.sp)
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = singleLine,
                textStyle = TextStyle(color = Pal.text, fontSize = if (big) 17.sp else 15.sp),
                cursorBrush = SolidColor(Pal.accent),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = if (onSubmit != null) ImeAction.Done else ImeAction.Default,
                ),
                keyboardActions = KeyboardActions(onDone = { onSubmit?.invoke() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            )
        }
    }
}

private val PRIORITY_LABELS = listOf("Nenhuma", "Baixa", "Média", "Alta", "Urgente")

/** Cinco opções com a cor de cada prioridade (é a cor que aparece na lista). */
@Composable
private fun PriorityPicker(value: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PRIORITY_LABELS.forEachIndexed { p, label ->
            val on = p == value
            val shape = RoundedCornerShape(12.dp)
            Column(
                Modifier.weight(1f).heightIn(min = 56.dp).clip(shape)
                    .then(if (on) Modifier.background(Pal.raised).border(1.5.dp, Pal.text, shape) else Modifier.background(Pal.card).border(1.dp, Pal.border, shape))
                    .clickable(role = Role.RadioButton) { onPick(p) }
                    .semantics { selected = on }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier.size(14.dp).clip(CircleShape)
                        .then(if (p == 0) Modifier.border(1.5.dp, Pal.box, CircleShape) else Modifier.background(priorityColor(p))),
                )
                Text(label, fontSize = 11.sp, color = if (on) Pal.text else Pal.muted, maxLines = 1)
            }
        }
    }
}
