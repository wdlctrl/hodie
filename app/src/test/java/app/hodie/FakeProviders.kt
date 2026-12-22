package app.hodie

import android.Manifest
import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.CalendarContract
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowContentResolver
import java.io.File

/** Uma pasta do aparelho atrás do seletor do Android (SAF): os documentos são arquivos de [root]. */
class FakeDocuments : DocumentsProvider() {
    lateinit var root: File
    override fun onCreate() = true
    private fun file(id: String) = if (id == ROOT) root else File(root, id)
    private fun cursor(projection: Array<out String>?, vararg files: Pair<String, File>) =
        MatrixCursor(projection ?: arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS)).apply {
            for ((id, f) in files) newRow()
                .add(Document.COLUMN_DOCUMENT_ID, id).add(Document.COLUMN_DISPLAY_NAME, f.name)
                .add(Document.COLUMN_MIME_TYPE, if (f.isDirectory) Document.MIME_TYPE_DIR else "application/zip")
                .add(Document.COLUMN_FLAGS, Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_WRITE)
        }
    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: arrayOf("root_id"))
    override fun queryDocument(id: String, projection: Array<out String>?): Cursor = cursor(projection, id to file(id))
    override fun queryChildDocuments(parent: String, projection: Array<out String>?, sort: String?): Cursor =
        cursor(projection, *root.listFiles().orEmpty().map { it.name to it }.toTypedArray())
    override fun isChildDocument(parent: String, id: String) = parent == ROOT
    override fun createDocument(parent: String, mime: String, name: String): String = name.also { File(root, it).createNewFile() }
    override fun deleteDocument(id: String) { file(id).delete() }
    override fun openDocument(id: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(id), ParcelFileDescriptor.parseMode(mode))

    companion object {
        const val AUTHORITY = "app.hodie.test.documents"
        const val ROOT = "primary:Backups/hodie"
        val TREE: String = DocumentsContract.buildTreeDocumentUri(AUTHORITY, ROOT).toString()

        fun install(root: File) {
            val info = ProviderInfo().apply {
                authority = AUTHORITY; exported = true; grantUriPermissions = true
                readPermission = Manifest.permission.MANAGE_DOCUMENTS; writePermission = Manifest.permission.MANAGE_DOCUMENTS
            }
            val docs = Robolectric.buildContentProvider(FakeDocuments::class.java).create(info).get().also { it.root = root }
            ShadowContentResolver.registerProviderInternal(AUTHORITY, Bridge(docs).also { it.attachInfo(docs.context, info) })
        }
    }
}

/** O Robolectric consulta pelo formato antigo, que o DocumentsProvider recusa; aqui vira o novo. */
private class Bridge(private val docs: FakeDocuments) : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? =
        docs.query(uri, projection, null, null)
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = docs.call(method, arg, extras)
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? = docs.openFile(uri, mode)
    override fun getType(uri: Uri): String? = docs.getType(uri)
    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}

/** Para o trabalho em segundo plano e só então fecha o banco: sem isso, o erro dele cai no teste seguinte. */
fun HodieApp.shutdown() {
    runBlocking { withTimeoutOrNull(5_000) { appScope.coroutineContext.job.cancelAndJoin() } }
    db.close()
}

/** O calendário do Android com eventos de hoje: título → (início, fim) em ms. */
class FakeCalendar : ContentProvider() {
    var events: List<Triple<String, Long, Long>> = emptyList()
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor {
        val c = MatrixCursor(projection!!)
        if (uri.path.orEmpty().startsWith("/instances")) events.forEachIndexed { i, (title, begin, end) ->
            c.newRow().add(CalendarContract.Instances.EVENT_ID, i + 1L).add(CalendarContract.Instances.CALENDAR_ID, 1L)
                .add(CalendarContract.Instances.TITLE, title).add(CalendarContract.Instances.BEGIN, begin).add(CalendarContract.Instances.END, end)
                .add(CalendarContract.Instances.ALL_DAY, 0).add(CalendarContract.Instances.STATUS, CalendarContract.Events.STATUS_CONFIRMED)
        } else c.newRow().add(CalendarContract.Calendars._ID, 1L).add(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, "Blocos")
        return c
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, v: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        fun install(vararg events: Triple<String, Long, Long>) {
            val p = Robolectric.buildContentProvider(FakeCalendar::class.java).create(CalendarContract.AUTHORITY).get()
            p.events = events.toList()
            ShadowContentResolver.registerProviderInternal(CalendarContract.AUTHORITY, p)
        }
    }
}
