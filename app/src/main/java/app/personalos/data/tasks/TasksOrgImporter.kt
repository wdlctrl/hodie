package app.personalos.data.tasks

import androidx.room.withTransaction
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Task
import app.personalos.data.db.TaskTag
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.time.Instant
import java.time.ZoneId

@Serializable
data class ImportReport(val created: Int, val updated: Int, val subtasks: Int, val completed: Int, val tags: Int)

/**
 * Importa o backup JSON do Tasks.org (Configurações → Backups → Exportar).
 * Idempotente: casa por (source = tasks_org, source_id = remoteId do CalDAV); reimportar
 * atualiza o que já veio e cria o que é novo. O que foi apagado no Tasks.org não é apagado aqui.
 * Mapeamento completo em MODELO-DE-DADOS.md, "Importação: campos reais".
 */
class TasksOrgImporter(
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    class Parsed(val tasks: List<Item>, val tagColors: Map<String, String?>)

    data class Item(
        val sourceId: String,
        val parentSourceId: String?,
        val title: String,
        val notes: String?,
        val dueDate: String?,
        val dueTime: String?,
        val priority: Int,
        val recurrence: String?,
        val completedAt: Long?,
        val position: Int,
        val createdAt: Long,
        val updatedAt: Long,
        val tags: List<String>,
    )

    fun parse(json: String): Parsed {
        val root = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull()
            ?: throw BadInput("O arquivo não é um JSON.")
        val data = root["data"] as? JsonObject
        val tasks = data?.get("tasks") as? JsonArray
        if (root["version"] == null || tasks == null) throw BadInput("Não parece um backup do Tasks.org.")

        val colors = (data["tags"] as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = o.str("name") ?: return@mapNotNull null
            name to o.long("color")?.let(::argbToHex)
        }.toMap()

        val items = tasks.mapNotNull { el ->
            val wrap = el as? JsonObject ?: return@mapNotNull null
            val t = wrap["task"] as? JsonObject ?: return@mapNotNull null
            val caldav = (wrap["caldavTasks"] as? JsonArray)?.firstOrNull() as? JsonObject
            val sourceId = caldav?.str("remoteId") ?: t.str("remoteId") ?: return@mapNotNull null
            val title = t.str("title")?.trim()?.ifEmpty { null } ?: return@mapNotNull null
            val due = t.long("dueDate")?.takeIf { it > 0 }
            val local = due?.let { Instant.ofEpochMilli(it).atZone(zone) }
            // Tasks.org marca "tem hora" com segundos = 1; só data fica 12:00:00.
            val hasTime = due != null && (due / 1000) % 60 != 0L
            val created = t.long("creationDate") ?: now()
            Item(
                sourceId = sourceId,
                parentSourceId = caldav?.str("remoteParent")?.ifEmpty { null },
                title = title,
                notes = t.str("notes")?.trim()?.ifEmpty { null },
                dueDate = local?.toLocalDate()?.toString(),
                dueTime = if (hasTime) "%02d:%02d".format(local!!.hour, local.minute) else null,
                priority = when (t.long("priority")?.toInt() ?: 3) { 0 -> 3; 1 -> 2; 2 -> 1; else -> 0 },
                recurrence = t.str("recurrence")?.ifEmpty { null }
                    ?.let { Recurrence.parse(it)?.format() ?: it.removePrefix("RRULE:") },
                completedAt = t.long("completionDate")?.takeIf { it > 0 },
                position = t.long("order")?.toInt() ?: 0,
                createdAt = created,
                updatedAt = t.long("modificationDate") ?: created,
                tags = (wrap["tags"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.str("name") },
            )
        }
        return Parsed(items, colors)
    }

    suspend fun import(json: String, tasks: TaskRepository): ImportReport {
        val parsed = parse(json)
        val dao = db.tasks()
        var created = 0
        var updated = 0
        db.withTransaction {
            val ids = HashMap<String, Long>()
            // 1ª passada: tarefas sem mãe; 2ª: mães resolvidas (subtarefas do Tasks.org têm um nível só).
            for (item in parsed.tasks) {
                val existing = dao.findBySource(SOURCE, item.sourceId)
                val row = Task(
                    id = existing?.id ?: 0,
                    title = item.title,
                    notes = item.notes,
                    dueDate = item.dueDate,
                    dueTime = item.dueTime,
                    priority = item.priority,
                    recurrence = item.recurrence,
                    completedAt = item.completedAt,
                    position = item.position,
                    remind = existing?.remind ?: false,
                    createdAt = item.createdAt,
                    updatedAt = item.updatedAt,
                    source = SOURCE,
                    sourceId = item.sourceId,
                )
                ids[item.sourceId] = if (existing != null) {
                    dao.update(row); updated++; existing.id
                } else {
                    created++; dao.insert(row)
                }
            }
            for (item in parsed.tasks) {
                val id = ids.getValue(item.sourceId)
                val parent = item.parentSourceId?.let { ids[it] }?.takeIf { it != id }
                dao.get(id)?.let { if (it.parentId != parent) dao.update(it.copy(parentId = parent)) }
                dao.clearTags(id)
                for (name in item.tags) dao.addTag(TaskTag(id, tasks.tagId(name, parsed.tagColors[name])))
            }
        }
        return ImportReport(
            created = created,
            updated = updated,
            subtasks = parsed.tasks.count { it.parentSourceId != null },
            completed = parsed.tasks.count { it.completedAt != null },
            tags = parsed.tasks.flatMap { it.tags }.toSet().size,
        )
    }

    companion object {
        const val SOURCE = "tasks_org"

        /** Cor do Tasks.org: inteiro ARGB com sinal (ex.: -14327330) → "#RRGGBB". 0 = sem cor. */
        fun argbToHex(argb: Long): String? =
            if (argb == 0L) null else "#%06X".format(argb.toInt() and 0xFFFFFF)

        private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
        private fun JsonObject.long(key: String) = (this[key] as? JsonPrimitive)?.longOrNull
    }
}
