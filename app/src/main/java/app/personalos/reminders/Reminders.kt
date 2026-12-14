package app.personalos.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import app.personalos.PersonalOsApp
import app.personalos.widgets.Widgets
import app.personalos.R
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Habit
import app.personalos.data.db.HabitCheck
import app.personalos.data.habits.HabitMath
import app.personalos.data.db.Setting
import app.personalos.data.db.Task
import app.personalos.data.tasks.ReminderPlanner
import app.personalos.ui.MainActivity
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.time.ZoneId

/** Arma o alarme do próximo aviso e mostra as notificações que venceram. */
class Reminders(private val context: Context, private val db: AppDatabase) {
    private val lock = Mutex()
    /** Início do bloco "planejar" de hoje se o dia ainda não foi planejado (ligado depois dos blocos). */
    var planAlarm: (suspend () -> Long?)? = null

    suspend fun check(now: Long = System.currentTimeMillis()) = lock.withLock {
        val settings = db.settings()
        val zone = ZoneId.systemDefault()
        val defaultTime = ReminderPlanner.parseTime(settings.get(Setting.REMINDER_TIME))
        val tasks = db.tasks().withReminder()
        // Primeira vez: não dispara o passado todo.
        val since = settings.get(CHECKED_AT)?.toLongOrNull() ?: now
        ReminderPlanner.due(tasks, defaultTime, zone, since, now).forEach(::notify)
        val habits = db.habits().all().filter { it.reminderTime != null && it.archivedAt == null }
        for (h in habits) {
            if (ReminderPlanner.habitDue(h, zone, since, now) && stillMissing(h, now, zone)) notifyHabit(h)
        }
        val planAt = planAlarm?.invoke()
        if (planAt != null && planAt in (since + 1)..now) notifyPlan()
        settings.put(Setting(CHECKED_AT, now.toString()))
        arm(
            listOfNotNull(
                ReminderPlanner.nextAfter(tasks, defaultTime, zone, now),
                ReminderPlanner.habitNextAfter(habits, zone, now),
                planAt?.takeIf { it > now },
            ).minOrNull(),
        )
    }

    /** Avisa só se hoje ainda não foi marcado (e, nos semanais, se a meta do período ainda falta). */
    private suspend fun stillMissing(h: Habit, now: Long, zone: ZoneId): Boolean {
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val marks = db.habits().checks(h.id).mapNotNull { c ->
            runCatching { LocalDate.parse(c.date) }.getOrNull()?.let { it to c }
        }.toMap()
        if (marks[today] != null) return false
        if (HabitMath.period(h) == HabitMath.Period.DAY) return true
        return HabitMath.hits(h, marks, HabitMath.periodStart(h, today, today), today) < h.freqNum
    }

    private fun notifyHabit(h: Habit) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(HABIT_CHANNEL, "Lembretes de hábitos", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(context, HABIT_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            // Oculto: o nome não aparece na notificação (nem na tela de bloqueio).
            .setContentTitle(if (h.hidden) "Lembrete de hábito" else h.name)
            .setContentText(if (h.hidden) "Ainda não marcado hoje" else h.description ?: "Ainda não marcado hoje")
            .setVisibility(if (h.hidden) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
        if (h.kind == Habit.KIND_BOOLEAN) {
            val done = PendingIntent.getBroadcast(
                context, HABIT_BASE + h.id.toInt(),
                Intent(context, ReminderReceiver::class.java).setAction(ACTION_HABIT_DONE).putExtra(EXTRA_HABIT, h.id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            b.addAction(0, "Feito", done)
        }
        runCatching { nm.notify(habitNotificationId(h.id), b.build()) }
    }

    private fun notifyPlan() {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(PLAN_CHANNEL, "Planejar o dia", NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(
            context, PLAN_ID, Intent(context, MainActivity::class.java).putExtra(EXTRA_OPEN, "plan"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, PLAN_CHANNEL)
            .setSmallIcon(R.drawable.ic_plan)
            .setContentTitle("Planejar o dia")
            .setContentText("Hora de distribuir as tarefas pelos blocos.")
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify(PLAN_ID, n) }
    }

    private fun arm(at: Long?) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(ACTION_FIRE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (at == null) {
            am.cancel(pi); return
        }
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    private fun notify(task: Task) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Avisos de tarefas", NotificationManager.IMPORTANCE_HIGH),
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val done = PendingIntent.getBroadcast(
            context, task.id.toInt(),
            Intent(context, ReminderReceiver::class.java).setAction(ACTION_DONE).putExtra(EXTRA_TASK, task.id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val overdue = task.dueDate != null && task.dueDate < LocalDate.now().toString()
        val text = when {
            overdue -> "Venceu em " + task.dueDate!!.split('-').let { "${it[2]}/${it[1]}" }
            task.dueTime != null -> "Hoje às ${task.dueTime}"
            else -> "Hoje"
        }
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(task.title)
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "Concluir", done)
            .build()
        runCatching { nm.notify(notificationId(task.id), n) } // sem permissão de notificação: segue sem avisar
    }

    companion object {
        private const val CHANNEL = "task_reminders"
        private const val CHECKED_AT = "reminders_checked_at"
        const val ACTION_FIRE = "app.personalos.REMINDER_FIRE"
        const val ACTION_BACKUP = "app.personalos.AUTO_BACKUP"
        const val ACTION_DONE = "app.personalos.REMINDER_DONE"
        const val EXTRA_TASK = "task_id"
        const val ACTION_HABIT_DONE = "app.personalos.HABIT_DONE"
        const val EXTRA_HABIT = "habit_id"
        private const val HABIT_CHANNEL = "habit_reminders"
        private const val HABIT_BASE = 500_000
        private const val PLAN_CHANNEL = "plan_reminders"
        private const val PLAN_ID = 900
        const val EXTRA_OPEN = "open"

        fun notificationId(taskId: Long) = (1000 + taskId).toInt()
        fun habitNotificationId(habitId: Long) = (HABIT_BASE + habitId).toInt()
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as PersonalOsApp
        val pending = goAsync()
        app.appScope.launch {
            try {
                if (intent.action == Reminders.ACTION_DONE) {
                    val id = intent.getLongExtra(Reminders.EXTRA_TASK, -1)
                    context.getSystemService(NotificationManager::class.java).cancel(Reminders.notificationId(id))
                    app.tasks.setDone(id, true) // reagenda pelo onChanged
                } else if (intent.action == Reminders.ACTION_HABIT_DONE) {
                    val id = intent.getLongExtra(Reminders.EXTRA_HABIT, -1)
                    context.getSystemService(NotificationManager::class.java).cancel(Reminders.habitNotificationId(id))
                    app.habits.mark(id, app.habits.today().toString(), HabitCheck.STATUS_DONE)
                } else if (intent.action == Reminders.ACTION_BACKUP) {
                    app.backupAndArm()
                } else if (intent.action == Widgets.ACTION_REFRESH) {
                    Widgets.refresh(app)
                } else {
                    // Alarme, boot, troca de fuso/hora, atualização do app.
                    app.reminders.check()
                    if (intent.action != Reminders.ACTION_FIRE) {
                        Widgets.refresh(app)
                        app.backupAndArm()
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
