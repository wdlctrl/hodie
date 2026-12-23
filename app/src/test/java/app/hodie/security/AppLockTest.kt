package app.hodie.security

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppLockTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("test-lock", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    private val activity = Robolectric.buildActivity(Activity::class.java).get()
    private var now = 0L
    private var secure = true
    private var reply: ((Boolean) -> Unit)? = null

    private fun open() = AppLock(prefs, { secure }, { now }).also { l -> l.authenticator = { _, _, done -> reply = done } }
    private fun on(minutes: Int = 5) = open().also {
        it.enter(); it.setEnabled(activity, true); reply!!(true); it.setAfter(minutes)
    }
    private fun AppLock.away(ms: Long) { leave(); now += ms; enter() }

    @Test fun desligada_nunca_trava() {
        val l = open()
        l.enter(); l.away(3_600_000)
        assertFalse(l.locked)
        assertEquals(0, l.prompts)
    }

    @Test fun trava_so_depois_do_tempo() {
        val l = on(5)
        l.away(5 * 60_000L - 1)
        assertFalse(l.locked)
        l.away(5 * 60_000L)
        assertTrue(l.locked)
        assertEquals(1, l.prompts)
        l.unlock(activity); reply!!(true)
        assertFalse(l.locked)
    }

    @Test fun recusar_continua_travado_e_nao_pede_em_laco() {
        val l = on(0)
        l.away(0)
        l.unlock(activity); reply!!(false)
        assertTrue(l.locked)
        assertEquals(1, l.prompts)
        l.away(0)
        assertEquals(2, l.prompts)
    }

    @Test fun ligar_exige_a_confirmacao() {
        val l = open()
        l.enter(); l.setEnabled(activity, true); reply!!(false)
        assertFalse(l.enabled)
        assertFalse(open().locked)
    }

    @Test fun desligar_exige_a_confirmacao() {
        val l = on()
        l.setEnabled(activity, false); reply!!(false)
        assertTrue(l.enabled)
        l.setEnabled(activity, false); reply!!(true)
        assertFalse(open().enabled)
    }

    @Test fun processo_novo_comeca_travado_com_o_tempo_guardado() {
        on(15)
        val l = open()
        assertTrue(l.locked)
        assertEquals(15, l.minutes)
    }

    /** O PIN pode ser outra tela: sair e voltar durante o pedido não trava nem pede de novo. */
    @Test fun sair_durante_o_pedido_espera_a_resposta() {
        val l = on(0)
        l.setEnabled(activity, false)
        l.away(1000)
        assertFalse(l.locked)
        reply!!(false) // desistiu: aí vale o tempo fora
        assertTrue(l.locked)
    }

    @Test fun pin_aceito_antes_de_o_app_voltar_nao_trava_de_novo() {
        val l = on(0)
        l.away(0)
        l.unlock(activity)
        l.leave(); now += 1000; reply!!(true)
        l.enter()
        assertFalse(l.locked)
    }

    @Test fun resposta_com_o_app_fora_da_tela_nao_apaga_a_saida() {
        val l = on(5)
        l.setEnabled(activity, false)
        l.leave(); reply!!(false)
        now += 10 * 60_000L
        l.enter()
        assertTrue(l.locked)
    }

    /** Tirar o bloqueio do Android exige o PIN; sem ele não haveria como abrir o app. */
    @Test fun sem_bloqueio_de_tela_nao_prende_ninguem() {
        val l = on(0)
        secure = false
        l.away(1000)
        assertFalse(l.locked)
        assertFalse(open().locked)
    }
}
