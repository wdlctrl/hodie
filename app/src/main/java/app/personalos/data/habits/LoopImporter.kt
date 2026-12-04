package app.personalos.data.habits

import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Habit
import app.personalos.data.db.HabitCheck
import app.personalos.data.tasks.BadInput
import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.ZoneOffset

@Serializable
data class LoopImportReport(
    val created: Int,
    val updated: Int,
    val archived: Int,
    val checks: Int,
    val skipped: Int,
)

/**
 * Importa o backup do Loop Habit Tracker (o `.db` de "Exportar backup completo").
 * Reimportar atualiza pelo uuid do Loop: o hábito é sobrescrito pelo do Loop e as marcações
 * do Loop substituem as do mesmo dia; dias marcados só aqui ficam.
 * Mapeamento em MODELO-DE-DADOS.md.
 */
class LoopImporter(
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    /** Depois de importar (reagenda os lembretes). */
    private val onChanged: () -> Unit = {},
) {

    data class LoopHabit(val habit: Habit, val archived: Boolean)
    data class Parsed(val habits: List<LoopHabit>, val checks: Map<String, List<HabitCheck>>, val skipped: Int)

    suspend fun import(bytes: ByteArray, tmpDir: File): LoopImportReport {
        val parsed = parse(bytes, tmpDir)
        val dao = db.habits()
        var created = 0
        var updated = 0
        var archived = 0
        var checks = 0
        val t = now()
        db.withTransaction {
            for (lh in parsed.habits) {
                val h = lh.habit
                val existing = dao.findBySource(SOURCE, h.sourceId!!)
                val id = if (existing == null) {
                    created++
                    dao.insert(h.copy(archivedAt = if (lh.archived) t else null, updatedAt = t))
                } else {
                    updated++
                    dao.update(
                        h.copy(
                            id = existing.id,
                            createdAt = minOf(existing.createdAt, h.createdAt),
                            // Lembrete e cor escolhidos aqui ficam, se o Loop não tiver.
                            reminderTime = h.reminderTime ?: existing.reminderTime,
                            archivedAt = if (lh.archived) existing.archivedAt ?: t else null,
                            updatedAt = t,
                        ),
                    )
                    existing.id
                }
                if (lh.archived) archived++
                val list = parsed.checks[h.sourceId].orEmpty().map { it.copy(habitId = id) }
                dao.putChecks(list)
                checks += list.size
            }
        }
        onChanged()
        return LoopImportReport(created, updated, archived, checks, parsed.skipped)
    }

    fun parse(bytes: ByteArray, tmpDir: File): Parsed {
        if (bytes.size < 100 || !String(bytes, 0, 15, Charsets.US_ASCII).startsWith("SQLite format 3")) {
            throw BadInput("Esse arquivo não é um backup do Loop (.db).")
        }
        tmpDir.mkdirs()
        val file = File.createTempFile("loop", ".db", tmpDir)
        try {
            file.writeBytes(bytes)
            val sqlite = runCatching {
                SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY)
            }.getOrElse { throw BadInput("Não deu para abrir o backup do Loop.") }
            return sqlite.use { read(it) }
        } finally {
            file.delete()
            File(file.path + "-journal").delete()
        }
    }

    private fun read(sqlite: SQLiteDatabase): Parsed {
        val tables = sqlite.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }
        if ("Habits" !in tables || "Repetitions" !in tables) throw BadInput("Esse .db não tem as tabelas do Loop.")
        val cols = sqlite.rawQuery("PRAGMA table_info(Habits)", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(1)) }
        }
        fun col(name: String) = if (name in cols) name else "NULL"

        data class Raw(val loopId: Long, val uuid: String, val numeric: Boolean)
        val raws = ArrayList<Raw>()
        val habits = ArrayList<LoopHabit>()
        sqlite.rawQuery(
            "SELECT id, name, ${col("question")}, description, ${col("type")}, ${col("target_type")}, " +
                "${col("target_value")}, ${col("unit")}, freq_num, freq_den, color, archived, position, " +
                "reminder_hour, reminder_min, ${col("uuid")} FROM Habits",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val loopId = c.getLong(0)
                val numeric = !c.isNull(4) && c.getInt(4) == 1
                val atMost = numeric && !c.isNull(5) && c.getInt(5) == 1
                val target = if (numeric && !c.isNull(6)) c.getDouble(6).takeIf { it > 0 } else null
                val uuid = c.getString(15)?.ifBlank { null } ?: "id:$loopId"
                val num = c.getInt(8).coerceAtLeast(1)
                val den = c.getInt(9).coerceAtLeast(1)
                val reminder = if (c.isNull(13) || c.isNull(14)) null
                else "%02d:%02d".format(c.getInt(13), c.getInt(14))
                val description = c.getString(2)?.trim()?.ifEmpty { null } ?: c.getString(3)?.trim()?.ifEmpty { null }
                habits += LoopHabit(
                    Habit(
                        name = c.getString(1)?.trim()?.ifEmpty { null } ?: "Hábito do Loop",
                        description = description,
                        kind = if (numeric) Habit.KIND_NUMERIC else Habit.KIND_BOOLEAN,
                        targetValue = if (numeric) target ?: 1.0 else null,
                        targetUnit = if (numeric) c.getString(7)?.trim()?.ifEmpty { null } else null,
                        targetType = if (numeric) (if (atMost) Habit.TARGET_AT_MOST else Habit.TARGET_AT_LEAST) else null,
                        freqNum = minOf(num, den),
                        freqDen = den,
                        color = if (c.isNull(10)) null else colorOf(c.getInt(10)),
                        reminderTime = reminder,
                        position = c.getInt(12),
                        createdAt = now(), // trocado pela primeira marcação abaixo
                        updatedAt = now(),
                        source = SOURCE,
                        sourceId = uuid,
                    ),
                    archived = !c.isNull(11) && c.getInt(11) != 0,
                )
                raws += Raw(loopId, uuid, numeric)
            }
        }

        val byLoopId = raws.associateBy { it.loopId }
        val checks = HashMap<String, MutableList<HabitCheck>>()
        val firstMs = HashMap<String, Long>()
        var skipped = 0
        sqlite.rawQuery("SELECT habit, timestamp, value FROM Repetitions ORDER BY timestamp", null).use { c ->
            while (c.moveToNext()) {
                val raw = byLoopId[c.getLong(0)]
                if (raw == null) { skipped++; continue }
                val ts = c.getLong(1)
                val value = c.getLong(2)
                // O Loop grava a meia-noite UTC do dia.
                val date = Instant.ofEpochMilli(ts).atZone(ZoneOffset.UTC).toLocalDate().toString()
                val check = when {
                    raw.numeric -> if (value > 0) HabitCheck(0, date, HabitCheck.STATUS_DONE, value / 1000.0) else null
                    value == 1L || value == 2L -> HabitCheck(0, date, HabitCheck.STATUS_DONE)
                    value == 3L -> HabitCheck(0, date, HabitCheck.STATUS_SKIP)
                    else -> null // 0 = "não": dia sem registro
                }
                if (check == null) { skipped++; continue }
                checks.getOrPut(raw.uuid) { ArrayList() } += check
                firstMs.putIfAbsent(raw.uuid, ts)
            }
        }
        val withDates = habits.map { lh ->
            val first = firstMs[lh.habit.sourceId]
            if (first == null) lh else lh.copy(habit = lh.habit.copy(createdAt = first))
        }
        // Dois registros no mesmo dia: fica o último.
        val dedup = checks.mapValues { (_, l) -> l.associateBy { it.date }.values.toList() }
        return Parsed(withDates, dedup, skipped)
    }

    companion object {
        const val SOURCE = "loop"

        /** Paleta do Loop (índice salvo em Habits.color). */
        private val PALETTE = listOf(
            "#D32F2F", "#E64A19", "#F57C00", "#FF8F00", "#F9A825", "#AFB42B", "#7CB342", "#388E3C",
            "#00897B", "#00ACC1", "#039BE5", "#1976D2", "#303F9F", "#5E35B1", "#8E24AA", "#D81B60",
            "#5D4037", "#303030", "#757575", "#AAAAAA",
        )

        fun colorOf(index: Int): String? = PALETTE.getOrNull(index)
    }
}
