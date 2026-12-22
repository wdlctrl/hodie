package app.personalos.data.tasks

import app.personalos.data.books.BookRepository
import app.personalos.data.books.BookView
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.ProjectBook
import app.personalos.data.db.ProjectLink
import app.personalos.data.links.LinkInput
import app.personalos.data.links.LinkRepository
import app.personalos.data.links.LinkView
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.serialization.Serializable

/** O material de consulta de um projeto ou área: links e livros ligados a ele. */
@Serializable
data class Material(val links: List<LinkView> = emptyList(), val books: List<BookView> = emptyList())

/** Ligar um link: um que já existe ([linkId]) ou um endereço novo ([url], salvo em Links). */
@Serializable
data class MaterialLinkRequest(val linkId: Long? = null, val url: String? = null)

@Serializable
data class MaterialBookRequest(val bookId: Long)

class ProjectMaterial(
    private val db: AppDatabase,
    private val links: LinkRepository,
    private val books: BookRepository,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.material()

    suspend fun get(projectId: Long): Material {
        project(projectId)
        return Material(
            links = dao.links(projectId).mapNotNull { links.get(it.linkId) },
            books = dao.books(projectId).mapNotNull { books.get(it.bookId) },
        )
    }

    /** Para o app: muda quando a ligação, os links ou os livros mudam. */
    fun observe(projectId: Long): Flow<Material> = combine(
        dao.observeLinks(projectId), dao.observeBooks(projectId), links.observeBoard(), books.observeShelf(),
    ) { pl, pb, board, shelf ->
        val ls = (board.unread + board.archived).associateBy { it.id }
        val bs = (shelf.reading + shelf.queue + shelf.finished).associateBy { it.id }
        Material(pl.mapNotNull { ls[it.linkId] }, pb.mapNotNull { bs[it.bookId] })
    }

    suspend fun addLink(projectId: Long, r: MaterialLinkRequest): Material {
        project(projectId)
        val id = when {
            r.linkId != null -> (links.get(r.linkId) ?: throw BadInput("Link não encontrado.")).id
            !r.url.isNullOrBlank() -> links.create(LinkInput(r.url.trim())).id
            else -> throw BadInput("Falta o link.")
        }
        dao.addLink(ProjectLink(projectId, id, now()))
        return get(projectId)
    }

    suspend fun removeLink(projectId: Long, linkId: Long): Material {
        dao.removeLink(projectId, linkId)
        return get(projectId)
    }

    suspend fun addBook(projectId: Long, r: MaterialBookRequest): Material {
        project(projectId)
        books.get(r.bookId) ?: throw BadInput("Livro não encontrado.")
        dao.addBook(ProjectBook(projectId, r.bookId, now()))
        return get(projectId)
    }

    suspend fun removeBook(projectId: Long, bookId: Long): Material {
        dao.removeBook(projectId, bookId)
        return get(projectId)
    }

    private suspend fun project(id: Long) {
        val t = db.tasks().get(id) ?: throw NoSuchElementException()
        if (t.parentId != null || t.kind !in app.personalos.data.db.Task.KINDS) throw BadInput("Material só em projeto ou área.")
    }
}
