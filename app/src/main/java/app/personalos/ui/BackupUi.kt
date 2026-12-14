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
import app.personalos.export.BackupCrypto
import app.personalos.export.BackupStatus
import app.personalos.server.ServerService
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
                    Text(if (s.encrypted) "cifrado (.zip.age)" else "sem cifra: gere a chave de recuperação acima", style = mono(11, if (s.encrypted) Pal.faint else Pal.danger))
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

/**
 * Ajustes › segurança: a chave de recuperação dos backups (age).
 * A secreta aparece uma vez; só a pública fica guardada, depois de confirmar que a secreta foi guardada.
 */
@Composable
fun RecoveryKeySection(app: PersonalOsApp, onChanged: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf(app.exporter.publicKey) }
    var draft by remember { mutableStateOf<BackupCrypto.KeyPair?>(null) }
    var check by remember { mutableStateOf("") }
    var confirmOff by remember { mutableStateOf(false) }

    fun save(key: String?) = scope.launch {
        app.exporter.setKey(key)
        current = key
        draft = null; check = ""; confirmOff = false
        onChanged()
    }

    Column(Modifier.padding(top = 36.dp)) {
        SectionTitle("segurança · chave de recuperação")
        Hairline(Modifier.padding(top = 6.dp))
        val d = draft
        when {
            d != null -> {
                Text("guarde esta chave agora (gerenciador de senhas ou papel). ela não fica no celular e não aparece de novo.", fontSize = 13.sp, color = Pal.text, modifier = Modifier.padding(top = 12.dp))
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(d.secretKey.chunked(16).joinToString("\n"), style = mono(14, Pal.accentLight), modifier = Modifier.padding(vertical = 12.dp))
                }
                ConsoleButton("[copiar]") {
                    val cm = context.getSystemService(android.content.ClipboardManager::class.java)
                    val clip = android.content.ClipData.newPlainText("chave de recuperação", d.secretKey)
                    // Android 13+: não mostra a chave na prévia da área de transferência.
                    clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
                    cm.setPrimaryClip(clip)
                }
                Text("para confirmar, digite os 4 últimos caracteres:", fontSize = 13.sp, color = Pal.muted, modifier = Modifier.padding(top = 8.dp))
                androidx.compose.material3.OutlinedTextField(
                    value = check, onValueChange = { check = it.take(4).uppercase() }, singleLine = true,
                    textStyle = mono(16, Pal.text), modifier = Modifier.padding(top = 6.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val ok = check == d.secretKey.takeLast(4)
                    ConsoleButton("[guardei a chave]", if (ok) Pal.accentLight else Pal.faint) { if (ok) save(d.publicKey) }
                    ConsoleButton("[cancelar]") { draft = null; check = "" }
                }
            }
            current != null -> {
                Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("backups criptografados", fontSize = 15.sp, color = Pal.text)
                        Text(current!!.take(12) + "…" + current!!.takeLast(6), style = mono(11, Pal.faint))
                    }
                    ConsoleButton("[trocar]") { draft = BackupCrypto.generate() }
                }
                if (confirmOff) {
                    Text("os próximos backups saem sem cifra. os já feitos continuam precisando da chave.", fontSize = 13.sp, color = Pal.danger)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ConsoleButton("[desligar mesmo]", Pal.danger) { save(null) }
                        ConsoleButton("[cancelar]") { confirmOff = false }
                    }
                } else {
                    ConsoleButton("[desligar]") { confirmOff = true }
                }
            }
            else -> Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("backups sem cifra", fontSize = 15.sp, color = Pal.faint, modifier = Modifier.weight(1f))
                ConsoleButton("[gerar chave]", Pal.accentLight) { draft = BackupCrypto.generate() }
            }
        }
        Hairline(Modifier.padding(top = 4.dp))
        Text(
            "com a chave, o export e a cópia automática saem cifrados (.zip.age, formato age). para restaurar, a chave é digitada aqui no celular. " +
                "no pc, abre com: age -d -i chave.txt arquivo.zip.age > arquivo.zip. sem a chave, o backup cifrado não volta.",
            fontSize = 12.sp, color = Pal.muted, modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/**
 * Ajustes › segurança: banco cifrado no aparelho (SQLCipher, TASKS 2.5).
 * A troca só acontece ao abrir o app, antes do banco ser usado; por isso o app fecha e abre de novo.
 */
@Composable
fun DatabaseCipherSection(app: PersonalOsApp) {
    val sec = app.security
    if (!sec.supported) return
    val context = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    val on = sec.encrypted

    Column(Modifier.padding(top = 36.dp)) {
        SectionTitle("segurança · banco cifrado")
        Hairline(Modifier.padding(top = 6.dp))
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (on) "banco cifrado (sqlcipher)" else "banco sem cifra",
                fontSize = 15.sp, color = if (on) Pal.text else Pal.faint, modifier = Modifier.weight(1f),
            )
            if (!confirm) ConsoleButton(if (on) "[tirar a cifra]" else "[cifrar]", if (on) Pal.muted else Pal.accentLight) { confirm = true }
        }
        sec.lastError?.let {
            Text("a última conversão falhou e nada mudou: $it", fontSize = 13.sp, color = Pal.danger, modifier = Modifier.padding(bottom = 8.dp))
        }
        if (confirm) {
            Text(
                if (on) "o banco volta a ser um sqlite comum, protegido só pela criptografia do android. o app fecha e abre de novo."
                else "o app fecha, converte o banco e abre de novo. a conversão confere tudo antes de trocar; se falhar, nada muda. " +
                    "a senha do banco fica no keystore do celular: se o android perder essa chave, o banco não abre e só os backups trazem os dados de volta. " +
                    "antes, confira que o backup automático está em dia.",
                fontSize = 13.sp, color = if (on) Pal.text else Pal.danger,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ConsoleButton(if (on) "[tirar e reabrir]" else "[cifrar e reabrir]", Pal.accentLight) {
                    sec.request(!on)
                    restartApp(context, app)
                }
                ConsoleButton("[cancelar]") { confirm = false }
            }
        }
        Hairline(Modifier.padding(top = 4.dp))
        Text(
            "o android já cifra os arquivos do app com a tela de bloqueio. a cifra do banco protege também contra quem tem root no celular. " +
                "o export e o backup continuam saindo com o banco sem cifra dentro do .zip, que vai cifrado pela chave de recuperação.",
            fontSize = 12.sp, color = Pal.muted, modifier = Modifier.padding(top = 10.dp),
        )
    }
}

/** Fecha o banco e o processo e abre o app de novo (a conversão do banco roda na abertura). */
private fun restartApp(context: android.content.Context, app: PersonalOsApp) {
    if (ServerService.state.value is ServerService.State.Running) {
        ServerService.stop(context)
    }
    runCatching { app.db.close() }
    val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    context.startActivity(intent)
    Runtime.getRuntime().exit(0)
}
