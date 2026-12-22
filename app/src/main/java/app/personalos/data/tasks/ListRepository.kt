package app.personalos.data.tasks

import androidx.room.withTransaction
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Setting
import app.personalos.data.db.Task
import app.personalos.data.links.webUrl
import java.text.Normalizer

/**
 * Listas de compras: uma lista é uma tarefa com kind "list" e os itens são as filhas.
 * Um item está por comprar, comprado (completed_at) ou fora da lista (later), guardado como sugestão
 * com a última quantidade e o link. Cada nome existe uma vez por lista: escrever de novo traz o mesmo item.
 *
 * Criar, renomear e apagar a lista, e marcar ou apagar um item, são do [TaskRepository].
 */
class ListRepository(
    private val db: AppDatabase,
    private val now: () -> Long = System::currentTimeMillis,
    /** Um item ganhou link (busca o ícone do site em segundo plano). */
    private val onUrlAdded: () -> Unit = {},
) {
    private val dao get() = db.tasks()

    /** Como desfazer uma captura: os itens novos somem, os que já existiam voltam a ser como eram. */
    class Undo internal constructor(internal val listId: Long, internal val newList: Boolean, internal val created: List<Long>, internal val before: List<Task>)
    class Captured(val listId: Long, val listName: String, val undo: Undo)

    /** Põe os itens de [text] na lista ("leite, 2x pão"). */
    suspend fun add(listId: Long, text: String) {
        if (text.length > 2000) throw BadInput("Texto longo demais para a lista.")
        put(ItemParser.parse(text)) { list(listId) to false }
    }

    /** Pela Inbox: na lista [name] (criada se não existe) ou, sem nome, na padrão. */
    suspend fun capture(name: String?, items: List<ItemInput>): Captured =
        put(items) { if (name == null) defaultList() else named(name) }

    private suspend fun put(raw: List<ItemInput>, target: suspend () -> Pair<Task, Boolean>): Captured {
        if (raw.isEmpty()) throw BadInput("Nada para pôr na lista.")
        val items = raw.map(::clean)
        val result = db.withTransaction {
            val (list, newList) = target()
            val existing = dao.children(list.id).associateByTo(HashMap()) { key(it.title) }
            val before = LinkedHashMap<Long, Task>()
            val created = LinkedHashSet<Long>()
            for (i in items) {
                val t = now()
                val old = existing[key(i.name)]
                val row = if (old == null) {
                    val new = Task(
                        parentId = list.id, title = i.name, quantity = i.quantity, url = i.url,
                        position = dao.nextPosition(list.id), createdAt = t, updatedAt = t,
                    )
                    new.copy(id = dao.insert(new)).also { created += it.id }
                } else {
                    if (old.id !in created) before.putIfAbsent(old.id, old)
                    val open = old.completedAt == null && !old.later
                    old.copy(
                        quantity = i.quantity ?: old.quantity, url = i.url ?: old.url,
                        completedAt = null, later = false,
                        position = if (open) old.position else dao.nextPosition(list.id), updatedAt = t,
                    ).also { dao.update(it) }
                }
                existing[key(i.name)] = row
            }
            Captured(list.id, list.title, Undo(list.id, newList, created.toList(), before.values.toList()))
        }
        if (items.any { it.url != null }) onUrlAdded()
        return result
    }

    suspend fun undo(u: Undo) = db.withTransaction {
        for (id in u.created) dao.delete(id)
        for (t in u.before) if (dao.get(t.id) != null) dao.update(t)
        // A lista que nasceu com a captura some junto, se ninguém pôs mais nada nela.
        if (u.newList && dao.children(u.listId).isEmpty()) dao.delete(u.listId)
    }

    /** Muda nome, quantidade e link (vazio apaga). */
    suspend fun edit(id: Long, input: ItemInput) {
        val i = clean(input)
        db.withTransaction {
            val old = item(id)
            if (dao.children(old.parentId!!).any { it.id != id && key(it.title) == key(i.name) }) {
                throw BadInput("\"${i.name}\" já está nesta lista ou nas sugestões dela.")
            }
            dao.update(old.copy(title = i.name, quantity = i.quantity, url = i.url, updatedAt = now()))
        }
        if (i.url != null) onUrlAdded()
    }

    /** Traz uma sugestão de volta para a lista, por comprar, ou tira o item da lista (fica como sugestão). */
    suspend fun setOnList(id: Long, on: Boolean) = db.withTransaction {
        val old = item(id)
        if (on == !old.later) return@withTransaction
        dao.update(
            if (on) old.copy(later = false, completedAt = null, position = dao.nextPosition(old.parentId), updatedAt = now())
            else old.copy(later = true, completedAt = null, updatedAt = now()),
        )
    }

    /** Tira os comprados da lista; ficam como sugestão. */
    suspend fun clearBought(listId: Long) = db.withTransaction {
        list(listId)
        for (t in dao.children(listId)) {
            if (t.completedAt != null && !t.later) dao.update(t.copy(later = true, completedAt = null, updatedAt = now()))
        }
    }

    private suspend fun list(id: Long): Task =
        dao.get(id)?.takeIf { it.kind == Task.KIND_LIST && it.parentId == null } ?: throw NoSuchElementException()

    private suspend fun item(id: Long): Task {
        val t = dao.get(id) ?: throw NoSuchElementException()
        list(t.parentId ?: throw NoSuchElementException())
        return t
    }

    private suspend fun allLists() = dao.all().filter { it.kind == Task.KIND_LIST && it.parentId == null }.sortedBy { it.position }

    private suspend fun named(name: String): Pair<Task, Boolean> =
        allLists().firstOrNull { key(it.title) == key(name) }?.let { it to false } ?: (create(name) to true)

    /** A lista do "c:". Guardada pelo id, para continuar valendo se for renomeada; na primeira vez, "mercado". */
    private suspend fun defaultList(): Pair<Task, Boolean> {
        val saved = db.settings().get(DEFAULT_KEY)?.toLongOrNull()?.let { dao.get(it) }?.takeIf { it.kind == Task.KIND_LIST }
        if (saved != null) return saved to false
        return named(DEFAULT_NAME).also { db.settings().put(Setting(DEFAULT_KEY, it.first.id.toString())) }
    }

    private suspend fun create(name: String): Task {
        val t = now()
        val new = Task(title = name, kind = Task.KIND_LIST, position = dao.nextPosition(null), createdAt = t, updatedAt = t)
        return new.copy(id = dao.insert(new))
    }

    private fun clean(i: ItemInput): ItemInput {
        val name = i.name.trim()
        if (name.isEmpty()) throw BadInput("O item precisa de um nome.")
        if (name.length > 200) throw BadInput("Nome longo demais.")
        val quantity = i.quantity?.trim()?.ifEmpty { null }
        if (quantity != null && quantity.length > 40) throw BadInput("Quantidade longa demais.")
        return ItemInput(name, quantity, i.url?.trim()?.ifEmpty { null }?.let(::webUrl))
    }

    companion object {
        const val DEFAULT_KEY = "default_list"
        const val DEFAULT_NAME = "mercado"

        /** Mesmo item: sem diferenciar maiúsculas nem acentos. */
        internal fun key(s: String): String =
            Normalizer.normalize(s.trim(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
    }
}
