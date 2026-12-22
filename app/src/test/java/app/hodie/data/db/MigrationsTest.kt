package app.hodie.data.db

import android.app.Application
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Cada versão antiga do banco, montada do esquema exportado e com uma linha em cada tabela, abre na atual
 * sem perder nada. Uma versão nova entra sozinha: basta o esquema dela em `schemas/`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MigrationsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    private fun entities(version: Int): List<JsonObject> =
        Json.parseToJsonElement(File("schemas/app.hodie.data.db.AppDatabase/$version.json").readText())
            .jsonObject.getValue("database").jsonObject.getValue("entities").jsonArray.map { it.jsonObject }
    private fun JsonObject.str(k: String) = getValue(k).jsonPrimitive.content
    private fun JsonObject.fields() = getValue("fields").jsonArray.map { it.jsonObject }

    /** Valor reconhecível de cada coluna. Inteiros são 1: os ids ligam as tabelas entre si. */
    private fun value(e: JsonObject, f: JsonObject): Any = when (f.str("affinity")) {
        "TEXT" -> "v-" + (target(e, f.str("columnName")) ?: f.str("columnName")) // ligação: o mesmo texto da coluna de lá
        "REAL" -> 1.5
        else -> 1L
    }

    private fun JsonObject.names(k: String) = getValue(k).jsonArray.map { it.jsonPrimitive.content }
    private fun target(e: JsonObject, col: String): String? = e["foreignKeys"]?.jsonArray.orEmpty().map { it.jsonObject }
        .firstNotNullOfOrNull { fk -> fk.names("columns").indexOf(col).takeIf { it >= 0 }?.let { fk.names("referencedColumns")[it] } }

    /** Colunas que apontam para a própria tabela ficam vazias (uma tarefa não é mãe de si mesma). */
    private fun selfRefs(e: JsonObject) = e["foreignKeys"]?.jsonArray.orEmpty().map { it.jsonObject }
        .filter { it.str("table") == e.str("tableName") }.flatMap { it.names("columns") }

    private fun create(version: Int): File {
        val file = context.getDatabasePath("v$version.db").apply { parentFile!!.mkdirs(); delete() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.beginTransaction() // uma gravação só: bem mais rápido
            for (e in entities(version)) {
                val table = e.str("tableName")
                db.execSQL(e.str("createSql").replace("\${TABLE_NAME}", table))
                e["indices"]?.jsonArray?.forEach { db.execSQL(it.jsonObject.str("createSql").replace("\${TABLE_NAME}", table)) }
                val cols = e.fields().filter { it.str("columnName") !in selfRefs(e) }
                db.execSQL(
                    "INSERT INTO `$table` (${cols.joinToString { "`${it.str("columnName")}`" }}) VALUES (${cols.joinToString { "?" }})",
                    cols.map { value(e, it) }.toTypedArray(),
                )
            }
            db.version = version
            db.setTransactionSuccessful()
            db.endTransaction()
        }
        return file
    }

    private fun <T> SupportSQLiteDatabase.one(sql: String, read: (Cursor) -> T): T = query(sql).use { assertTrue(sql, it.moveToFirst()); read(it) }

    private fun migrate(version: Int) {
        val file = create(version)
        val db = Room.databaseBuilder(context, AppDatabase::class.java, file.name).allowMainThreadQueries().build()
        try {
            val w = db.openHelper.writableDatabase // migra e confere o esquema com o das entidades
            assertEquals(AppDatabase.VERSION, w.version)
            val now = entities(AppDatabase.VERSION).associateBy { it.str("tableName") }
            for (old in entities(version)) {
                val table = old.str("tableName")
                val kept = now[table]?.fields()?.map { it.str("columnName") } ?: continue // tabela que saiu do app
                assertEquals("v$version $table", 1, w.one("SELECT COUNT(*) FROM `$table`") { it.getInt(0) })
                for (f in old.fields()) {
                    val col = f.str("columnName")
                    if (col !in kept || col in selfRefs(old)) continue
                    assertEquals("v$version $table.$col", value(old, f).toString(), w.one("SELECT `$col` FROM `$table`") { it.getString(0) })
                }
            }
            w.query("PRAGMA foreign_key_check").use { assertEquals("v$version: ligação quebrada", 0, it.count) }
        } finally {
            db.close()
            context.deleteDatabase(file.name)
        }
    }

    @Test fun todas_as_versoes_antigas_abrem_na_atual_sem_perder_dados() {
        for (v in 1 until AppDatabase.VERSION) migrate(v)
    }
}
