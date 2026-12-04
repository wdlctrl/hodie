package app.personalos.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.personalos.PersonalOsApp
import app.personalos.data.books.BookInput
import app.personalos.data.books.BookView
import app.personalos.data.db.Book
import app.personalos.data.tasks.BadInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val STATUS_OPTIONS = listOf(
    Book.STATUS_QUEUE to "Próximos", Book.STATUS_READING to "Lendo",
    Book.STATUS_FINISHED to "Lido", Book.STATUS_ABANDONED to "Largado",
)

/** Lê a foto escolhida e reduz para no máximo 1200 px de altura, em JPEG. Fica bem abaixo dos 5 MB. */
private fun loadCover(context: Context, uri: Uri): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
    if (bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outHeight / (sample * 2) >= 1200) sample *= 2
    val bmp = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null
    val scaled = if (bmp.height > 1200) Bitmap.createScaledBitmap(bmp, bmp.width * 1200 / bmp.height, 1200, true) else bmp
    return ByteArrayOutputStream().use { out -> scaled.compress(Bitmap.CompressFormat.JPEG, 85, out); out.toByteArray() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookFormScreen(app: PersonalOsApp, screen: Screen.BookForm, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val today = app.books.today()

    var loaded by remember { mutableStateOf(screen.id == null) }
    var book by remember { mutableStateOf<BookView?>(null) }
    var title by remember { mutableStateOf("") }
    var author by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }
    var status by remember { mutableStateOf(Book.STATUS_QUEUE) }
    var started by remember { mutableStateOf<LocalDate?>(null) }
    var finished by remember { mutableStateOf<LocalDate?>(null) }
    var rating by remember { mutableStateOf<Double?>(null) }
    var format by remember { mutableStateOf<String?>(null) }
    var year by remember { mutableStateOf("") }
    var pages by remember { mutableStateOf("") }
    var isbn by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    val tags = remember { mutableStateListOf<String>() }
    var allTags by remember { mutableStateOf(listOf<String>()) }
    var newTag by remember { mutableStateOf("") }
    // Capa escolhida e ainda não enviada; removeCover = tirar a atual ao salvar.
    var newCover by remember { mutableStateOf<ByteArray?>(null) }
    var removeCover by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pickDate by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val bytes = withContext(Dispatchers.IO) { runCatching { loadCover(context, uri) }.getOrNull() }
            if (bytes == null) error = "Não deu para ler essa imagem." else { newCover = bytes; removeCover = false }
        }
    }

    LaunchedEffect(Unit) { allTags = app.books.tags().map { it.name } }
    LaunchedEffect(Unit) {
        val id = screen.id ?: return@LaunchedEffect
        val b = app.books.get(id) ?: return@LaunchedEffect onDone()
        book = b
        title = b.title; author = b.author.orEmpty(); subtitle = b.subtitle.orEmpty()
        status = b.status; started = b.startedDate?.let(LocalDate::parse); finished = b.finishedDate?.let(LocalDate::parse)
        rating = b.rating; format = b.format
        year = b.publishedYear?.toString().orEmpty(); pages = b.pages?.toString().orEmpty()
        isbn = b.isbn.orEmpty(); notes = b.notes.orEmpty()
        tags.clear(); tags.addAll(b.tags.map { it.name })
        loaded = true
    }
    if (!loaded) return

    val hasStart = status != Book.STATUS_QUEUE
    val hasEnd = status == Book.STATUS_FINISHED || status == Book.STATUS_ABANDONED

    fun save() = scope.launch {
        val y = year.trim().ifEmpty { null }?.let { it.toIntOrNull() ?: run { error = "Ano inválido."; return@launch } }
        val p = pages.trim().ifEmpty { null }?.let { it.toIntOrNull() ?: run { error = "Páginas: só números."; return@launch } }
        val input = BookInput(
            title = title, subtitle = subtitle, author = author, isbn = isbn, format = format,
            publishedYear = y, pages = p, status = status,
            rating = if (status == Book.STATUS_QUEUE) null else rating,
            startedDate = if (hasStart) (started ?: today).toString() else null,
            finishedDate = if (hasEnd) (finished ?: today).toString() else null,
            notes = notes, tags = tags.toList(),
        )
        try {
            val saved = screen.id?.let { app.books.update(it, input) } ?: app.books.create(input)
            if (saved != null) {
                newCover?.let { app.books.setCover(saved.id, it) }
                if (removeCover && newCover == null) app.books.removeCover(saved.id)
            }
            onDone()
        } catch (e: BadInput) {
            error = e.message
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDone) { Text("‹", fontSize = 24.sp, color = Pal.text, modifier = Modifier.semantics { contentDescription = "Voltar" }) }
            Text(if (screen.id == null) "Novo livro" else "Livro", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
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
            // Capa + título/autor ao lado.
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClickLabel = "escolher capa") {
                                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                            .semantics { contentDescription = "Capa. Tocar escolhe uma foto." },
                    ) {
                        val pending = newCover
                        val current = book
                        when {
                            pending != null -> {
                                val bmp = remember(pending) { BitmapFactory.decodeByteArray(pending, 0, pending.size) }
                                Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.size(80.dp, 120.dp))
                            }
                            current != null && current.coverVersion != null && !removeCover -> BookCover(app, current, 80.dp)
                            else -> Box(
                                Modifier.size(80.dp, 120.dp).border(1.dp, Pal.border, RoundedCornerShape(8.dp)).background(Pal.card),
                                contentAlignment = Alignment.Center,
                            ) { Text("Capa", fontSize = 13.sp, color = Pal.muted) }
                        }
                    }
                    val hasCover = newCover != null || (book?.coverVersion != null && !removeCover)
                    if (hasCover) {
                        Text(
                            "tirar", fontSize = 12.sp, color = Pal.muted,
                            modifier = Modifier.clickable(role = Role.Button) { newCover = null; removeCover = true }.padding(6.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Field("Título", title, { title = it; error = null }, big = true)
                    Field("Autor", author, { author = it })
                }
            }
            error?.let { Text(it, color = Pal.danger, fontSize = 13.sp) }
            Field("Subtítulo", subtitle, { subtitle = it })

            Labeled("Situação") {
                SegmentRow(STATUS_OPTIONS, status) { status = it }
            }
            if (hasStart || hasEnd) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasStart) Column(Modifier.weight(1f)) {
                        Labeled("Começou em") {
                            Segment(Format.shortDate((started ?: today).toString(), today), true, Modifier.fillMaxWidth()) { pickDate = "start" }
                        }
                    }
                    if (hasEnd) Column(Modifier.weight(1f)) {
                        Labeled(if (status == Book.STATUS_ABANDONED) "Parou em" else "Terminou em") {
                            Segment(Format.shortDate((finished ?: today).toString(), today), true, Modifier.fillMaxWidth()) { pickDate = "end" }
                        }
                    }
                }
            }
            if (status != Book.STATUS_QUEUE) {
                Labeled("Nota") { Stars(rating, onPick = { rating = it }) }
            }

            Labeled("Formato") {
                // Tocar no escolhido de novo deixa sem formato.
                SegmentRow(Format.FORMAT.toList(), format) { format = if (format == it) null else it }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) { NumberField("Ano", year) { year = it } }
                Column(Modifier.weight(1f)) { NumberField("Páginas", pages) { pages = it } }
            }
            NumberField("ISBN", isbn) { isbn = it }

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
            Field("Notas", notes, { notes = it }, singleLine = false)

            if (screen.id == null) {
                Text(
                    "Pela Inbox, \"l: Título - Autor\" cria o livro em Próximos; o resto se completa aqui.",
                    fontSize = 12.sp, color = Pal.muted,
                )
            } else {
                Text(
                    "Apagar livro", color = Pal.danger,
                    modifier = Modifier.heightIn(min = 44.dp).clickable(role = Role.Button) { confirmDelete = true }.padding(vertical = 12.dp),
                )
            }
        }
    }

    pickDate?.let { which ->
        val initial = (if (which == "start") started else finished) ?: today
        val state = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = null },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let {
                        val d = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                        if (which == "start") started = d else finished = d
                    }
                    pickDate = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickDate = null }) { Text("Cancelar") } },
        ) { DatePicker(state) }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Apagar \"${title.ifBlank { "livro" }}\"?") },
            text = { Text("Some da estante, com a capa. Não dá para desfazer.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { screen.id?.let { app.books.delete(it) }; onDone() }
                }) { Text("Apagar", color = Pal.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun NumberField(label: String, value: String, onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 12.sp, color = Pal.muted)
        Box(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp)).background(Pal.card).border(1.dp, Pal.border, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 13.dp),
        ) {
            BasicTextField(
                value = value, onValueChange = { v -> onChange(v.filter { it.isLetterOrDigit() || it == '-' }.take(20)) },
                singleLine = true,
                textStyle = TextStyle(color = Pal.text, fontSize = 15.sp),
                cursorBrush = SolidColor(Pal.accent),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            )
        }
    }
}
