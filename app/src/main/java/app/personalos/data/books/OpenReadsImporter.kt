package app.personalos.data.books

import androidx.room.withTransaction
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Book
import app.personalos.data.db.BookTag
import app.personalos.data.db.Tag
import app.personalos.data.tasks.BadInput
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.ByteArrayInputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipInputStream

@Serializable
data class OpenReadsImportReport(
    val created: Int,
    val updated: Int,
    val covers: Int,
    val skipped: Int,
)

/**
 * Importa o backup do OpenReads (.zip com `books.backup` e `<id>.jpg`).
 * `books.backup`: objetos JSON separados por `@@@@@`. Reimportar atualiza pelo id do OpenReads.
 */
class OpenReadsImporter(
    private val db: AppDatabase,
    private val coversDir: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    suspend fun import(bytes: ByteArray): OpenReadsImportReport {
        var backup: String? = null
        val covers = HashMap<String, ByteArray>()
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var total = 0L
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name.substringAfterLast('/')
                    val data = zip.readBytes()
                    total += data.size
                    if (total > MAX_UNZIPPED) throw BadInput("Backup grande demais.")
                    when {
                        name == "books.backup" -> backup = data.toString(Charsets.UTF_8)
                        COVER.matches(name) -> covers[name.substringBefore('.')] = data
                    }
                }
            }
        } catch (e: BadInput) {
            throw e
        } catch (e: Exception) {
            throw BadInput("Não parece um backup do OpenReads (.zip).")
        }
        val text = backup ?: throw BadInput("O zip não tem books.backup: não parece um backup do OpenReads.")
        val objects = text.split(SEPARATOR).map { it.trim() }.filter { it.isNotEmpty() }.map {
            runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull()
                ?: throw BadInput("books.backup com formato inesperado.")
        }

        var created = 0
        var updated = 0
        var coverCount = 0
        var skipped = 0
        val dao = db.books()
        val tags = db.tags()
        coversDir.mkdirs()
        db.withTransaction {
            for (o in objects) {
                val id = o.int("id")
                val title = o.str("title")?.trim()
                if (id == null || title.isNullOrEmpty() || o.int("deleted") == 1) { skipped++; continue }
                val (started, finished) = readings(o.str("readings"))
                val status = when (o.int("status")) {
                    0 -> Book.STATUS_FINISHED
                    1 -> Book.STATUS_READING
                    3 -> Book.STATUS_ABANDONED
                    else -> Book.STATUS_QUEUE
                }
                val t = now()
                val added = epoch(o.str("date_added")) ?: t
                val old = dao.findBySource(SOURCE, id.toString())
                var book = (old ?: Book(title = title, createdAt = added, updatedAt = t)).copy(
                    title = title.take(500),
                    subtitle = o.str("subtitle")?.trim()?.ifEmpty { null },
                    author = o.str("author")?.trim()?.ifEmpty { null },
                    isbn = o.str("isbn")?.filter { it.isLetterOrDigit() }?.ifEmpty { null },
                    format = when (o.str("book_type")) {
                        "ebook" -> Book.FORMAT_EBOOK
                        "paperback" -> Book.FORMAT_PAPERBACK
                        "hardcover" -> Book.FORMAT_HARDCOVER
                        else -> null
                    },
                    publishedYear = o.int("publication_year")?.takeIf { it in 0..3000 },
                    pages = o.int("pages")?.takeIf { it in 1..100_000 },
                    status = status,
                    // OpenReads guarda a nota de 0 a 50 (estrelas × 10).
                    rating = o.int("rating")?.let { Math.round(it / 5.0) / 2.0 }?.takeIf { it in 0.5..5.0 },
                    startedDate = if (status == Book.STATUS_QUEUE) null else started,
                    finishedDate = if (status == Book.STATUS_FINISHED || status == Book.STATUS_ABANDONED) finished else null,
                    notes = listOfNotNull(o.str("my_review"), o.str("notes")).map { it.trim() }
                        .filter { it.isNotEmpty() }.joinToString("\n\n").ifEmpty { null },
                    createdAt = old?.createdAt ?: added,
                    updatedAt = t,
                    source = SOURCE,
                    sourceId = id.toString(),
                )
                val bookId = if (old == null) dao.insert(book).also { created++ } else old.id.also { updated++ }
                book = book.copy(id = bookId)

                val img = covers[id.toString()]
                if (img != null && o.int("has_cover") != 0 && BookRepository.imageExt(img) != null && img.size <= BookRepository.MAX_COVER) {
                    val name = "openreads-$id.${BookRepository.imageExt(img)}"
                    File(coversDir, name).writeBytes(img)
                    if (old?.coverFile != null && old.coverFile != name) File(coversDir, old.coverFile).delete()
                    book = book.copy(coverFile = name)
                    coverCount++
                }
                dao.update(book)

                dao.clearTags(bookId)
                o.str("tags")?.split(TAG_SEPARATOR)?.map { it.trim() }?.filter { it.isNotEmpty() && it.length <= 50 }
                    ?.distinctBy { it.lowercase() }?.forEach { n ->
                        val tagId = tags.find(n)?.id ?: tags.insert(Tag(name = n))
                        dao.addTag(BookTag(bookId, tagId))
                    }
            }
        }
        return OpenReadsImportReport(created, updated, coverCount, skipped)
    }

    /** `início|fim|minutos`, várias separadas por `;`. Vale a leitura mais recente. */
    private fun readings(s: String?): Pair<String?, String?> {
        if (s.isNullOrBlank()) return null to null
        val all = s.split(';').filter { it.isNotBlank() }.map { r ->
            val p = r.split('|')
            date(p.getOrNull(0)) to date(p.getOrNull(1))
        }
        return all.maxByOrNull { it.second ?: it.first ?: "" } ?: (null to null)
    }

    private fun date(s: String?): String? =
        s?.trim()?.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.take(10)).toString() }.getOrNull() }

    private fun epoch(s: String?): Long? = s?.let {
        runCatching { LocalDateTime.parse(it).atZone(zone()).toInstant().toEpochMilli() }.getOrNull()
    }

    private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull

    companion object {
        const val SOURCE = "openreads"
        private const val SEPARATOR = "@@@@@"
        private const val TAG_SEPARATOR = "|||||"
        private const val MAX_UNZIPPED = 200L * 1024 * 1024
        private val COVER = Regex("""\d{1,18}\.(jpg|jpeg|png|webp)""")
    }
}
