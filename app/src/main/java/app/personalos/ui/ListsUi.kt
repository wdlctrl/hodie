package app.personalos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import app.personalos.data.tasks.ItemInput
import app.personalos.data.tasks.TaskInput
import app.personalos.data.tasks.TaskLists
import app.personalos.data.tasks.TaskView
import kotlinx.coroutines.launch

private fun toBuy(l: TaskView) = l.subtasks.count { it.completedAt == null }

/** Sugestões para o que está sendo digitado: o último item depois da vírgula. */
internal fun suggestions(list: TaskView, draft: String): List<TaskView> {
    val q = Format.fold(draft.substringAfterLast(',').trim())
    if (q.isEmpty()) return emptyList()
    return list.history.filter { Format.fold(it.title).contains(q) }
        .sortedBy { !Format.fold(it.title).startsWith(q) }.take(6)
}

/** Aba "listas" de Tasks. */
internal fun LazyListScope.shoppingLists(lists: TaskLists, nav: Nav) {
    if (lists.lists.isEmpty()) item {
        Text(
            "nenhuma lista ainda. toque em + ou escreva \"c: leite, pão\" na Inbox; \"c farmácia: dipirona\" vai para outra lista.",
            color = Pal.muted, fontSize = 14.sp,
        )
    }
    items(lists.lists, key = { "list-${it.id}" }) { l ->
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    .clickable(role = Role.Button, onClickLabel = "Abrir a lista") { nav.push(Screen.ShoppingList(l.id)) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(l.title, fontSize = 16.sp, color = Pal.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                val n = toBuy(l)
                Text(if (n == 0) "VAZIA" else "$n A COMPRAR", style = mono(11, if (n == 0) Pal.box else Pal.faint))
            }
            Hairline()
        }
    }
}

/** Nome de uma lista nova. */
@Composable
internal fun NewListDialog(app: PersonalOsApp, onDismiss: () -> Unit, onCreated: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nova lista") },
        text = { Field("nome da lista", name, { name = it }) },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                scope.launch { onCreated(app.tasks.create(TaskInput(name, kind = "list")).id) }
            }) { Text("Criar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Uma lista: por comprar, comprados no fim, sugestões e o campo de adicionar embaixo, na zona do polegar. */
@Composable
fun ShoppingListScreen(app: PersonalOsApp, id: Long, nav: Nav) {
    BackHandler { nav.back() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lists by remember { app.tasks.observeLists() }.collectAsStateWithLifecycle(null)
    var draft by rememberSaveable { mutableStateOf("") }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TaskView?>(null) }
    var editingList by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val list = lists?.lists?.firstOrNull { it.id == id }
    LaunchedEffect(lists, list) { if (lists != null && list == null) nav.back() }
    if (list == null) return
    fun act(block: suspend () -> Unit) = scope.launch {
        error = try { block(); null } catch (e: BadInput) { e.message } catch (_: NoSuchElementException) { "Esse item não existe mais." }
    }
    val open = list.subtasks.filter { it.completedAt == null }
    val bought = list.subtasks.filter { it.completedAt != null }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = nav::back) { Text("‹", fontSize = 24.sp, color = Pal.text, modifier = Modifier.semantics { contentDescription = "Voltar" }) }
            Text("LISTAS", style = mono(11), modifier = Modifier.weight(1f))
            ConsoleButton("[editar]", onClickLabel = "Renomear ou apagar a lista") { editingList = true }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(20.dp, 0.dp, 20.dp, 24.dp)) {
            item(key = "head") {
                Column(Modifier.padding(bottom = 14.dp)) {
                    Text(list.title, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraLight, letterSpacing = (-0.8).sp, color = Pal.white)
                    Text(
                        "${open.size} A COMPRAR" + if (bought.isNotEmpty()) "  ·  ${bought.size} ${if (bought.size == 1) "COMPRADO" else "COMPRADOS"}" else "",
                        style = mono(11, if (open.isEmpty()) Pal.faint else Pal.accentLight), modifier = Modifier.padding(top = 6.dp),
                    )
                    Hairline(Modifier.padding(top = 14.dp))
                    if (list.subtasks.isEmpty()) Text(
                        "nada na lista. escreva embaixo: \"leite 2, pão\".",
                        color = Pal.muted, fontSize = 14.sp, modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
            items(open, key = { it.id }) { i ->
                ItemRow(app, i, { act { app.tasks.setDone(i.id, true) } }, { i.url?.let { openUrl(context, it) } }) { editing = i }
            }
            if (bought.isNotEmpty()) item(key = "bought") {
                Box(Modifier.padding(top = 14.dp)) {
                    ConsoleLabel("comprados  ·  ${bought.size}", "[limpar comprados]") { act { app.lists.clearBought(id) } }
                }
            }
            items(bought, key = { it.id }) { i ->
                ItemRow(app, i, { act { app.tasks.setDone(i.id, false) } }, { i.url?.let { openUrl(context, it) } }) { editing = i }
            }
            if (list.history.isNotEmpty()) {
                item(key = "history") {
                    Box(Modifier.padding(top = 14.dp)) {
                        ConsoleLabel("já usados  ·  ${list.history.size}", if (showHistory) "[esconder]" else "[mostrar]") { showHistory = !showHistory }
                    }
                }
                if (showHistory) items(list.history, key = { it.id }) { i ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).heightIn(min = 46.dp)
                                .clickable(role = Role.Button, onClickLabel = "Pôr na lista") { act { app.lists.setOnList(i.id, true) } },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("+", style = mono(14, Pal.accentLight), modifier = Modifier.padding(end = 12.dp))
                            Text(i.title, fontSize = 15.sp, color = Pal.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            i.quantity?.let { Text(it, style = mono(12), modifier = Modifier.padding(horizontal = 8.dp)) }
                        }
                        ConsoleButton("[×]", Pal.box, onClickLabel = "Esquecer ${i.title}") { act { app.tasks.delete(i.id) } }
                    }
                    Hairline()
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(Pal.panel)) {
            Hairline()
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                error?.let { Text(it, color = Pal.danger, fontSize = 13.sp) }
                val hints = suggestions(list, draft)
                if (hints.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (h in hints) Box(
                        Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(99.dp)).border(1.dp, Pal.border, RoundedCornerShape(99.dp))
                            .clickable(role = Role.Button, onClickLabel = "Pôr na lista") {
                                // Só a parte que virou sugestão sai do campo.
                                draft = draft.substringBeforeLast(',', "").let { if (it.isBlank()) "" else "$it, " }
                                act { app.lists.setOnList(h.id, true) }
                            }.padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(listOfNotNull(h.title, h.quantity).joinToString("  ·  "), fontSize = 14.sp, color = Pal.soft) }
                }
                Field("adicionar: leite 2, pão", draft, { draft = it; error = null }, onSubmit = {
                    val text = draft
                    if (text.isNotBlank()) act { app.lists.add(id, text); draft = "" }
                })
            }
        }
    }

    editing?.let { i ->
        ItemDialog(
            i, onDismiss = { editing = null },
            onSave = { input ->
                try { app.lists.edit(i.id, input); editing = null; null } catch (e: BadInput) { e.message }
            },
            onShelve = { editing = null; act { app.lists.setOnList(i.id, false) } },
            onDelete = { editing = null; act { app.tasks.delete(i.id) } },
        )
    }
    if (editingList) ListDialog(
        list, onDismiss = { editingList = false },
        onRename = { editingList = false; act { app.tasks.update(id, TaskInput(it)) } },
        onDelete = { editingList = false; act { app.tasks.delete(id) } },
    )
}

/** O quadrado marca, o nome edita, o ícone do site abre o link. */
@Composable
private fun ItemRow(app: PersonalOsApp, i: TaskView, onToggle: () -> Unit, onLink: () -> Unit, onEdit: () -> Unit) {
    val bought = i.completedAt != null
    Row(verticalAlignment = Alignment.CenterVertically) {
        CheckSquare(bought, (if (bought) "Desmarcar " else "Comprado: ") + i.title, onToggle)
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Editar", onClick = onEdit).padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                i.title, fontSize = 16.sp, color = if (bought) Pal.faint else Pal.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textDecoration = if (bought) TextDecoration.LineThrough else null, modifier = Modifier.weight(1f),
            )
            i.quantity?.let { Text(it, style = mono(13, if (bought) Pal.box else Pal.soft), modifier = Modifier.padding(start = 10.dp)) }
        }
        i.domain?.let { d ->
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = "Abrir $d", onClick = onLink)
                    .semantics { contentDescription = "Abrir $d" },
                contentAlignment = Alignment.Center,
            ) { SiteIcon(app, d) }
        }
    }
    Hairline()
}

@Composable
private fun ItemDialog(
    i: TaskView, onDismiss: () -> Unit, onSave: suspend (ItemInput) -> String?, onShelve: () -> Unit, onDelete: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember(i.id) { mutableStateOf(i.title) }
    var quantity by remember(i.id) { mutableStateOf(i.quantity.orEmpty()) }
    var url by remember(i.id) { mutableStateOf(i.url.orEmpty()) }
    var error by remember(i.id) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Item") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("nome", name, { name = it; error = null })
                Field("quantidade", quantity, { quantity = it; error = null })
                Field("link", url, { url = it; error = null })
                error?.let { Text(it, color = Pal.danger, fontSize = 13.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ConsoleButton("[tirar da lista]", onClickLabel = "Tirar da lista e guardar como sugestão", onClick = onShelve)
                    ConsoleButton("[apagar]", Pal.danger, onClickLabel = "Apagar de vez", onClick = onDelete)
                }
            }
        },
        confirmButton = { TextButton(onClick = { scope.launch { error = onSave(ItemInput(name, quantity, url)) } }) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun ListDialog(list: TaskView, onDismiss: () -> Unit, onRename: (String) -> Unit, onDelete: () -> Unit) {
    var name by remember(list.id) { mutableStateOf(list.title) }
    var confirming by remember(list.id) { mutableStateOf(false) }
    if (confirming) AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Apagar a lista \"${list.title}\"?") },
        text = { Text("Os itens e as sugestões dela somem de vez.") },
        confirmButton = { TextButton(onClick = onDelete) { Text("Apagar", color = Pal.danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    ) else AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lista") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Field("nome da lista", name, { name = it })
                ConsoleButton("[apagar lista]", Pal.danger) { confirming = true }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onRename(name) }) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
