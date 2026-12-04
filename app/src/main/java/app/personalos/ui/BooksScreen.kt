package app.personalos.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.personalos.PersonalOsApp
import app.personalos.data.books.BookView
import app.personalos.data.db.Book
import app.personalos.data.tasks.BadInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// ---------------- capa ----------------

/** Capas já decodificadas, por livro + versão + tamanho. */
private val coverCache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

private fun decodeCover(f: File, maxPx: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, bounds)
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (bounds.outHeight / (sample * 2) >= maxPx) sample *= 2
    return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
}

private val COVER_COLORS = listOf(0xFF3B4A6B, 0xFF5B3B5E, 0xFF3B5E54, 0xFF6B5A3B, 0xFF4A3B6B, 0xFF5E3B3B, 0xFF3B5A6B, 0xFF4F5E3B)

/** Capa do livro, ou um bloco com as iniciais quando não há. Proporção 2:3. */
@Composable
fun BookCover(app: PersonalOsApp, b: BookView, width: Dp) {
    val height = width * 1.5f
    val px = with(LocalDensity.current) { height.roundToPx() }
    val key = "${b.id}:${b.coverVersion}:$px"
    val bmp by produceState(coverCache.get(key), key) {
        if (value == null && b.coverVersion != null) {
            value = withContext(Dispatchers.IO) {
                app.books.cover(b.id)?.let { decodeCover(it, px) }?.also { coverCache.put(key, it) }
            }
        }
    }
    val shape = RoundedCornerShape(if (width > 60.dp) 8.dp else 4.dp)
    val img = bmp
    if (img != null) {
        Image(
            img.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(width, height).clip(shape),
        )
    } else {
        Box(
            Modifier.size(width, height).clip(shape)
                .background(Color(COVER_COLORS[Math.floorMod(b.title.hashCode(), COVER_COLORS.size)])),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                Format.initials(b.title), color = Color.White.copy(alpha = 0.85f), fontWeight = FontWeight.SemiBold,
                fontSize = (width.value / 2.6f).sp,
            )
        }
    }
}

// ---------------- estrelas ----------------

/**
 * Cinco estrelas com meia. Tocar numa estrela dá a nota cheia; tocar de novo, a meia.
 * Com onPick nulo é só leitura.
 */
@Composable
fun Stars(rating: Double?, size: Dp = 26.dp, onPick: ((Double?) -> Unit)? = null) {
    val r = rating ?: 0.0
    Row(
        Modifier.semantics(mergeDescendants = onPick == null) {
            if (onPick == null) contentDescription = rating?.let { "nota ${numText(it)} de 5" } ?: "sem nota"
        },
    ) {
        for (i in 1..5) {
            val fill = (r - (i - 1)).coerceIn(0.0, 1.0)
            Box(
                Modifier.then(
                    if (onPick != null) {
                        Modifier.size(size + 18.dp).clickable(role = Role.Button) {
                            onPick(
                                when (r) {
                                    i.toDouble() -> i - 0.5
                                    0.5 -> if (i == 1) null else i.toDouble()
                                    else -> i.toDouble()
                                },
                            )
                        }.semantics { contentDescription = "$i ${if (i == 1) "estrela" else "estrelas"}" }
                    } else Modifier,
                ),
                contentAlignment = Alignment.Center,
            ) {
                StarShape(fill.toFloat(), size)
            }
        }
    }
}

/** Estrela desenhada; `fill` 0–1 pinta da esquerda para a direita (meia estrela = 0,5). */
@Composable
private fun StarShape(fill: Float, size: Dp) = Canvas(Modifier.size(size)) {
    val path = Path()
    val cx = this.size.width / 2
    val cy = this.size.height / 2 + this.size.height * 0.04f
    val outer = this.size.minDimension / 2
    val inner = outer * 0.45f
    for (k in 0 until 10) {
        val r = if (k % 2 == 0) outer else inner
        val a = Math.toRadians(-90.0 + k * 36.0)
        val x = cx + (r * Math.cos(a)).toFloat()
        val y = cy + (r * Math.sin(a)).toFloat()
        if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, Pal.border)
    if (fill > 0f) clipRect(right = this.size.width * fill) { drawPath(path, Pal.medium) }
}

private fun numText(v: Double) = app.personalos.data.habits.HabitMath.num(v)

// ---------------- lista ----------------

private val TABS = listOf("reading" to "Lendo", "queue" to "Próximos", "finished" to "Lidos")

@Composable
fun BooksScreen(app: PersonalOsApp, nav: Nav) {
    val shelf by remember { app.books.observeShelf() }.collectAsStateWithLifecycle(null)
    var tab by rememberSaveable { mutableStateOf("reading") }
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    var picked by rememberSaveable { mutableStateOf(false) }
    val s = shelf ?: return
    val today = app.books.today()
    // Na primeira vez, abre na estante que tem livro.
    LaunchedEffect(s) {
        if (!picked) {
            picked = true
            if (s.reading.isEmpty()) tab = if (s.queue.isNotEmpty()) "queue" else if (s.finished.isNotEmpty()) "finished" else "reading"
        }
    }
    val list = when (tab) { "queue" -> s.queue; "finished" -> s.finished; else -> s.reading }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(20.dp, 4.dp, 20.dp, 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            ConsoleLabel(
                "${s.finishedThisYear} ${if (s.finishedThisYear == 1) "lido" else "lidos"} em ${s.year}", "[novo livro]",
            ) { nav.push(Screen.BookForm()) }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((id, label) in TABS) {
                    val n = when (id) { "queue" -> s.queue.size; "finished" -> s.finished.size; else -> s.reading.size }
                    val on = tab == id
                    Box(
                        Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
                            .then(if (on) Modifier.background(Pal.text) else Modifier.background(Pal.card).border(1.dp, Pal.border, RoundedCornerShape(12.dp)))
                            .clickable(role = Role.Tab) { tab = id }
                            .semantics { selected = on },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$label · $n", fontSize = 14.sp,
                            color = if (on) Pal.bg else Pal.soft, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
        if (list.isEmpty()) {
            item {
                Text(
                    when (tab) {
                        "reading" -> "Nada sendo lido. Abra um livro em Próximos e toque em \"Começar a ler\"."
                        "queue" -> "Fila vazia. Toque em + ou escreva \"l: Título - Autor\" na Inbox."
                        else -> "Nenhum livro lido ainda. Dá para importar o backup do OpenReads pelo painel, em \"Backup e importação…\"."
                    },
                    color = Pal.muted,
                )
            }
        } else {
            item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.card)) {
                    list.forEachIndexed { i, b ->
                        if (i > 0) HorizontalDivider(color = Pal.line)
                        BookRow(app, b, today) { open = b.id }
                    }
                }
            }
        }
    }
    open?.let { id -> BookSheet(app, id, nav, onDismiss = { open = null }) }
}

@Composable
private fun BookRow(app: PersonalOsApp, b: BookView, today: java.time.LocalDate, onOpen: () -> Unit) {
    val abandoned = b.status == Book.STATUS_ABANDONED
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "abrir") { onOpen() }.padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.then(if (abandoned) Modifier.background(Pal.bg.copy(alpha = 0.5f)) else Modifier)) { BookCover(app, b, 44.dp) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                b.title, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (abandoned) Pal.muted else Pal.text, lineHeight = 20.sp,
            )
            b.author?.let { Text(it, fontSize = 13.sp, color = Pal.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            val meta = listOfNotNull(Format.FORMAT[b.format]) + b.tags.map { "#" + it.name }
            if (meta.isNotEmpty()) {
                Text(meta.joinToString(" · "), fontSize = 12.sp, color = Pal.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val line = Format.bookLine(b, today)
            if (line.isNotEmpty()) {
                Text(
                    line, fontSize = 12.sp, maxLines = 1,
                    color = when {
                        abandoned -> Pal.late
                        b.status == Book.STATUS_FINISHED && b.rating != null -> Pal.medium
                        else -> Pal.muted
                    },
                )
            }
        }
    }
}

// ---------------- detalhe ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookSheet(app: PersonalOsApp, id: Long, nav: Nav, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val shelf by remember { app.books.observeShelf() }.collectAsStateWithLifecycle(null)
    val b = shelf?.let { s -> (s.reading + s.queue + s.finished).firstOrNull { it.id == id } }
    var error by remember { mutableStateOf<String?>(null) }
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    if (shelf != null && b == null) { LaunchedEffect(Unit) { onDismiss() }; return }
    if (b == null) return
    val today = app.books.today()

    fun act(block: suspend () -> Unit) = scope.launch {
        try { block(); error = null } catch (e: BadInput) { error = e.message }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Pal.panel) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                BookCover(app, b, 96.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(b.title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 25.sp, modifier = Modifier.semantics { heading() })
                    b.subtitle?.let { Text(it, fontSize = 14.sp, color = Pal.soft) }
                    b.author?.let { Text(it, fontSize = 14.sp, color = Pal.muted) }
                    if (b.status == Book.STATUS_ABANDONED) Text("Abandonado", fontSize = 13.sp, color = Pal.late)
                    if (b.tags.isNotEmpty()) {
                        Text(b.tags.joinToString(" ") { "#" + it.name }, fontSize = 12.sp, color = Pal.tagText)
                    }
                }
            }

            val facts = listOfNotNull(
                Format.FORMAT[b.format]?.let { "Formato" to it },
                b.publishedYear?.let { "Ano" to it.toString() },
                b.pages?.let { "Páginas" to it.toString() },
                b.isbn?.let { "ISBN" to it },
                b.startedDate?.let { "Começou" to Format.shortDate(it, today) },
                b.finishedDate?.let { (if (b.status == Book.STATUS_ABANDONED) "Parou" else "Terminou") to Format.shortDate(it, today) },
            )
            if (facts.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pal.card).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (row in facts.chunked(2)) {
                        Row {
                            for ((k, v) in row) {
                                Column(Modifier.weight(1f)) {
                                    Text(k, fontSize = 12.sp, color = Pal.muted)
                                    Text(v, fontSize = 15.sp)
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            if (b.status != Book.STATUS_QUEUE) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Nota", fontSize = 12.sp, color = Pal.muted)
                    Stars(b.rating, onPick = { r -> act { app.books.setRating(b.id, r) } })
                }
            }
            b.notes?.let { Text(it, fontSize = 14.sp, color = Pal.soft) }
            error?.let { Text(it, color = Pal.danger, fontSize = 13.sp) }

            val (label, next) = when (b.status) {
                Book.STATUS_QUEUE -> "Começar a ler" to Book.STATUS_READING
                Book.STATUS_READING -> "Marcar como lido" to Book.STATUS_FINISHED
                else -> "Ler de novo" to Book.STATUS_READING
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SheetButton("Editar", primary = false, Modifier.weight(1f)) { onDismiss(); nav.push(Screen.BookForm(b.id)) }
                SheetButton(label, primary = true, Modifier.weight(1.6f)) { act { app.books.setStatus(b.id, next) } }
            }
            if (b.status == Book.STATUS_READING) {
                Text(
                    "Abandonar", color = Pal.muted, fontSize = 14.sp,
                    modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { act { app.books.setStatus(b.id, Book.STATUS_ABANDONED) } }
                        .padding(vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun SheetButton(label: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier.heightIn(min = 48.dp).clip(shape)
            .then(if (primary) Modifier.background(Pal.accent) else Modifier.background(Pal.card).border(1.dp, Pal.border, shape))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (primary) Pal.onAccent else Pal.text, fontWeight = FontWeight.SemiBold) }
}

// ---------------- Hoje ----------------

/** "Lendo" na tela Hoje: capa pequena + título; toque abre o detalhe. */
@Composable
fun TodayReading(app: PersonalOsApp, nav: Nav) {
    val shelf by remember { app.books.observeShelf() }.collectAsStateWithLifecycle(null)
    val list = shelf?.reading ?: return
    if (list.isEmpty()) return
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    val today = app.books.today()
    Column {
        SectionTitle("lendo")
        Hairline(Modifier.padding(top = 6.dp))
        list.forEachIndexed { i, b ->
            if (i > 0) Hairline()
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "abrir") { open = b.id }
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BookCover(app, b, 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(b.title, fontSize = 19.sp, fontWeight = FontWeight.Light, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(b.author, Format.bookLine(b, today).ifEmpty { null }).joinToString("  •  "),
                        fontSize = 12.sp, color = Pal.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    open?.let { id -> BookSheet(app, id, nav, onDismiss = { open = null }) }
}
