package app.hodie.export

import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.hodie.HodieApp
import app.hodie.shutdown
import app.hodie.data.db.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class AndroidRestorerTest {

    private val app = ApplicationProvider.getApplicationContext<HodieApp>()
    private val w get() = app.db.openHelper.writableDatabase
    private val restorer by lazy { AndroidRestorer(app, app.db, app.exporter) }

    @After fun close() = app.shutdown()

    // Room proíbe transação na thread principal; o teste roda nela.
    private fun <T> io(block: suspend () -> T): T = runBlocking(Dispatchers.IO) { block() }

    private fun task(id: Long, title: String, parent: Long? = null) = w.execSQL(
        "INSERT INTO tasks(id, parent_id, title, priority, position, created_at, updated_at) VALUES (?, ?, ?, 0, 0, 0, 0)",
        arrayOf<Any?>(id, parent, title),
    )

    private fun titles() = w.query("SELECT title FROM tasks ORDER BY id").use { c ->
        buildList { while (c.moveToNext()) add(c.getString(0)) }
    }

    private fun count(table: String) = w.query("SELECT COUNT(*) FROM $table").use { it.moveToFirst(); it.getInt(0) }

    private fun export(): File = File(app.cacheDir, "backup.zip").also { f -> f.outputStream().use { io { app.exporter.writeZip(it) } } }

    private fun zipOf(vararg entries: Pair<String, ByteArray>): File = File(app.cacheDir, "custom.zip").also { f ->
        ZipOutputStream(f.outputStream()).use { z ->
            for ((name, bytes) in entries) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
        }
    }

    private fun assertInvalid(zip: File, contains: String) {
        try {
            io { restorer.inspect(zip) }
            fail("deveria recusar")
        } catch (e: InvalidBackup) {
            assertTrue("mensagem: ${e.message}", e.message!!.contains(contains))
        }
    }

    private fun seed() {
        task(1, "Comprar pão")
        task(2, "Integral", parent = 1)
        w.execSQL("INSERT INTO tags(id, name) VALUES (1, 'casa')")
        w.execSQL("INSERT INTO task_tags(task_id, tag_id) VALUES (1, 1)")
    }

    @Test
    fun `restaura os dados do backup e mantém os pareamentos`() {
        seed()
        val zip = export()

        w.execSQL("DELETE FROM tasks WHERE id = 1") // cascata leva a subtarefa e a tag da tarefa
        task(3, "Criada depois do backup")
        w.execSQL("INSERT INTO paired_browsers(name, token_hash, created_at, last_seen_at) VALUES ('Firefox', 'h', 0, 0)")

        io { restorer.apply(zip) }

        assertEquals(listOf("Comprar pão", "Integral"), titles())
        assertEquals(1, count("task_tags"))
        assertEquals(1, count("paired_browsers"))
        val safety = File(app.filesDir, "backups").listFiles().orEmpty()
        assertEquals(1, safety.size)
        assertTrue(safety.single().name.matches(Regex("antes-de-restaurar-.*\\.zip")))
        // A cópia de segurança tem o estado de antes da restauração e é restaurável.
        io { restorer.apply(safety.single()) }
        assertEquals(listOf("Criada depois do backup"), titles())
    }

    @Test
    fun `export cifrado volta com a chave e a chave do aparelho fica`() {
        seed()
        val k = BackupCrypto.generate()
        io { app.exporter.setKey(k.publicKey) }
        try {
            assertTrue(app.exporter.fileName().endsWith(".zip.age"))
            val enc = File(app.cacheDir, "backup.zip.age").also { f -> f.outputStream().use { io { app.exporter.writeBackup(it) } } }
            assertTrue(BackupCrypto.isEncrypted(enc))
            w.execSQL("DELETE FROM tasks")

            val plain = File(app.cacheDir, "aberto.zip")
            BackupCrypto.decrypt(enc, plain, k.secretKey)
            io { restorer.apply(plain) }
            assertEquals(listOf("Comprar pão", "Integral"), titles())
            assertEquals(k.publicKey, io { app.db.settings().get("backup_public_key") })
        } finally {
            io { app.exporter.setKey(null) }
        }
    }

    @Test
    fun `ajustes do aparelho ficam os daqui`() {
        w.execSQL("INSERT INTO settings(`key`, value) VALUES ('auto_backup_dir', 'pasta-antiga'), ('accent', 'pink')")
        val zip = export()
        w.execSQL("UPDATE settings SET value = 'pasta-nova' WHERE `key` = 'auto_backup_dir'")
        w.execSQL("UPDATE settings SET value = 'cyan' WHERE `key` = 'accent'")

        io { restorer.apply(zip) }

        fun setting(k: String) = w.query("SELECT value FROM settings WHERE `key` = ?", arrayOf<Any?>(k)).use { if (it.moveToFirst()) it.getString(0) else null }
        assertEquals("pasta-nova", setting("auto_backup_dir")) // do aparelho
        assertEquals("pink", setting("accent")) // do backup
    }

    @Test
    fun `capas vão no export e voltam na restauração`() {
        val covers = app.exporter.coversDir.apply { mkdirs() }
        File(covers, "1.jpg").writeBytes(byteArrayOf(1, 2, 3))
        w.execSQL("INSERT INTO books(id, title, status, cover_file, created_at, updated_at) VALUES (1, 'Livro', 'queue', '1.jpg', 0, 0)")
        val zip = export()

        File(covers, "1.jpg").delete()
        File(covers, "2.jpg").writeBytes(byteArrayOf(9)) // capa que não existia no backup
        w.execSQL("DELETE FROM books")

        assertEquals(1, io { restorer.inspect(zip) }.covers)
        io { restorer.apply(zip) }

        assertEquals(1, count("books"))
        assertEquals(listOf("1.jpg"), app.exporter.coversDir.list()!!.toList())
        assertTrue(File(app.exporter.coversDir, "1.jpg").readBytes().contentEquals(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `anexos vão no export e voltam na restauração`() {
        task(1, "Boleto")
        val a = io { app.attachments.add(1, "boleto.pdf", null, "conteúdo".byteInputStream()) }
        val zip = export()
        io { app.attachments.delete(a.id); app.attachments.add(1, "depois.txt", null, "x".byteInputStream()) }

        assertEquals(1, io { restorer.inspect(zip) }.attachments)
        io { restorer.apply(zip) }

        val (view, file) = io { app.attachments.open(a.id) }!!
        assertEquals("boleto.pdf", view.name)
        assertEquals("conteúdo", file.readText())
        assertEquals(1, app.exporter.attachmentsDir.list()!!.size)
    }

    @Test
    fun `capa com caminho perigoso é recusada`() {
        seed()
        val snapshot = File(app.cacheDir, "s.sqlite").also { app.exporter.snapshotTo(it) }
        assertInvalid(
            zipOf("hodie.sqlite" to snapshot.readBytes(), "covers/../../shared_prefs/x.xml" to byteArrayOf(1)),
            "Nome de capa inválido",
        )
    }

    /** Banco idêntico ao que a v1 do app criava, montado a partir do esquema exportado pelo Room. */
    private fun v1Database(): File {
        val schema = Json.parseToJsonElement(File("schemas/app.hodie.data.db.AppDatabase/1.json").readText())
            .jsonObject.getValue("database").jsonObject
        val file = File(app.cacheDir, "v1.sqlite").apply { delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (e in schema.getValue("entities").jsonArray) {
                val table = e.jsonObject.getValue("tableName").jsonPrimitive.content
                db.execSQL(e.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                e.jsonObject["indices"]?.jsonArray?.forEach { i ->
                    db.execSQL(i.jsonObject.getValue("createSql").jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            for (q in schema.getValue("setupQueries").jsonArray) db.execSQL(q.jsonPrimitive.content)
            db.version = 1
            db.execSQL("INSERT INTO tasks(id, title, priority, position, created_at, updated_at) VALUES (7, 'Da v1', 0, 0, 0, 0)")
            db.execSQL("INSERT INTO books(id, title, current_page, status, created_at, updated_at) VALUES (1, 'Livro v1', 0, 'queue', 0, 0)")
        }
        return file
    }

    @Test
    fun `backup da v1 é migrado e restaurado`() {
        val zip = zipOf("personal-os.sqlite" to v1Database().readBytes(), "personal-os.json" to """{"exported_at":"2026-12-03"}""".toByteArray())
        val summary = io { restorer.inspect(zip) }
        assertEquals(1, summary.schemaVersion)
        // Os nomes de arquivo de antes do hodie continuam valendo.
        assertEquals("2026-12-03", summary.exportedAt)
        assertEquals(1, summary.counts["tasks"])

        io { restorer.apply(zip) }
        assertEquals(listOf("Da v1"), titles())
        // Colunas novas da v2 existem e ficam vazias.
        w.query("SELECT subtitle, format, published_year, cover_file FROM books").use { c ->
            assertTrue(c.moveToFirst())
            assertTrue((0 until 4).all { c.isNull(it) })
        }
        // v3: remind nasce desligado.
        w.query("SELECT remind FROM tasks").use { c -> assertTrue(c.moveToFirst()); assertEquals(0, c.getInt(0)) }
        // v9: quantidade e link dos itens de lista nascem vazios.
        w.query("SELECT quantity, url FROM tasks").use { c -> assertTrue(c.moveToFirst()); assertTrue(c.isNull(0) && c.isNull(1)) }
    }

    @Test
    fun `backup de versão mais nova é recusado`() {
        val snapshot = File(app.cacheDir, "novo.sqlite").also { app.exporter.snapshotTo(it) }
        SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version = 99 }
        assertInvalid(zipOf("hodie.sqlite" to snapshot.readBytes()), "versão mais nova")
    }

    @Test
    fun `inspect resume sem alterar nada`() {
        seed()
        val zip = export()
        task(3, "Nova")
        val summary = io { restorer.inspect(zip) }
        assertEquals(AppDatabase.VERSION, summary.schemaVersion)
        assertEquals(2, summary.counts["tasks"])
        assertEquals(1, summary.counts["tags"])
        assertTrue(summary.exportedAt != null)
        assertEquals(3, titles().size)
    }

    @Test
    fun `backup com chave estrangeira quebrada falha sem mexer nos dados`() {
        seed()
        val snapshot = File(app.cacheDir, "quebrado.sqlite").also { app.exporter.snapshotTo(it) }
        SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("INSERT INTO task_tags(task_id, tag_id) VALUES (1, 999)") // tag 999 não existe
        }
        val zip = zipOf("hodie.sqlite" to snapshot.readBytes())

        task(3, "Atual")
        try {
            io { restorer.apply(zip) }
            fail("deveria falhar")
        } catch (_: Exception) {}

        assertEquals(listOf("Comprar pão", "Integral", "Atual"), titles())
    }

    @Test
    fun `recusa arquivos que não são backup`() {
        assertInvalid(File(app.cacheDir, "x.zip").apply { writeText("não é zip") }, "não é um .zip")
        assertInvalid(zipOf("outra-coisa.txt" to "oi".toByteArray()), "não tem o hodie.sqlite")
        assertInvalid(zipOf("hodie.sqlite" to "texto".toByteArray()), "não é um banco SQLite")

        val other = File(app.cacheDir, "outro.sqlite")
        SQLiteDatabase.openOrCreateDatabase(other, null).use { it.execSQL("CREATE TABLE notas(id INTEGER)") }
        assertInvalid(zipOf("hodie.sqlite" to other.readBytes()), "não é do hodie")
    }
}
