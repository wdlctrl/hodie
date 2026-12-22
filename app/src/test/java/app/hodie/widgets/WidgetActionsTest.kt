package app.hodie.widgets

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.glance.GlanceId
import androidx.glance.action.actionParametersOf
import androidx.test.core.app.ApplicationProvider
import app.hodie.FakeCalendar
import app.hodie.HodieApp
import app.hodie.data.blocks.GoalInput
import app.hodie.data.blocks.RuleInput
import app.hodie.data.db.BlockRule
import app.hodie.data.habits.HabitInput
import app.hodie.data.tasks.TaskInput
import app.hodie.data.tasks.io
import app.hodie.export.AutoBackup
import app.hodie.reminders.ReminderReceiver
import app.hodie.reminders.Reminders
import app.hodie.shutdown
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate
import java.time.ZoneId

/** Toques fora do app (widgets e botões das notificações) mudam os dados de verdade, no HodieApp inteiro. */
@RunWith(RobolectricTestRunner::class)
class WidgetActionsTest {
    private val app = ApplicationProvider.getApplicationContext<HodieApp>()
    private val glance = object : GlanceId {}

    @After fun close() = app.shutdown()

    private fun until(what: String, ok: suspend () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!io { ok() }) {
            assertTrue("não aconteceu: $what", System.currentTimeMillis() < end)
            shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20)
        }
    }

    @Test fun concluir_e_reabrir_tarefa() {
        val t = io { app.tasks.create(TaskInput("Banco")) }
        fun tap(done: Boolean) = io { ToggleTaskAction().onAction(app, glance, actionParametersOf(ToggleTaskAction.TASK to t.id, ToggleTaskAction.DONE to done)) }
        tap(true)
        assertNotNull(io { app.tasks.get(t.id) }!!.completedAt)
        tap(false)
        assertNull(io { app.tasks.get(t.id) }!!.completedAt)
    }

    @Test fun marcar_habito_duas_vezes_nao_vira_pulado() {
        val h = io { app.habits.create(HabitInput("Leitura")) }
        fun tap(done: Boolean) = io { ToggleHabitAction().onAction(app, glance, actionParametersOf(ToggleHabitAction.HABIT to h.id, ToggleHabitAction.DONE to done)) }
        tap(true); tap(true) // toque dobrado, antes de o widget redesenhar
        assertEquals("done", io { app.habits.get(h.id) }!!.todayStatus)
        tap(false)
        assertNull(io { app.habits.get(h.id) }!!.todayStatus)
    }

    @Test fun somar_um_na_meta_do_bloco() {
        val zone = ZoneId.systemDefault()
        val day = LocalDate.now(zone)
        FakeCalendar.install(Triple("Foco", day.atStartOfDay(zone).toInstant().toEpochMilli(), day.atTime(23, 59).atZone(zone).toInstant().toEpochMilli()))
        shadowOf(app).grantPermissions(android.Manifest.permission.READ_CALENDAR)
        io { app.blocks.setRule("foco", RuleInput("Foco", BlockRule.KIND_WORK, goals = listOf(GoalInput(name = "Vídeos", target = 2)))) }
        val goal = io { Widgets.loadBlock(app) }.goals.single()
        assertEquals(WidgetGoal(goal.id, "Vídeos", 0, 2), goal)
        io { BumpGoalAction().onAction(app, glance, actionParametersOf(BumpGoalAction.GOAL to goal.id, BumpGoalAction.START to "00:00")) }
        assertEquals(1, io { Widgets.loadBlock(app) }.goals.single().count)
    }

    @Test fun botoes_das_notificacoes() {
        val t = io { app.tasks.create(TaskInput("Banco")) }
        val h = io { app.habits.create(HabitInput("Leitura")) }
        app.sendBroadcast(Intent(app, ReminderReceiver::class.java).setAction(Reminders.ACTION_DONE).putExtra(Reminders.EXTRA_TASK, t.id))
        until("[Concluir]") { app.tasks.get(t.id)!!.completedAt != null }
        app.sendBroadcast(Intent(app, ReminderReceiver::class.java).setAction(Reminders.ACTION_HABIT_DONE).putExtra(Reminders.EXTRA_HABIT, h.id))
        until("[Feito]") { app.habits.get(h.id)!!.doneToday }
        assertEquals(0, shadowOf(app.getSystemService(NotificationManager::class.java)).size())
    }

    @Test fun copia_diaria_fica_armada_para_a_madrugada() {
        val before = System.currentTimeMillis()
        io { app.backupAndArm() }
        val alarms = shadowOf(app.getSystemService(AlarmManager::class.java)).scheduledAlarms
            .filter { shadowOf(it.operation).savedIntent.action == Reminders.ACTION_BACKUP }
        assertEquals(AutoBackup.nextRun(before, ZoneId.systemDefault()), alarms.single().triggerAtMs)
    }
}
