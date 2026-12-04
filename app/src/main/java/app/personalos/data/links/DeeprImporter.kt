package app.personalos.data.links

import androidx.room.withTransaction
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Link
import app.personalos.data.db.LinkTag
import app.personalos.data.db.Tag
import app.personalos.data.tasks.BadInput
import kotlinx.serialization.Serializable
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
data class DeeprImportReport(val created: Int, val updated: Int, val skipped: Int)

/**
 * CSV do Deepr: `Link, CreatedAt, OpenedCount, Name, Notes, Tags, Thumbnail, isFavourite, profileName`.
 * Reimportar atualiza pela URL (o CSV não tem id). O perfil "Testes" (ou outro que não seja o padrão) vira tag.
 */
class DeeprImporter(
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val onAdded: () -> Unit = {},
) {
    suspend fun import(text: String): DeeprImportReport {
        val rows = Csv.parse(text.removePrefix("﻿"))
        val header = rows.firstOrNull()?.map { it.trim() } ?: throw BadInput("Arquivo vazio.")
        val col = header.withIndex().associate { (i, h) -> h to i }
        if ("Link" !in col || "CreatedAt" !in col) throw BadInput("Não parece o CSV do Deepr (falta a coluna Link).")
        fun List<String>.at(name: String) = col[name]?.let { getOrNull(it) }?.trim()?.ifEmpty { null }

        var created = 0
        var updated = 0
        var skipped = 0
        val dao = db.links()
        val tags = db.tags()
        db.withTransaction {
            for (r in rows.drop(1)) {
                if (r.all { it.isBlank() }) continue
                val raw = r.at("Link")
                if (raw == null || !(raw.startsWith("http://", true) || raw.startsWith("https://", true))) { skipped++; continue }
                val url = UrlNorm.normalize(raw)
                val createdAt = r.at("CreatedAt")?.let {
                    runCatching { LocalDateTime.parse(it, DATE).atZone(zone()).toInstant().toEpochMilli() }.getOrNull()
                } ?: now()
                val old = dao.findBySource(SOURCE, url) ?: dao.findByUrl(url)
                val base = old ?: Link(url = url, domain = UrlNorm.domainOf(url), createdAt = createdAt, updatedAt = now())
                val link = base.copy(
                    title = r.at("Name")?.take(300) ?: base.title,
                    description = r.at("Notes")?.take(5000) ?: base.description,
                    imageUrl = r.at("Thumbnail")?.takeIf { it.startsWith("http") } ?: base.imageUrl,
                    // Um link salvo aqui antes continua com a origem e a data dele.
                    source = if (old == null) SOURCE else base.source,
                    sourceId = if (old == null) url else base.sourceId,
                    createdAt = minOf(base.createdAt, createdAt),
                    updatedAt = now(),
                )
                val id = if (old == null) dao.insert(link).also { created++ } else { dao.update(link); updated++; old.id }

                val names = (r.at("Tags")?.split(',').orEmpty() + listOfNotNull(r.at("profileName")?.takeIf { it != DEFAULT_PROFILE }))
                    .map { it.trim().lowercase() }.filter { it.isNotEmpty() && it.length <= 50 }.distinct()
                for (n in names) dao.addTag(LinkTag(id, tags.find(n)?.id ?: tags.insert(Tag(name = n))))
            }
        }
        if (created > 0) onAdded()
        return DeeprImportReport(created, updated, skipped)
    }

    companion object {
        const val SOURCE = "deepr"
        const val DEFAULT_PROFILE = "Profile"
        private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}

/** CSV no padrão RFC 4180: vírgula, aspas duplas, "" dentro de aspas, quebras de linha dentro de aspas. */
object Csv {
    fun parse(s: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < s.length && s[i + 1] == '"') { cell.append('"'); i++ } else quoted = false
                } else cell.append(c)
            } else when (c) {
                '"' -> quoted = true
                ',' -> { row += cell.toString(); cell.clear() }
                '\r' -> {}
                '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = ArrayList() }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }
}
