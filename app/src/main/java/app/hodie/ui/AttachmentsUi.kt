package app.hodie.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import app.hodie.HodieApp
import app.hodie.data.tasks.AttachmentView
import app.hodie.data.tasks.BadInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Um arquivo escolhido numa tarefa ainda não salva. */
data class PickedFile(val uri: Uri, val name: String)

private fun nameOf(context: Context, uri: Uri): String = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null }
}.getOrNull() ?: uri.lastPathSegment ?: "arquivo"

/** Copia o arquivo para o app; o original fica onde está. Devolve a mensagem de erro, ou null. */
suspend fun attach(app: HodieApp, taskId: Long, f: PickedFile): String? = withContext(Dispatchers.IO) {
    try {
        val input = app.contentResolver.openInputStream(f.uri) ?: return@withContext "Não deu para ler ${f.name}."
        input.use { app.attachments.add(taskId, f.name, app.contentResolver.getType(f.uri), it) }
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: BadInput) {
        "${f.name}: ${e.message}"
    } catch (_: Exception) {
        "Não deu para anexar ${f.name}."
    }
}

/** Abre no app que o Android escolher; null se abriu, ou a mensagem de erro. */
private suspend fun open(context: Context, app: HodieApp, a: AttachmentView): String? {
    val (_, file) = app.attachments.open(a.id) ?: return "O arquivo ${a.name} não está mais no celular."
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file, a.name)
    val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, a.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    view.clipData = ClipData.newRawUri(a.name, uri)
    return try {
        context.startActivity(view)
        null
    } catch (_: ActivityNotFoundException) {
        "Nenhum app neste celular abre ${a.name}."
    }
}

/**
 * Os anexos no formulário. Com [taskId], anexar e tirar valem na hora (como as subtarefas);
 * numa tarefa nova, os arquivos esperam em [pending] até salvar.
 */
@Composable
fun AttachmentsSection(app: HodieApp, taskId: Long?, saved: List<AttachmentView>, pending: MutableList<PickedFile>, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<AttachmentView?>(null) }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            error = null
            busy = true
            try {
                val files = withContext(Dispatchers.IO) { uris.map { PickedFile(it, nameOf(context, it)) } }
                if (taskId == null) pending.addAll(files)
                else error = files.mapNotNull { attach(app, taskId, it) }.joinToString("\n").ifEmpty { null }
            } finally {
                busy = false
            }
            onChanged()
        }
    }

    val n = saved.size + pending.size
    Labeled("Anexos" + if (n > 0) " · $n" else "") {
        Column {
            for (a in saved) FileRow(a.name, Format.fileSize(a.size), onOpen = { scope.launch { error = open(context, app, a) } }) { removing = a }
            for (f in pending.toList()) FileRow(f.name, "vai ao salvar", onOpen = null) { pending.remove(f) }
            error?.let { Text(it, color = Pal.danger, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp)) }
            if (busy) Text("copiando…", style = mono(11, Pal.muted), modifier = Modifier.padding(horizontal = 4.dp, vertical = 14.dp))
            else ConsoleButton("[anexar arquivo]", Pal.accentLight, onClickLabel = "Escolher arquivos para anexar") { pick.launch(arrayOf("*/*")) }
        }
    }

    removing?.let { a ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Apagar anexo?") },
            text = { Text("\"${a.name}\" some do hodie. O arquivo de onde ele veio não muda.") },
            confirmButton = {
                TextButton(onClick = { removing = null; scope.launch { app.attachments.delete(a.id); onChanged() } }) { Text("Apagar", color = Pal.danger) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun FileRow(name: String, detail: String, onOpen: (() -> Unit)?, onRemove: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 44.dp)
                .then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClickLabel = "Abrir", onClick = onOpen) else Modifier),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            ClipIcon(Pal.muted)
            // Corta no meio para a extensão continuar à vista.
            Text(name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.weight(1f))
            Text(detail, style = mono(11, Pal.faint))
        }
        TextButton(onClick = onRemove) {
            Text("✕", color = Pal.muted, modifier = Modifier.semantics { contentDescription = "Apagar anexo $name" })
        }
    }
}
