package app.hodie.reminders

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import app.hodie.data.habits.HabitInput
import app.hodie.data.tasks.TaskInput
import app.hodie.data.tasks.TestDb
import app.hodie.data.tasks.io
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** O que é avisado e qual alarme fica armado depois de cada checagem. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class) // sem o HodieApp, que arma os próprios alarmes ao abrir
class RemindersTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val t = TestDb()
    private val reminders = Reminders(context, t.db)
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val shown = shadowOf(context.getSystemService(NotificationManager::class.java))

    // Reminders usa o fuso do aparelho e o dia de hoje.
    private val today = LocalDate.now()
    private fun at(hm: String, day: LocalDate = today) = day.atTime(LocalTime.parse(hm)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun armed() = alarms.scheduledAlarms.map { it.triggerAtMs }
    private fun titles() = shown.allNotifications.map { it.extras.getString(Notification.EXTRA_TITLE) }
    private fun task(title: String, time: String?, day: LocalDate = today) =
        io { t.tasks.create(TaskInput(title, dueDate = day.toString(), dueTime = time, remind = true)) }

    @After fun close() = t.close()

    @Test fun avisa_uma_vez_na_hora_e_arma_o_proximo() {
        task("Banco", "09:30"); task("Dentista", "14:00"); task("Sem hora", null, today.plusDays(1))
        io { reminders.check(at("08:00")) }
        assertEquals(emptyList<String>(), titles())
        assertEquals(listOf(at("09:30")), armed()) // um alarme só, o mais próximo

        io { reminders.check(at("09:30")) }
        assertEquals(listOf("Banco"), titles())
        val n = shown.allNotifications.single()
        assertEquals("Hoje às 09:30", n.extras.getString(Notification.EXTRA_TEXT))
        assertEquals("Concluir", n.actions.single().title)
        assertEquals(listOf(at("14:00")), armed())

        shown.setNotificationsEnabled(true); context.getSystemService(NotificationManager::class.java).cancelAll()
        io { reminders.check(at("09:31")) }
        assertEquals(emptyList<String>(), titles()) // não repete
        io { reminders.check(at("15:00")) } // celular ficou desligado: avisa o que passou
        assertEquals(listOf("Dentista"), titles())
        assertEquals(listOf(at("09:00", today.plusDays(1))), armed()) // sem hora: a padrão
    }

    @Test fun primeira_vez_nao_despeja_o_passado_e_sem_avisos_nao_ha_alarme() {
        val old = task("Antiga", "07:00")
        val next = task("Depois", "18:00")
        io { reminders.check(at("12:00")) }
        assertEquals(emptyList<String>(), titles())
        assertEquals(listOf(at("18:00")), armed())
        io { t.tasks.setDone(next.id, true); t.tasks.setDone(old.id, true); reminders.check(at("12:01")) }
        assertEquals(emptyList<Long>(), armed())
    }

    @Test fun habito_oculto_avisa_sem_mostrar_o_nome() {
        io {
            t.habits.create(HabitInput("Leitura", reminderTime = "20:00"))
            t.habits.create(HabitInput("Segredo", description = "detalhe", reminderTime = "20:00")).let { t.habits.setHidden(it.id, true) }
            reminders.check(at("19:00"))
            reminders.check(at("20:00"))
        }
        assertEquals(setOf("Leitura", "Lembrete de hábito"), titles().toSet())
        val hidden = shown.allNotifications.single { it.extras.getString(Notification.EXTRA_TITLE) != "Leitura" }
        assertEquals("Ainda não marcado hoje", hidden.extras.getString(Notification.EXTRA_TEXT))
        assertEquals(Notification.VISIBILITY_SECRET, hidden.visibility)
        assertEquals(listOf(at("20:00", today.plusDays(1))), armed())
    }

    @Test fun habito_ja_marcado_ou_arquivado_nao_avisa() {
        io {
            // O relógio do TestDb é fixo; a marcação aqui é a de hoje, direto no banco.
            val done = t.habits.create(HabitInput("Feito", reminderTime = "20:00"))
            t.db.habits().putCheck(app.hodie.data.db.HabitCheck(done.id, today.toString(), app.hodie.data.db.HabitCheck.STATUS_DONE))
            t.habits.create(HabitInput("Guardado", reminderTime = "20:00")).let { t.habits.setArchived(it.id, true) }
            reminders.check(at("19:00"))
            reminders.check(at("20:00"))
        }
        assertEquals(emptyList<String>(), titles())
    }

    @Test fun bloco_de_planejar_avisa_e_abre_o_planejar() {
        var plan: Long? = at("07:00")
        reminders.planAlarm = { plan }
        io { reminders.check(at("06:00")) }
        assertEquals(listOf(at("07:00")), armed())
        io { reminders.check(at("07:00")) }
        val n = shown.allNotifications.single()
        assertEquals("Planejar o dia", n.extras.getString(Notification.EXTRA_TITLE))
        assertEquals("plan", shadowOf(n.contentIntent).savedIntent.getStringExtra(Reminders.EXTRA_OPEN))
        plan = null // já planejado
        io { reminders.check(at("07:05")) }
        assertEquals(emptyList<Long>(), armed())
        assertNull(alarms.peekNextScheduledAlarm())
    }
}
