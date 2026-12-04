package app.personalos.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.personalos.PersonalOsApp
import app.personalos.R
import app.personalos.ui.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Mantém o servidor do painel vivo com o app em segundo plano (PLANO.md 2.1).
 * Liga e desliga pelo botão do app ou pela ação "Desligar" da notificação.
 */
class ServerService : Service() {

    private var server: WebServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        if (server == null) {
            val result = runCatching { WebServer(application as PersonalOsApp).also { it.start() } }
            result.onSuccess {
                server = it
                _state.value = State.Running(it.port)
            }.onFailure {
                _state.value = State.Failed(it.message ?: "erro ao iniciar")
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        if (_state.value is State.Running) _state.value = State.Stopped
        super.onDestroy()
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Painel web", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ServerService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val address = Network.localIpv4()?.let { "http://$it:${WebServer.DEFAULT_PORT}" } ?: "sem rede local"
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Painel web ativo")
            .setContentText(address)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "Desligar", stop)
            .build()
    }

    sealed interface State {
        data object Stopped : State
        data class Running(val port: Int) : State
        data class Failed(val message: String) : State
    }

    companion object {
        private const val CHANNEL = "server"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "app.personalos.STOP_SERVER"

        private val _state = MutableStateFlow<State>(State.Stopped)
        val state: StateFlow<State> = _state.asStateFlow()

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, ServerService::class.java))

        fun stop(context: Context) =
            context.startService(Intent(context, ServerService::class.java).setAction(ACTION_STOP))
    }
}
