package app.personalos.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.personalos.PersonalOsApp
import app.personalos.data.db.Capture
import app.personalos.data.inbox.CaptureResult
import app.personalos.data.inbox.ShareText
import app.personalos.data.tasks.BadInput
import kotlinx.coroutines.launch

/**
 * Recebe o "Compartilhar" de outros apps: salva na Inbox e mostra só a faixa
 * "Salvo em … · Alterar" por cima do app de origem. Tocar fora fecha.
 */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raw = if (intent?.action == Intent.ACTION_SEND) {
            ShareText.compose(intent.getCharSequenceExtra(Intent.EXTRA_TEXT), intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT))
        } else null
        val app = application as PersonalOsApp
        setContent {
            AppTheme { ShareOverlay(app, raw, onDone = ::finish) }
        }
    }
}

@Composable
private fun ShareOverlay(app: PersonalOsApp, raw: String?, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<CaptureResult?>(null) }
    var error by remember { mutableStateOf(if (raw == null) "Nada para salvar: o app não mandou texto nem link." else null) }

    // Recriar a tela (girar o celular) não pode salvar duas vezes.
    LaunchedEffect(Unit) {
        if (raw == null || saved != null) return@LaunchedEffect
        try {
            saved = app.inbox.capture(raw, Capture.ORIGIN_SHARE)
        } catch (e: BadInput) {
            error = e.message
        }
    }

    Box(
        Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDone),
        contentAlignment = Alignment.BottomCenter,
    ) {
        val mod = Modifier.navigationBarsPadding().padding(12.dp)
        val s = saved
        when {
            s != null -> CaptureToast(
                s, app.tasks.today(),
                onMove = { module ->
                    scope.launch {
                        saved = runCatching { app.inbox.move(s.captureId, module) }.getOrElse { e -> error = e.message; s }
                    }
                },
                onClose = onDone,
                modifier = mod,
            )
            error != null -> Row(
                mod.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.text)
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(error!!, color = Pal.bg, fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onDone) { Text("Fechar", color = Pal.onAccent) }
            }
            else -> Text(
                "Salvando na Inbox…", color = Pal.bg, fontSize = 14.sp,
                modifier = mod.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.text).padding(16.dp),
            )
        }
    }
}
