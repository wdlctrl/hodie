package app.personalos.data.links

import androidx.room.withTransaction
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Link
import app.personalos.data.db.LinkOriginRow
import app.personalos.data.db.LinkTag
import app.personalos.data.db.LinkTagRow
import app.personalos.data.db.Tag
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TagView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Serializable
data class LinkView(
    val id: Long,
    val url: String,
    val title: String? = null,
    val domain: String,
    val description: String? = null,
    val status: String = Link.STATUS_UNREAD,
    val archivedAt: Long? = null,
    val createdAt: Long,
    val tags: List<TagView> = emptyList(),
    val source: String? = null,
    /** `app` · `web` · `share` (pela Inbox), `deepr` (importado) ou null (criado direto). */
    val origin: String? = null,
)

@Serializable
data class LinkBoard(
    val unread: List<LinkView>,
    val archived: List<LinkView>,
    /** Salvos nos últimos 7 dias (para a Hoje do painel). */
    val week: List<LinkView>,
)

@Serializable
data class LinkInput(
    val url: String,
    val title: String? = null,
    val description: String? = null,
    val status: String = Link.STATUS_UNREAD,
    val tags: List<String> = emptyList(),
)

class LinkRepository(
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    /** Chamado quando um link novo entra (para buscar título e ícone). */
    private val onAdded: () -> Unit = {},
) {
    private val dao = db.links()

    fun today(): LocalDate = Instant.ofEpochMilli(now()).atZone(zone()).toLocalDate()

    suspend fun board(): LinkBoard = build(dao.all(), dao.tagRows(), dao.origins())

    fun observeBoard(): Flow<LinkBoard> =
        combine(dao.observeAll(), dao.observeTagRows(), dao.observeOrigins()) { l, t, o -> build(l, t, o) }

    private fun build(links: List<Link>, tags: List<LinkTagRow>, origins: List<LinkOriginRow>): LinkBoard {
        val byLink = tags.groupBy { it.linkId }
        val origin = HashMap<Long, String>()
        for (o in origins) origin.putIfAbsent(o.linkId, o.origin)
        val views = links.map { view(it, byLink[it.id].orEmpty(), origin[it.id]) }
        val weekAgo = now() - 7L * 24 * 3600 * 1000
        return LinkBoard(
            unread = views.filter { it.status == Link.STATUS_UNREAD }.sortedByDescending { it.createdAt },
            archived = views.filter { it.status == Link.STATUS_ARCHIVED }.sortedByDescending { it.archivedAt ?: it.createdAt },
            week = views.filter { it.createdAt >= weekAgo }.sortedByDescending { it.createdAt },
        )
    }

    suspend fun get(id: Long): LinkView? {
        val l = dao.get(id) ?: return null
        return view(l, dao.tagRows().filter { it.linkId == id }, dao.origins().firstOrNull { it.linkId == id }?.origin)
    }

    suspend fun tags(): List<TagView> = db.tags().all().map { TagView(it.id, it.name, it.color) }

    /** A mesma URL de novo devolve o link que já existe (com as tags novas somadas). */
    suspend fun create(input: LinkInput): LinkView {
        val v = validate(input)
        val t = now()
        val id = db.withTransaction {
            val old = dao.findByUrl(v.url)
            if (old != null) {
                addTags(old.id, v.tags)
                old.id
            } else {
                val id = dao.insert(
                    Link(
                        url = v.url, domain = UrlNorm.domainOf(v.url), title = v.title, description = v.description,
                        status = v.status, archivedAt = if (v.status == Link.STATUS_ARCHIVED) t else null,
                        createdAt = t, updatedAt = t,
                    ),
                )
                setTags(id, v.tags)
                id
            }
        }
        onAdded()
        return get(id)!!
    }

    suspend fun update(id: Long, input: LinkInput): LinkView? {
        val v = validate(input)
        val old = dao.get(id) ?: return null
        db.withTransaction {
            val other = dao.findByUrl(v.url)
            if (other != null && other.id != id) throw BadInput("Esse endereço já está salvo em outro link.")
            dao.update(
                old.copy(
                    url = v.url, domain = UrlNorm.domainOf(v.url), title = v.title, description = v.description,
                    status = v.status,
                    archivedAt = if (v.status == Link.STATUS_ARCHIVED) old.archivedAt ?: now() else null,
                    updatedAt = now(),
                ),
            )
            setTags(id, v.tags)
        }
        if (v.url != old.url) onAdded()
        return get(id)
    }

    suspend fun setArchived(id: Long, archived: Boolean): LinkView? {
        val old = dao.get(id) ?: return null
        dao.update(
            old.copy(
                status = if (archived) Link.STATUS_ARCHIVED else Link.STATUS_UNREAD,
                archivedAt = if (archived) old.archivedAt ?: now() else null,
                updatedAt = now(),
            ),
        )
        return get(id)
    }

    suspend fun delete(id: Long): Boolean = dao.delete(id) > 0

    // ---------- internos ----------

    private suspend fun setTags(linkId: Long, names: List<String>) {
        dao.clearTags(linkId)
        addTags(linkId, names)
    }

    private suspend fun addTags(linkId: Long, names: List<String>) {
        val tags = db.tags()
        for (n in names) dao.addTag(LinkTag(linkId, tags.find(n)?.id ?: tags.insert(Tag(name = n))))
    }

    private fun view(l: Link, tags: List<LinkTagRow>, origin: String?) = LinkView(
        id = l.id, url = l.url, title = l.title, domain = l.domain, description = l.description,
        status = l.status, archivedAt = l.archivedAt, createdAt = l.createdAt,
        tags = tags.map { TagView(it.id, it.name, it.color) }, source = l.source,
        origin = origin ?: l.source,
    )

    private fun validate(i: LinkInput): LinkInput {
        val raw = i.url.trim()
        if (raw.isEmpty()) throw BadInput("Falta o endereço.")
        val url = webUrl(raw)
        if (i.status != Link.STATUS_UNREAD && i.status != Link.STATUS_ARCHIVED) throw BadInput("Situação inválida.")
        val tags = i.tags.map { it.trim().removePrefix("#").trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        if (tags.any { it.length > 50 }) throw BadInput("Tag longa demais.")
        return i.copy(
            url = url,
            title = i.title?.trim()?.ifEmpty { null }?.take(300),
            description = i.description?.trim()?.ifEmpty { null }?.take(5000),
            tags = tags,
        )
    }
}

/** Endereço http(s) conferido e normalizado; "loja.com/x" ganha o https. */
internal fun webUrl(raw: String): String {
    val withScheme = if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://").containsMatchIn(raw)) raw else "https://$raw"
    if (!withScheme.startsWith("http://", true) && !withScheme.startsWith("https://", true)) throw BadInput("Só endereços http(s).")
    val url = UrlNorm.normalize(withScheme)
    if (url.length > 2000) throw BadInput("Endereço longo demais.")
    if (runCatching { java.net.URI(url).host }.getOrNull().isNullOrEmpty()) throw BadInput("Endereço inválido.")
    return url
}

/**
 * Completa o que a página tem: título (og:title ou <title>) dos links sem título e o ícone de cada domínio.
 * Roda em segundo plano, um por vez; sem rede, tenta de novo na próxima chamada.
 */
class LinkEnricher(
    private val db: AppDatabase,
    private val icons: FaviconStore,
    private val fetcher: Fetcher = HttpFetcher,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private val failedTitles = HashSet<Long>()

    suspend fun run() {
        if (lock.isLocked) return
        lock.withLock {
            withContext(Dispatchers.IO) {
                val dao = db.links()
                val pages = HashMap<String, Fetched?>()
                for (l in dao.untitled(50)) {
                    if (l.id in failedTitles) continue
                    val page = fetcher.get(l.url, 512 * 1024).also { pages[l.url] = it }
                    val title = page?.takeIf { it.contentType?.contains("html", true) != false }
                        ?.let { PageParser.title(PageParser.text(it.body, it.contentType)) }
                    if (title != null) dao.fillTitle(l.id, title) else failedTitles += l.id
                }
                for (domain in (dao.domains() + db.tasks().urls().map(UrlNorm::domainOf)).distinct()) {
                    if (icons.file(domain) != null || icons.missing(domain, now())) continue
                    fetchIcon(domain, pages)
                }
            }
        }
    }

    private suspend fun fetchIcon(domain: String, pages: Map<String, Fetched?>) {
        val home = "https://$domain/"
        val page = pages.entries.firstOrNull { UrlNorm.domainOf(it.key) == domain }?.value ?: fetcher.get(home, 512 * 1024)
        val candidates = if (page != null && page.contentType?.contains("html", true) != false) {
            PageParser.icons(PageParser.text(page.body, page.contentType), page.finalUrl)
        } else {
            listOf("https://$domain/favicon.ico")
        }
        for (url in candidates.take(4)) {
            val img = fetcher.get(url, 256 * 1024) ?: continue
            if (img.body.size in 1 until 256 * 1024 && icons.save(domain, img.body)) return
        }
        icons.markMissing(domain)
    }
}
