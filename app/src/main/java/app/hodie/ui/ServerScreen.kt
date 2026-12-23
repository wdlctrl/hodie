package app.hodie.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hodie.HodieApp
import app.hodie.server.Network
import app.hodie.server.RestoreManager
import app.hodie.server.ServerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Ajustes › painel: liga e desliga, o endereço, o certificado e os navegadores pareados. */
@Composable
fun PanelSection(app: HodieApp) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val state by ServerService.state.collectAsStateWithLifecycle()
    val browsers by app.db.pairedBrowsers().observeActive().collectAsStateWithLifecycle(emptyList())
    val s = state
    val running = s is ServerService.State.Running

    Column(Modifier.padding(top = 20.dp)) {
        Hairline()
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(if (running) Pal.accent else Pal.box))
            Text(if (running) "ligado" else "desligado", fontSize = 16.sp, modifier = Modifier.padding(start = 10.dp).weight(1f))
            if (running) ConsoleButton("[desligar]", onClickLabel = "Desligar o painel") { ServerService.stop(context) }
            else ConsoleButton("[ligar]", Pal.accentLight, onClickLabel = "Ligar o painel") { ServerService.start(context) }
        }
        Hairline()
        when (s) {
            is ServerService.State.Running -> {
                val ip = Network.localIpv4()
                if (ip == null) Note("sem wi-fi: conecte o celular à rede.")
                else {
                    Note("abra no navegador do pc, na mesma rede:")
                    SelectionContainer {
                        Text("https://$ip:${s.port}", style = mono(18, Pal.accentLight), modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            is ServerService.State.Failed -> Note("não ligou: ${s.message}", Pal.danger)
            ServerService.State.Stopped -> Note("liga só quando você pede, e só na rede local.")
        }
    }
    AuthoritySection(app, running)
    Column(Modifier.padding(top = 36.dp)) {
        SectionTitle("navegadores pareados")
        Hairline(Modifier.padding(top = 6.dp))
        if (browsers.isEmpty()) Note("nenhum ainda.")
        for (b in browsers) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(b.name, fontSize = 15.sp)
                    Text("visto ${backupWhen(b.lastSeenAt)}", style = mono(11), modifier = Modifier.padding(top = 2.dp))
                }
                ConsoleButton("[revogar]", onClickLabel = "Revogar ${b.name}") {
                    scope.launch { app.db.pairedBrowsers().revoke(b.id, System.currentTimeMillis()) }
                }
            }
            Hairline()
        }
    }
}

@Composable
private fun Note(text: String, color: Color = Pal.muted) =
    Text(text, fontSize = 13.sp, color = color, modifier = Modifier.padding(top = 10.dp))

/** Salva a autoridade do painel, para instalar no PC e o navegador parar de avisar. */
@Composable
private fun AuthoritySection(app: HodieApp, running: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/x-x509-ca-cert")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            saved = null
            error = null
            runCatching {
                withContext(Dispatchers.IO) {
                    val pem = app.panelTls.authorityPem()
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "não consegui abrir o arquivo" }
                        .use { it.write(pem.toByteArray()) }
                    app.panelTls.authority().fingerprint
                }
            }.onSuccess { saved = it }.onFailure { error = it.message ?: "erro ao salvar" }
        }
    }
    Column(Modifier.padding(top = 36.dp)) {
        SectionTitle("certificado para o pc")
        Hairline(Modifier.padding(top = 6.dp))
        Note("instale uma vez em cada pc, como autoridade certificadora, e o navegador para de avisar que a conexão não é particular. só vale para endereços de rede local.")
        ConsoleButton("[salvar certificado]", Pal.accentLight) { save.launch("hodie-painel.crt") }
        saved?.let {
            Note("salvo. ao instalar, confira a impressão digital (sha-256):")
            CertFingerprint(it)
        }
        error?.let { Note("falhou: $it", Pal.danger) }
        if (running) app.panelTls.fingerprintOrNull()?.let {
            Note("sem instalar, confira no aviso do navegador se a impressão digital do painel é esta e aceite:")
            CertFingerprint(it)
        }
    }
}

/** SHA-256 do certificado do painel em 4 linhas, para conferir com o que o navegador mostra. */
@Composable
internal fun CertFingerprint(fp: String) {
    SelectionContainer {
        Text(
            fp.split(':').chunked(8).joinToString("\n") { it.joinToString(":") },
            style = mono(12, Pal.soft), modifier = Modifier.padding(top = 6.dp),
        )
    }
}

private val TABLE_LABELS = mapOf(
    "tasks" to "tarefas", "task_attachments" to "anexos", "habits" to "hábitos", "habit_checks" to "marcações de hábito",
    "books" to "livros", "links" to "links", "captures" to "capturas",
)

@Composable
internal fun RestoreDialog(req: RestoreManager.Request, app: HodieApp) {
    val summary = req.summary
    if (req.encrypted || summary == null) return UnlockDialog(req, app)
    val counts = summary.counts
    val main = TABLE_LABELS.mapNotNull { (table, label) -> counts[table]?.let { "$it $label" } }
    val total = counts.values.sum()
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Restaurar backup?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pedido por ${req.browserName}.")
                summary.exportedAt?.let { Text("Backup de ${it.take(16).replace('T', ' ')} (UTC).") }
                Text(if (main.isEmpty()) "$total registros." else main.joinToString(", ") + " ($total registros no total).")
                Text(
                    "Todos os dados atuais serão substituídos. Uma cópia do banco atual fica guardada no celular.",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        confirmButton = { TextButton(onClick = { app.restore.approve(req.id) }) { Text("Restaurar") } },
        dismissButton = { TextButton(onClick = { app.restore.deny(req.id) }) { Text("Recusar") } },
    )
}

/** Backup cifrado: a chave de recuperação é digitada aqui, no celular, nunca no navegador. */
@Composable
private fun UnlockDialog(req: RestoreManager.Request, app: HodieApp) {
    val scope = rememberCoroutineScope()
    var key by remember(req.id) { mutableStateOf("") }
    var error by remember(req.id) { mutableStateOf<String?>(null) }
    var busy by remember(req.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text("Backup criptografado") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${req.browserName} enviou um backup criptografado. Digite a chave de recuperação (AGE-SECRET-KEY-1…) para abrir.")
                OutlinedTextField(
                    value = key, onValueChange = { key = it; error = null },
                    label = { Text("Chave de recuperação") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                    ),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = key.isNotBlank() && !busy, onClick = {
                busy = true
                scope.launch { error = app.restore.unlock(req.id, key); busy = false }
            }) { Text(if (busy) "Abrindo…" else "Abrir") }
        },
        dismissButton = { TextButton(onClick = { app.restore.deny(req.id) }) { Text("Recusar") } },
    )
}

/** Pedidos do painel que precisam do celular; aparecem por cima de qualquer tela. */
@Composable
fun PanelRequests(app: HodieApp) {
    val scope = rememberCoroutineScope()
    val pending by app.pairing.pending.collectAsStateWithLifecycle()
    val restoreRequest by app.restore.pending.collectAsStateWithLifecycle()
    pending.firstOrNull()?.let { req ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Autorizar ${req.browserName}?") },
            text = {
                // Rola: em paisagem a impressão digital não cabe inteira.
                Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    Text("Confira se o código é o mesmo que aparece no navegador:")
                    Text(
                        req.code.chunked(3).joinToString(" "),
                        style = MaterialTheme.typography.displaySmall,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    app.panelTls.fingerprintOrNull()?.let {
                        Text(
                            "Certificado do painel (SHA-256), o mesmo que o navegador mostra:",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                        CertFingerprint(it)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { scope.launch { app.pairing.approve(req.id) } }) { Text("Autorizar") }
            },
            dismissButton = {
                TextButton(onClick = { app.pairing.deny(req.id) }) { Text("Recusar") }
            },
        )
    }

    // Só depois do pareamento, para nunca empilhar dois diálogos.
    if (pending.isEmpty()) restoreRequest?.let { req -> RestoreDialog(req, app) }
}
