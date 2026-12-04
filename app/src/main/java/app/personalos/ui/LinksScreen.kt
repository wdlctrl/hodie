package app.personalos.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalos.PersonalOsApp
import app.personalos.data.db.Link
import app.personalos.data.links.LinkInput
import app.personalos.data.links.LinkView
import app.personalos.data.tasks.BadInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

// ---------------- ícone do site ----------------

private val iconCache = object : LruCache<String, Bitmap>(4 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

/** Ícone do site (cache por domínio) ou a inicial do domínio num quadrado. */
@Composable
fun SiteIcon(app: PersonalOsApp, domain: String, size: Dp = 20.dp) {
    // Reconsulta quando o enriquecedor salva ícones novos.
    val version by app.favicons.version.collectAsStateWithLifecycle()
    val bmp by produceState(iconCache.get(domain), domain, version) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                app.favicons.file(domain)?.let { BitmapFactory.decodeFile(it.path) }?.also { iconCache.put(domain, it) }
            }
        }
    }
    val img = bmp
    val shape = RoundedCornerShape(5.dp)
    if (img != null) {
        Image(img.asImageBitmap(), contentDescription = null, modifier = Modifier.size(size).clip(shape))
    } else {
        Box(Modifier.size(size).clip(shape).background(Pal.raised), contentAlignment = Alignment.Center) {
            Text(domain.take(1).uppercase(), fontSize = (size.value * 0.55f).sp, color = Pal.soft, fontWeight = FontWeight.SemiBold)
        }
    }
}

fun openUrl(context: Context, url: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
}

private fun savedLabel(ms: Long, app: PersonalOsApp): String {
    val today = app.links.today()
    val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    return when (d) {
        today -> "hoje"
        today.minusDays(1) -> "ontem"
        else -> Format.shortDate(d.toString(), today)
    }
}

// ---------------- lista ----------------

@Composable
fun LinksScreen(app: PersonalOsApp, nav: Nav) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val board by remember { app.links.observeBoard() }.collectAsStateWithLifecycle(null)
    var tab by rememberSaveable { mutableStateOf(Link.STATUS_UNREAD) }
    var query by rememberSaveable { mutableStateOf("") }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    val b = board ?: return
    val base = if (tab == Link.STATUS_UNREAD) b.unread else b.archived
    val tagNames = (b.unread + b.archived).flatMap { it.tags.map { t -> t.name } }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
    val q = query.trim().lowercase()
    val list = base.filter { l ->
        (tag == null || l.tags.any { it.name.equals(tag, true) }) &&
            (q.isEmpty() || listOfNotNull(l.title, l.domain, l.url, l.description).any { it.lowercase().contains(q) } ||
                l.tags.any { it.name.lowercase().contains(q) })
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ConsoleLabel("${b.unread.size} ${if (b.unread.size == 1) "não lido" else "não lidos"}", "[novo link]") { nav.push(Screen.LinkDetail()) }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((id, label, n) in listOf(Triple(Link.STATUS_UNREAD, "Não lidos", b.unread.size), Triple(Link.STATUS_ARCHIVED, "Arquivados", b.archived.size))) {
                    val on = tab == id
                    Box(
                        Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                            .then(if (on) Modifier.background(Pal.text) else Modifier.background(Pal.card).border(1.dp, Pal.border, RoundedCornerShape(12.dp)))
                            .clickable(role = Role.Tab) { tab = id }
                            .semantics { selected = on },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("$label · $n", fontSize = 14.sp, color = if (on) Pal.bg else Pal.soft, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(Pal.card)
                        .border(1.dp, Pal.border, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    if (query.isEmpty()) Text("Buscar título, site ou tag", color = Pal.faint, fontSize = 15.sp)
                    BasicTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        textStyle = TextStyle(color = Pal.text, fontSize = 15.sp), cursorBrush = SolidColor(Pal.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Buscar links" },
                    )
                }
                if (tagNames.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (n in tagNames) TagChip(n, tag.equals(n, true)) { tag = if (tag.equals(n, true)) null else n }
                    }
                }
            }
        }
        if (list.isEmpty()) {
            item {
                Text(
                    when {
                        q.isNotEmpty() || tag != null -> "Nada encontrado."
                        tab == Link.STATUS_UNREAD -> "Nenhum link por ler. Compartilhe um link para o hodie, cole uma URL na Inbox ou importe o CSV do Deepr pelo painel."
                        else -> "Nenhum link arquivado."
                    },
                    color = Pal.muted,
                )
            }
        } else {
            item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.card)) {
                    list.forEachIndexed { i, l ->
                        if (i > 0) HorizontalDivider(color = Pal.line)
                        LinkRow(
                            app, l,
                            onOpen = { nav.push(Screen.LinkDetail(l.id)) },
                            onArchive = { scope.launch { app.links.setArchived(l.id, l.status == Link.STATUS_UNREAD) } },
                            onVisit = { openUrl(context, l.url) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LinkRow(app: PersonalOsApp, l: LinkView, onOpen: () -> Unit, onArchive: () -> Unit, onVisit: () -> Unit) {
    val unread = l.status == Link.STATUS_UNREAD
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f)
                .combinedClickable(
                    role = Role.Button, onClickLabel = "detalhes", onClick = onOpen,
                    onLongClickLabel = "abrir no navegador", onLongClick = onVisit,
                )
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.padding(top = 1.dp)) { SiteIcon(app, l.domain) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    l.title ?: l.domain, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    lineHeight = 20.sp, color = if (unread) Pal.text else Pal.muted,
                )
                Text(
                    (listOf(l.domain, savedLabel(l.createdAt, app)) + l.tags.map { "#" + it.name }).joinToString(" · "),
                    fontSize = 12.sp, color = Pal.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            Modifier.size(48.dp).clickable(role = Role.Button, onClickLabel = if (unread) "arquivar" else "voltar para não lidos", onClick = onArchive)
                .semantics { contentDescription = (if (unread) "Arquivar " else "Desarquivar ") + (l.title ?: l.domain) },
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(6.dp)
            Box(
                Modifier.size(22.dp).clip(shape).then(if (unread) Modifier.border(1.5.dp, Pal.box, shape) else Modifier.background(Pal.accent)),
                contentAlignment = Alignment.Center,
            ) { if (!unread) Text("✓", fontSize = 13.sp, color = Pal.onAccent, fontWeight = FontWeight.Bold) }
        }
    }
}

// ---------------- detalhe / novo ----------------

private val ORIGIN = mapOf(
    "share" to "Compartilhar do Android", "app" to "Inbox do app", "web" to "Inbox do painel", "deepr" to "Importado do Deepr",
)

@Composable
fun LinkDetailScreen(app: PersonalOsApp, screen: Screen.LinkDetail, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var link by remember { mutableStateOf<LinkView?>(null) }
    var loaded by remember { mutableStateOf(screen.id == null) }
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(Link.STATUS_UNREAD) }
    val tags = remember { mutableStateListOf<String>() }
    var allTags by remember { mutableStateOf(listOf<String>()) }
    var newTag by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { allTags = app.links.tags().map { it.name } }
    LaunchedEffect(Unit) {
        val id = screen.id ?: return@LaunchedEffect
        val l = app.links.get(id) ?: return@LaunchedEffect onDone()
        link = l
        url = l.url; title = l.title.orEmpty(); notes = l.description.orEmpty(); status = l.status
        tags.clear(); tags.addAll(l.tags.map { it.name })
        loaded = true
    }
    if (!loaded) return

    fun save() = scope.launch {
        val input = LinkInput(url = url, title = title, description = notes, status = status, tags = tags.toList())
        try {
            screen.id?.let { app.links.update(it, input) } ?: app.links.create(input)
            onDone()
        } catch (e: BadInput) {
            error = e.message
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDone) { Text("‹", fontSize = 24.sp, color = Pal.text, modifier = Modifier.semantics { contentDescription = "Voltar" }) }
            Text(if (screen.id == null) "Novo link" else "Link", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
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
            val l = link
            if (l != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SiteIcon(app, l.domain, 40.dp)
                    Column(Modifier.weight(1f)) {
                        Text(l.title ?: l.domain, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 23.sp)
                        Text(l.domain, fontSize = 13.sp, color = Pal.muted)
                    }
                }
                Text(l.url, fontSize = 13.sp, color = Pal.accent, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton("Abrir", primary = true, Modifier.weight(1f)) {
                        if (!openUrl(context, l.url)) error = "Nenhum navegador para abrir."
                    }
                    ActionButton(if (copied) "Copiado" else "Copiar", primary = false, Modifier.weight(1f)) {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText(l.title ?: l.domain, l.url))
                        copied = true
                    }
                    ActionButton("Enviar", primary = false, Modifier.weight(1f)) {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, l.url).putExtra(Intent.EXTRA_SUBJECT, l.title ?: l.domain)
                        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
            error?.let { Text(it, color = Pal.danger, fontSize = 13.sp) }

            if (l == null) UrlField(url) { url = it; error = null }
            Field("Título", title, { title = it; error = null })
            if (l == null) Text("Em branco, o título vem da página quando houver rede.", fontSize = 12.sp, color = Pal.muted)
            Field("Notas", notes, { notes = it }, singleLine = false)

            Labeled("Tags") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChipFlow {
                        for (name in (allTags + tags).distinctBy { it.lowercase() }) {
                            val on = tags.any { it.equals(name, true) }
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
            Labeled("Situação") {
                SegmentRow(listOf(Link.STATUS_UNREAD to "Não lido", Link.STATUS_ARCHIVED to "Arquivado"), status) { status = it }
            }

            if (l != null) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pal.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Fact("Salvo em", java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy, HH:mm")
                        .format(Instant.ofEpochMilli(l.createdAt).atZone(ZoneId.systemDefault())))
                    Fact("Origem", ORIGIN[l.origin] ?: "Criado aqui")
                }
                Text(
                    "Excluir", color = Pal.danger,
                    modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { confirmDelete = true }.padding(vertical = 12.dp),
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Excluir o link?") },
            text = { Text("Para só tirar da lista, use Arquivado. Excluir não dá para desfazer.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { screen.id?.let { app.links.delete(it) }; onDone() }
                }) { Text("Excluir", color = Pal.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun Fact(k: String, v: String) {
    Row {
        Text(k, fontSize = 13.sp, color = Pal.muted, modifier = Modifier.width(90.dp))
        Text(v, fontSize = 14.sp)
    }
}

@Composable
private fun ActionButton(label: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.heightIn(min = 44.dp).clip(shape)
            .then(if (primary) Modifier.background(Pal.accent) else Modifier.background(Pal.card).border(1.dp, Pal.border, shape))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (primary) Pal.onAccent else Pal.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
}

@Composable
private fun UrlField(value: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Endereço", fontSize = 12.sp, color = Pal.muted)
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(Pal.card)
                .border(1.dp, Pal.border, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 13.dp),
        ) {
            if (value.isEmpty()) Text("https://…", color = Pal.faint, fontSize = 15.sp)
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = true,
                textStyle = TextStyle(color = Pal.text, fontSize = 15.sp), cursorBrush = SolidColor(Pal.accent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Endereço" },
            )
        }
    }
}

