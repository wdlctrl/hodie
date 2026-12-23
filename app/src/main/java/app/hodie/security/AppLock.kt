package app.hodie.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Trava do app (TASKS 2.6): depois de um tempo fora, a tela só abre com a biometria ou o PIN do celular.
 * É uma trava de tela, não cifra. Fica só neste aparelho: não entra no export nem na restauração.
 * O estado é do Compose para a tela ser coberta no mesmo quadro em que o app volta.
 */
class AppLock(
    private val prefs: SharedPreferences,
    /** O celular tem PIN, padrão ou senha. Sem isso não há com o que destravar, e a trava não vale. */
    private val deviceSecure: () -> Boolean,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    var enabled by mutableStateOf(prefs.getBoolean(KEY_ON, false))
        private set
    var minutes by mutableIntStateOf(prefs.getInt(KEY_MINUTES, DEFAULT_MINUTES))
        private set

    /** Um processo novo começa travado: não há como saber há quanto tempo o app foi deixado. */
    var locked by mutableStateOf(enabled && deviceSecure())
        private set

    /** Sobe a cada volta ao app travado: a tela da trava pede a biometria uma vez por volta. */
    var prompts by mutableIntStateOf(0)
        private set

    val supported: Boolean get() = deviceSecure()

    private var leftAt: Long? = null
    private var visible = false
    private var asking = false

    /** Mostra o pedido do sistema. Trocado nos testes. */
    var authenticator: (Activity, String, (Boolean) -> Unit) -> Unit = ::systemPrompt

    /** O app saiu da tela (não vale para girar o celular). */
    fun leave() {
        visible = false
        leftAt = clock()
    }

    /** O app voltou para a tela. */
    fun enter() {
        visible = true
        // Em alguns aparelhos o PIN é outra tela: quem decide é a resposta dela.
        if (asking) return
        check()
        if (locked) prompts++
    }

    private fun check() {
        val left = leftAt
        leftAt = null
        if (!enabled || !deviceSecure()) locked = false
        else if (left != null && clock() - left >= minutes * 60_000L) locked = true
    }

    fun unlock(activity: Activity) = ask(activity, "Abrir o hodie") {}

    /** Ligar e desligar pedem a biometria: ligar confirma que ela funciona antes de travar. */
    fun setEnabled(activity: Activity, on: Boolean) = ask(activity, if (on) "Ligar a trava" else "Desligar a trava") {
        prefs.edit().putBoolean(KEY_ON, on).apply()
        enabled = on
    }

    fun setAfter(m: Int) {
        require(m in OPTIONS)
        prefs.edit().putInt(KEY_MINUTES, m).apply()
        minutes = m
    }

    private fun ask(activity: Activity, title: String, onOk: () -> Unit) {
        if (asking) return
        asking = true
        val done = { ok: Boolean ->
            asking = false
            if (ok) {
                onOk()
                locked = false
                leftAt = null // a saída contada foi para a tela do PIN
            } else if (visible) check()
        }
        try {
            authenticator(activity, title, done)
        } catch (e: RuntimeException) {
            android.util.Log.w("hodie", "não consegui pedir a biometria", e)
            done(false)
        }
    }

    companion object {
        private const val KEY_ON = "app_lock"
        private const val KEY_MINUTES = "app_lock_minutes"
        const val DEFAULT_MINUTES = 1
        val OPTIONS = listOf(0, 1, 5, 15)

        fun forApp(context: Context) = AppLock(
            prefs = context.getSharedPreferences(app.hodie.data.db.DbSecurity.PREFS, Context.MODE_PRIVATE),
            deviceSecure = { context.getSystemService(KeyguardManager::class.java).isDeviceSecure },
        )

        private fun systemPrompt(activity: Activity, title: String, done: (Boolean) -> Unit) {
            BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
                .setConfirmationRequired(false)
                .build()
                .authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = done(true)
                    // Cancelar também chega aqui. Um dedo não reconhecido não: o sistema deixa tentar de novo.
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = done(false)
                })
        }
    }
}
