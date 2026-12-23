package app.hodie.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.hodie.HodieApp
import app.hodie.server.Network
import app.hodie.server.RestoreManager
import app.hodie.server.ServerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@Composable
fun ServerScreen(app: HodieApp, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val state by ServerService.state.collectAsStateWithLifecycle()
    val browsers by app.db.pairedBrowsers().observeActive().collectAsStateWithLifecycle(emptyList())
    val running = state is ServerService.State.Running

    Column(
        Modifier.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Voltar") }
            Text("Painel e backup", style = MaterialTheme.typography.headlineSmall)
        }

        LazyColumn(Modifier.weight(1f)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Painel web", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Switch(
                                    checked = running,
                                    onCheckedChange = { on -> if (on) ServerService.start(context) else ServerService.stop(context) },
                                )
                            }
                            when (val s = state) {
                                is ServerService.State.Running -> {
                                    val ip = Network.localIpv4()
                                    SelectionContainer {
                                        Text(
                                            if (ip != null) "https://$ip:${s.port}" else "Sem Wi-Fi: conecte o celular à rede",
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.titleLarge,
                                        )
                                    }
                                    Text(
                                        "Abra esse endereço no navegador do PC. Sem o certificado abaixo instalado, ele avisa que a conexão não é particular: " +
                                            "confira se a impressão digital (SHA-256) é esta e aceite.",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    app.panelTls.fingerprintOrNull()?.let { CertFingerprint(it) }
                                }
                                is ServerService.State.Failed -> Text("Falhou: ${s.message}", color = MaterialTheme.colorScheme.error)
                                ServerService.State.Stopped -> Text("Desligado", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    AuthorityCard(app)
                    Text("Navegadores pareados", style = MaterialTheme.typography.titleMedium)
                    if (browsers.isEmpty()) {
                        Text("Nenhum ainda.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            items(browsers, key = { it.id }) { b ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(b.name)
                        Text(
                            "visto por último: " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                .format(Date(b.lastSeenAt)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    TextButton(onClick = {
                        scope.launch { app.db.pairedBrowsers().revoke(b.id, System.currentTimeMillis()) }
                    }) { Text("Revogar") }
                }
                HorizontalDivider()
            }
        }
    }
}

/** Salva a autoridade do painel, para instalar no PC e o navegador parar de avisar. */
@Composable
private fun AuthorityCard(app: HodieApp) {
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
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Certificado para o PC", style = MaterialTheme.typography.titleMedium)
            Text(
                "Instale uma vez em cada PC, como autoridade certificadora, e o navegador para de avisar. " +
                    "Só vale para endereços de rede local.",
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { save.launch("hodie-painel.crt") }) { Text("Salvar certificado") }
            saved?.let {
                Text("Salvo. Ao instalar, confira a impressão digital (SHA-256):", style = MaterialTheme.typography.bodySmall)
                CertFingerprint(it)
            }
            error?.let { Text("Falhou: $it", color = MaterialTheme.colorScheme.error) }
        }
    }
}

/** SHA-256 do certificado do painel em 4 linhas, para conferir com o que o navegador mostra. */
@Composable
internal fun CertFingerprint(fp: String) {
    SelectionContainer {
        Text(
            fp.split(':').chunked(8).joinToString("\n") { it.joinToString(":") },
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private val TABLE_LABELS = mapOf(
    "tasks" to "tarefas", "habits" to "hábitos", "habit_checks" to "marcações de hábito",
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
