package app.hodie.data.tasks

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.hodie.data.db.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Banco em memória com relógio controlado (UTC), para os testes de módulo. */
class TestDb {
    val db: AppDatabase = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext(), AppDatabase::class.java,
    ).build()

    /** Quinta, 03/12/2026, 10:00 UTC. */
    var now: Long = at("2026-12-03T10:00")
    var changes = 0
    val zone: ZoneId = ZoneOffset.UTC
    val tasks = TaskRepository(db, now = { now }, zone = { zone }, onChanged = { changes++ })
    val attachmentsDir: java.io.File = java.nio.file.Files.createTempDirectory("anexos").toFile()
    val attachments = AttachmentRepository(db, java.io.File(attachmentsDir, "live"), java.io.File(attachmentsDir, "tmp"), now = { now })
    val lists = ListRepository(db, now = { now })
    val habits = app.hodie.data.habits.HabitRepository(db, now = { now }, zone = { zone }, onChanged = { changes++ })
    val coversDir: java.io.File = java.nio.file.Files.createTempDirectory("covers").toFile()
    val books = app.hodie.data.books.BookRepository(db, coversDir, now = { now }, zone = { zone })
    var linksAdded = 0
    val links = app.hodie.data.links.LinkRepository(db, now = { now }, zone = { zone }, onAdded = { linksAdded++ })

    fun at(iso: String): Long = LocalDateTime.parse(iso).toInstant(ZoneOffset.UTC).toEpochMilli()

    fun close() { db.close(); coversDir.deleteRecursively(); attachmentsDir.deleteRecursively() }
}

// Room proíbe transação na thread principal; o teste roda nela.
fun <T> io(block: suspend () -> T): T = runBlocking(Dispatchers.IO) { block() }
