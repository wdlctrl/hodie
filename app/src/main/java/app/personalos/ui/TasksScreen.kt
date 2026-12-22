package app.personalos.ui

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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalos.PersonalOsApp
import app.personalos.data.tasks.TaskLists
import app.personalos.data.tasks.TaskView
import java.time.LocalDate

private val TABS = listOf("hoje" to "Hoje", "prox" to "Próximos", "backlog" to "Backlog", "projetos" to "Projetos", "listas" to "Listas", "feitas" to "Concluídas")

/** Grupos de uma aba, na ordem em que aparecem. */
fun taskGroups(l: TaskLists, tab: String, today: LocalDate): List<Pair<String, List<TaskView>>> = when (tab) {
    "hoje" -> listOf("Atrasadas" to l.overdue, "Hoje" to l.today).filter { it.second.isNotEmpty() }
    "prox" -> l.upcoming.groupBy { Format.upcomingGroup(LocalDate.parse(it.dueDate!!), today) }.toList()
    "backlog" -> if (l.backlog.isEmpty()) emptyList() else listOf("Sem data" to l.backlog)
    else -> l.done.groupBy { Format.doneGroup(it.completedAt!!, today) }.toList()
}

fun tabCount(l: TaskLists, tab: String) = when (tab) {
    "hoje" -> l.overdue.size + l.today.count { it.completedAt == null }
    "prox" -> l.upcoming.size
    "backlog" -> l.backlog.size
    "projetos" -> l.projects.count { it.completedAt == null && !it.later }
    "listas" -> l.lists.sumOf { s -> s.subtasks.count { it.completedAt == null } }
    else -> l.done.size
}

@Composable
fun TasksScreen(app: PersonalOsApp, nav: Nav) {
    val lists by remember { app.tasks.observeLists() }.collectAsStateWithLifecycle(null)
    var tab by rememberSaveable { mutableStateOf("hoje") }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var showClosed by rememberSaveable { mutableStateOf(false) }
    var newList by rememberSaveable { mutableStateOf(false) }
    val today = app.tasks.today()
    val l = lists

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp, 8.dp, 20.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (l != null) {
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((id, label) in TABS) {
                            val on = tab == id
                            Box(
                                Modifier.height(40.dp).clip(RoundedCornerShape(99.dp))
                                    .then(if (on) Modifier.background(Pal.text) else Modifier.background(Pal.card).border(1.dp, Pal.border, RoundedCornerShape(99.dp)))
                                    .clickable(role = Role.Tab) { tab = id }
                                    .semantics { selected = on }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$label ${tabCount(l, id)}", fontSize = 14.sp,
                                    color = if (on) Pal.bg else Pal.soft,
                                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
                if (tab == "projetos") {
                    projectTree(l, nav, showClosed) { showClosed = !showClosed }
                    return@LazyColumn
                }
                if (tab == "listas") {
                    shoppingLists(l, nav)
                    return@LazyColumn
                }
                val all = l.overdue + l.today + l.upcoming + l.backlog + l.done
                val tagNames = all.flatMap { it.tags }.map { it.name }.distinct().sortedBy { it.lowercase() }
                if (tagNames.isNotEmpty()) item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (name in tagNames) TagChip(name, tag == name) { tag = if (tag == name) null else name }
                    }
                }
                val groups = taskGroups(l, tab, today)
                    .map { (title, items) -> title to items.filter { t -> tag == null || t.tags.any { it.name == tag } } }
                    .filter { it.second.isNotEmpty() }
                if (groups.isEmpty()) item {
                    Text(if (tag != null) "Nada com essa tag nesta lista." else "Lista vazia.", color = Pal.muted)
                }
                for ((title, items) in groups) {
                    item(key = "g-$tab-$title") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionTitle(title, color = if (title == "Atrasadas") Pal.late else Pal.muted)
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.card).padding(vertical = 4.dp)) {
                                for (t in items) TaskRow(t, today, app, doneMeta = tab == "feitas", onOpen = { nav.push(Screen.TaskForm(t.id)) })
                            }
                        }
                    }
                }
            }
        }
        Box(
            Modifier.align(Alignment.BottomEnd).padding(16.dp).size(56.dp)
                .clip(RoundedCornerShape(14.dp)).background(Pal.accent)
                .clickable(role = Role.Button) {
                    when (tab) {
                        "listas" -> newList = true
                        "projetos" -> nav.push(Screen.TaskForm(kind = "project"))
                        else -> nav.push(Screen.TaskForm())
                    }
                }
                .semantics { contentDescription = when (tab) { "listas" -> "Nova lista"; "projetos" -> "Novo projeto"; else -> "Nova tarefa" } },
            contentAlignment = Alignment.Center,
        ) { Text("+", fontSize = 28.sp, color = Pal.onAccent) }
    }
    if (newList) NewListDialog(app, onDismiss = { newList = false }) { id -> newList = false; nav.push(Screen.ShoppingList(id)) }
}
