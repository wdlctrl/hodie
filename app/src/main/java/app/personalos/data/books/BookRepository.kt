package app.personalos.data.books

import androidx.room.withTransaction
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Book
import app.personalos.data.db.BookTag
import app.personalos.data.db.BookTagRow
import app.personalos.data.db.Tag
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TagView
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Serializable
data class BookView(
    val id: Long,
    val title: String,
    val subtitle: String? = null,
    val author: String? = null,
    val isbn: String? = null,
    val format: String? = null,
    val publishedYear: Int? = null,
    val pages: Int? = null,
    val status: String = Book.STATUS_QUEUE,
    val rating: Double? = null,
    val startedDate: String? = null,
    val finishedDate: String? = null,
    val notes: String? = null,
    /** Muda quando a capa muda: o painel usa como ?v= no endereço da imagem. Null = sem capa. */
    val coverVersion: Long? = null,
    val tags: List<TagView> = emptyList(),
    val source: String? = null,
)

/** As três estantes. Abandonados ficam em Lidos, marcados pelo status. */
@Serializable
data class BookShelf(
    val reading: List<BookView>,
    val queue: List<BookView>,
    val finished: List<BookView>,
    /** Lidos (não abandonados) com término no ano atual. */
    val finishedThisYear: Int,
    val year: Int,
)

@Serializable
data class BookInput(
    val title: String,
    val subtitle: String? = null,
    val author: String? = null,
    val isbn: String? = null,
    val format: String? = null,
    val publishedYear: Int? = null,
    val pages: Int? = null,
    val status: String = Book.STATUS_QUEUE,
    val rating: Double? = null,
    val startedDate: String? = null,
    val finishedDate: String? = null,
    val notes: String? = null,
    val tags: List<String> = emptyList(),
)

class BookRepository(
    private val db: AppDatabase,
    /** files/covers (a mesma pasta que vai no export). */
    private val coversDir: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val dao = db.books()

    fun today(): LocalDate = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate()

    suspend fun shelf(): BookShelf = build(dao.all(), dao.tagRows())

    fun observeShelf(): Flow<BookShelf> = combine(dao.observeAll(), dao.observeTagRows()) { b, t -> build(b, t) }

    private fun build(books: List<Book>, tags: List<BookTagRow>): BookShelf {
        val byBook = tags.groupBy { it.bookId }
        val views = books.map { view(it, byBook[it.id].orEmpty()) }
        val year = today().year
        return BookShelf(
            reading = views.filter { it.status == Book.STATUS_READING }
                .sortedWith(compareByDescending<BookView> { it.startedDate ?: "" }.thenBy { it.title.lowercase() }),
            queue = books.filter { it.status == Book.STATUS_QUEUE }.sortedBy { it.createdAt }
                .map { b -> views.first { it.id == b.id } },
            finished = views.filter { it.status == Book.STATUS_FINISHED || it.status == Book.STATUS_ABANDONED }
                .sortedWith(compareByDescending<BookView> { it.finishedDate ?: it.startedDate ?: "" }.thenBy { it.title.lowercase() }),
            finishedThisYear = views.count { it.status == Book.STATUS_FINISHED && it.finishedDate?.startsWith("$year-") == true },
            year = year,
        )
    }

    suspend fun get(id: Long): BookView? {
        val b = dao.get(id) ?: return null
        return view(b, dao.tagRows().filter { it.bookId == id })
    }

    suspend fun tags(): List<TagView> = db.tags().all().map { TagView(it.id, it.name, it.color) }

    suspend fun create(input: BookInput): BookView {
        val v = validate(input)
        val t = now()
        val id = db.withTransaction {
            val id = dao.insert(v.toBook(Book(title = v.title, createdAt = t, updatedAt = t)))
            setTags(id, v.tags)
            id
        }
        return get(id)!!
    }

    suspend fun update(id: Long, input: BookInput): BookView? {
        val v = validate(input)
        val old = dao.get(id) ?: return null
        db.withTransaction {
            dao.update(v.toBook(old).copy(updatedAt = now()))
            setTags(id, v.tags)
        }
        return get(id)
    }

    suspend fun delete(id: Long): Boolean {
        val old = dao.get(id) ?: return false
        dao.delete(id)
        old.coverFile?.let { File(coversDir, it).delete() }
        return true
    }

    /** Botões do detalhe: começar (ou ler de novo), terminar, abandonar, voltar para a fila. */
    suspend fun setStatus(id: Long, status: String): BookView? {
        val b = dao.get(id) ?: return null
        val today = today().toString()
        val next = when (status) {
            Book.STATUS_READING -> b.copy(
                status = status,
                // Ler de novo: recomeça do zero.
                startedDate = if (b.status == Book.STATUS_READING) b.startedDate ?: today else today,
                finishedDate = null,
            )
            Book.STATUS_FINISHED -> b.copy(status = status, startedDate = b.startedDate, finishedDate = today)
            Book.STATUS_ABANDONED -> b.copy(status = status, finishedDate = today)
            Book.STATUS_QUEUE -> b.copy(status = status, startedDate = null, finishedDate = null)
            else -> throw BadInput("Situação inválida: $status")
        }
        dao.update(next.copy(updatedAt = now()))
        return get(id)
    }

    suspend fun setRating(id: Long, rating: Double?): BookView? {
        val b = dao.get(id) ?: return null
        dao.update(b.copy(rating = checkRating(rating), updatedAt = now()))
        return get(id)
    }

    // ---------- capa ----------

    suspend fun cover(id: Long): File? {
        val name = dao.get(id)?.coverFile ?: return null
        return File(coversDir, name).takeIf { it.isFile }
    }

    /** Troca a capa. Aceita JPEG, PNG ou WebP até 5 MB. */
    suspend fun setCover(id: Long, bytes: ByteArray): BookView? {
        val b = dao.get(id) ?: return null
        val ext = imageExt(bytes) ?: throw BadInput("A capa precisa ser uma imagem JPEG, PNG ou WebP.")
        if (bytes.size > MAX_COVER) throw BadInput("Imagem grande demais (máx. 5 MB).")
        coversDir.mkdirs()
        val name = "book-$id-${now()}.$ext"
        File(coversDir, name).writeBytes(bytes)
        dao.update(b.copy(coverFile = name, updatedAt = now()))
        b.coverFile?.takeIf { it != name }?.let { File(coversDir, it).delete() }
        return get(id)
    }

    suspend fun removeCover(id: Long): BookView? {
        val b = dao.get(id) ?: return null
        b.coverFile?.let { File(coversDir, it).delete() }
        dao.update(b.copy(coverFile = null, updatedAt = now()))
        return get(id)
    }

    // ---------- internos ----------

    private suspend fun setTags(bookId: Long, names: List<String>) {
        dao.clearTags(bookId)
        val tags = db.tags()
        for (n in names) {
            val tagId = tags.find(n)?.id ?: tags.insert(Tag(name = n))
            dao.addTag(BookTag(bookId, tagId))
        }
    }

    private fun view(b: Book, tags: List<BookTagRow>) = BookView(
        id = b.id, title = b.title, subtitle = b.subtitle, author = b.author, isbn = b.isbn, format = b.format,
        publishedYear = b.publishedYear, pages = b.pages, status = b.status, rating = b.rating,
        startedDate = b.startedDate, finishedDate = b.finishedDate, notes = b.notes,
        coverVersion = if (b.coverFile != null) b.updatedAt else null,
        tags = tags.map { TagView(it.id, it.name, it.color) }, source = b.source,
    )

    private fun checkRating(r: Double?): Double? {
        if (r == null || r == 0.0) return null
        if (r !in 0.5..5.0 || (r * 2) % 1.0 != 0.0) throw BadInput("A nota vai de 0,5 a 5, de meia em meia estrela.")
        return r
    }

    private fun validate(i: BookInput): BookInput {
        val title = i.title.trim()
        if (title.isEmpty()) throw BadInput("O livro precisa de um título.")
        if (title.length > 500) throw BadInput("Título longo demais.")
        if (i.status !in STATUSES) throw BadInput("Situação inválida.")
        if (i.format != null && i.format !in FORMATS) throw BadInput("Formato inválido.")
        if (i.pages != null && i.pages !in 1..100_000) throw BadInput("Número de páginas inválido.")
        if (i.publishedYear != null && i.publishedYear !in 0..3000) throw BadInput("Ano inválido.")
        fun date(s: String?) = s?.trim()?.ifEmpty { null }?.let {
            runCatching { LocalDate.parse(it) }.getOrNull()?.toString() ?: throw BadInput("Data inválida: $it")
        }
        val started = date(i.startedDate)
        val finished = date(i.finishedDate)
        if (started != null && finished != null && finished < started) throw BadInput("O término é antes do começo.")
        val tags = i.tags.map { it.trim().removePrefix("#").trim() }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        if (tags.any { it.length > 50 }) throw BadInput("Tag longa demais.")
        return i.copy(
            title = title,
            subtitle = i.subtitle?.trim()?.ifEmpty { null },
            author = i.author?.trim()?.ifEmpty { null },
            isbn = i.isbn?.filter { it.isLetterOrDigit() }?.ifEmpty { null },
            notes = i.notes?.trim()?.ifEmpty { null },
            rating = checkRating(i.rating),
            startedDate = started,
            // Só quem terminou (ou abandonou) tem data de término.
            finishedDate = if (i.status == Book.STATUS_FINISHED || i.status == Book.STATUS_ABANDONED) finished else null,
            tags = tags,
        )
    }

    private fun BookInput.toBook(base: Book) = base.copy(
        title = title, subtitle = subtitle, author = author, isbn = isbn, format = format,
        publishedYear = publishedYear, pages = pages, status = status, rating = rating,
        startedDate = startedDate, finishedDate = finishedDate, notes = notes,
    )

    companion object {
        const val MAX_COVER = 5 * 1024 * 1024
        val STATUSES = setOf(Book.STATUS_READING, Book.STATUS_QUEUE, Book.STATUS_FINISHED, Book.STATUS_ABANDONED)
        val FORMATS = setOf(Book.FORMAT_EBOOK, Book.FORMAT_PAPERBACK, Book.FORMAT_HARDCOVER)

        fun imageExt(b: ByteArray): String? = when {
            b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte() -> "jpg"
            b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() && b[2] == 'N'.code.toByte() && b[3] == 'G'.code.toByte() -> "png"
            b.size > 12 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WEBP" -> "webp"
            else -> null
        }

        fun contentType(name: String) = when (name.substringAfterLast('.')) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            else -> "image/jpeg"
        }
    }
}
