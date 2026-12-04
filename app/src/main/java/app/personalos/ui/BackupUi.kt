package app.personalos.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.personalos.PersonalOsApp
import app.personalos.data.db.Setting
import app.personalos.export.BackupStatus
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** "hoje 03:30", "ontem 03:30", "há 5 dias". */
fun backupWhen(ms: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val t = Instant.ofEpochMilli(ms).atZone(zone)
    val days = ChronoUnit.DAYS.between(t.toLocalDate(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
    val hm = t.format(DateTimeFormatter.ofPattern("HH:mm"))
    return when {
        days <= 0L -> "hoje $hm"
        days == 1L -> "ontem $hm"
        else -> "há $days dias"
    }
}

/** Ajustes › backup: a pasta do backup automático, o último feito e [fazer agora]. */
@Composable
fun BackupSection(app: PersonalOsApp) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<BackupStatus?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { status = app.backup.status() }

    fun act(block: suspend () -> BackupStatus) {
        busy = true
        scope.launch { try { status = block() } finally { busy = false } }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        context.contentResolver.takePersistableUriPermission(uri, flags)
        act {
            val old = app.db.settings().get(Setting.AUTO_BACKUP_DIR)
            val s = app.backup.setFolder(uri.toString())
            // A pasta antiga não precisa mais de acesso.
            if (old != null && old != uri.toString()) runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
            app.runBackup() // arma o alarme diário
            s
        }
    }

    Column(Modifier.padding(top = 36.dp)) {
        SectionTitle("backup · cópia automática")
        Hairline(Modifier.padding(top = 6.dp))
        val s = status ?: return@Column
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.folder ?: "desligado", fontSize = 15.sp, color = if (s.folder != null) Pal.text else Pal.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.folder != null) {
                    val line = listOfNotNull(
                        s.lastAutoAt?.let { "última ${backupWhen(it)}" } ?: "nenhuma ainda",
                        s.copies?.let { "$it de ${s.keep} guardadas" },
                    ).joinToString("  ·  ")
                    Text(line, style = mono(11, Pal.faint))
                }
            }
            ConsoleButton(if (s.folder == null) "[escolher pasta]" else "[trocar]", Pal.accentLight) { pick.launch(null) }
        }
        if (s.error != null) Text("falhou: ${s.error}", fontSize = 13.sp, color = Pal.danger, modifier = Modifier.padding(top = 4.dp))
        if (s.folder != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ConsoleButton(if (busy) "[copiando…]" else "[fazer agora]") { if (!busy) act { app.backup.run(force = true) } }
                ConsoleButton("[desligar]") {
                    act {
                        val old = app.db.settings().get(Setting.AUTO_BACKUP_DIR)
                        old?.let { runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(it), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } }
                        app.backup.setFolder(null)
                    }
                }
            }
        }
        Hairline(Modifier.padding(top = 4.dp))
        Text(
            "uma cópia por dia, de madrugada (ou ao abrir o app, se passou), com tudo do export. guarda as ${s.keep} últimas e não mexe no resto da pasta. " +
                "para ter cópia fora do celular, sincronize essa pasta com o pc (ex.: syncthing).",
            fontSize = 12.sp, color = Pal.muted, modifier = Modifier.padding(top = 10.dp),
        )
        s.lastExportAt?.let { Text("último export pelo painel: ${backupWhen(it)}.", fontSize = 12.sp, color = Pal.muted, modifier = Modifier.padding(top = 6.dp)) }
    }
}
