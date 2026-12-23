package app.hodie.ui

import android.app.Activity
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import app.hodie.HodieApp
import app.hodie.security.AppLock

/**
 * A tela da trava. É uma janela própria, por cima até de um diálogo que tenha ficado aberto;
 * o que estava na tela continua embaixo, com o formulário como foi deixado.
 */
@Composable
fun LockScreen(lock: AppLock) {
    val activity = LocalActivity.current ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lock.prompts) { lifecycle.withResumed { lock.unlock(activity) } }
    Dialog(
        onDismissRequest = { activity.moveTaskToBack(true) },
        properties = DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier.fillMaxSize().background(Pal.bg),
            verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Logo()
            ConsoleButton("[desbloquear]", Pal.accentLight) { lock.unlock(activity) }
        }
    }
}

/** O H do ícone, na mesma malha. */
@Composable
private fun Logo() = Canvas(Modifier.size(96.dp)) {
    val u = size.minDimension / 50f
    for (x in listOf(9.5f, 40.5f)) drawLine(Pal.text, Offset(x * u, 0f), Offset(x * u, 50 * u), strokeWidth = 7 * u)
    drawCircle(Pal.accent, 6.5f * u, Offset(25 * u, 25 * u))
}

/** Ajustes › segurança: a trava do app. */
@Composable
fun AppLockSection(app: HodieApp) {
    val lock = app.lock
    val activity: Activity = LocalActivity.current ?: return
    Column(Modifier.padding(top = 20.dp)) {
        SectionTitle("trava do app")
        Hairline(Modifier.padding(top = 6.dp))
        val on = lock.enabled
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (on) "pede biometria ou pin" else "sem trava",
                fontSize = 15.sp, color = if (on) Pal.text else Pal.faint, modifier = Modifier.weight(1f),
            )
            if (on || lock.supported) {
                ConsoleButton(if (on) "[desligar trava]" else "[ligar trava]", if (on) Pal.muted else Pal.accentLight) { lock.setEnabled(activity, !on) }
            }
        }
        if (!lock.supported) {
            Text(
                "o celular está sem bloqueio de tela. crie um pin, padrão ou senha nos ajustes do android para usar a trava.",
                fontSize = 13.sp, color = Pal.danger, modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        if (on) {
            Text("travar depois de quanto tempo fora:", fontSize = 13.sp, color = Pal.muted, modifier = Modifier.padding(bottom = 8.dp))
            SegmentRow(
                AppLock.OPTIONS.map { "$it" to if (it == 0) "na hora" else "$it min" },
                "${lock.minutes}",
            ) { lock.setAfter(it.toInt()) }
        }
        Hairline(Modifier.padding(top = 10.dp))
        Text(
            "usa a digital, o rosto ou o pin do próprio celular, e esconde o app na lista de recentes. " +
                "os widgets, as notificações, o compartilhar e os navegadores já autorizados continuam funcionando sem a trava.",
            fontSize = 12.sp, color = Pal.muted, modifier = Modifier.padding(top = 10.dp),
        )
    }
}
