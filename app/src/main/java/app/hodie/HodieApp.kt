package app.hodie

import android.app.Application
import app.hodie.data.db.AppDatabase
import app.hodie.data.books.BookRepository
import app.hodie.data.links.FaviconStore
import app.hodie.data.links.LinkEnricher
import app.hodie.data.links.LinkRepository
import app.hodie.data.habits.HabitRepository
import app.hodie.data.inbox.InboxService
import app.hodie.data.tasks.TaskRepository
import app.hodie.reminders.Reminders
import app.hodie.export.AndroidRestorer
import app.hodie.export.Exporter
import app.hodie.server.PairingManager
import app.hodie.server.RestoreManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

class HodieApp : Application() {
    lateinit var db: AppDatabase
        private set
    /** Banco cifrado no aparelho (Ajustes › segurança). */
    lateinit var security: app.hodie.data.db.DbSecurity
        private set
    /** Trava do app (Ajustes › segurança). */
    lateinit var lock: app.hodie.security.AppLock
        private set
    /** Certificado do painel em HTTPS. */
    lateinit var panelTls: app.hodie.security.PanelTls
        private set
    lateinit var pairing: PairingManager
        private set
    lateinit var exporter: Exporter
        private set
    lateinit var restore: RestoreManager
        private set
    lateinit var tasks: TaskRepository
        private set
    lateinit var lists: app.hodie.data.tasks.ListRepository
        private set
    lateinit var inbox: InboxService
        private set
    lateinit var habits: HabitRepository
        private set
    lateinit var books: BookRepository
        private set
    lateinit var links: LinkRepository
        private set
    lateinit var material: app.hodie.data.tasks.ProjectMaterial
        private set
    lateinit var favicons: FaviconStore
        private set
    lateinit var linkEnricher: LinkEnricher
        private set
    lateinit var reminders: Reminders
        private set
    lateinit var backup: app.hodie.export.AutoBackup
        private set

    lateinit var attachments: app.hodie.data.tasks.AttachmentRepository
        private set
    lateinit var ui: app.hodie.data.settings.UiSettings
        private set
    lateinit var agenda: app.hodie.data.agenda.AgendaRepository
        private set
    lateinit var blocks: app.hodie.data.blocks.BlockRepository
        private set
    lateinit var plan: app.hodie.data.blocks.PlanRepository
        private set
    /** Pedido de abrir uma tela vindo de fora (notificação): "plan". */
    val openRequest = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    /** Trabalho que não pode morrer com a tela (ex.: restauração aprovada). */
    val appScope = CoroutineScope(SupervisorJob())

    override fun onCreate() {
        super.onCreate()
        // Nos testes (Robolectric) não há Keystore nem a biblioteca nativa do SQLCipher.
        val jvmTest = android.os.Build.FINGERPRINT == "robolectric"
        val box = if (jvmTest) app.hodie.security.MemoryBox() else app.hodie.security.KeystoreBox()
        security = app.hodie.data.db.DbSecurity.forApp(this, box, if (jvmTest) null else app.hodie.data.db.SqlCipherConverter())
        lock = app.hodie.security.AppLock.forApp(this)
        panelTls = app.hodie.security.PanelTls(File(noBackupFilesDir, "panel-tls.bin"), box)
        val opening = android.os.SystemClock.elapsedRealtime()
        db = AppDatabase.build(this, security.prepare())
        ui = app.hodie.data.settings.UiSettings(db)
        // Lida antes da primeira tela, para o app já abrir com a cor escolhida.
        agenda = app.hodie.data.agenda.AgendaRepository(db, app.hodie.data.agenda.AndroidAgendaSource(this))
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { ui.load(); agenda.load() }
        // Para comparar a abertura com e sem cifra (TASKS 2.5): adb logcat -s hodie
        android.util.Log.i("hodie", "banco aberto em ${android.os.SystemClock.elapsedRealtime() - opening} ms (cifrado: ${security.encrypted})")
        pairing = PairingManager(db.pairedBrowsers())
        exporter = Exporter(this, db, plainCopy = if (security.encrypted) security::plainCopy else null)
        kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO) { exporter.loadKey() }
        restore = RestoreManager(
            restorer = AndroidRestorer(this, db, exporter),
            workDir = File(cacheDir, "restore"),
            scope = appScope,
        )
        reminders = Reminders(this, db)
        backup = app.hodie.export.AutoBackup(
            db, folderOf = { app.hodie.export.SafFolder(this, it) },
            write = { exporter.writeBackup(it, markExported = false) },
            encrypted = { exporter.publicKey != null },
        )
        attachments = app.hodie.data.tasks.AttachmentRepository(db, exporter.attachmentsDir, File(cacheDir, "attachments"))
        tasks = TaskRepository(
            db, onChanged = { appScope.launch { reminders.check() } },
            onDeleted = { appScope.launch { attachments.sweep() } },
        )
        blocks = app.hodie.data.blocks.BlockRepository(db, agenda, tasks)
        plan = app.hodie.data.blocks.PlanRepository(db, blocks, tasks, today = { agenda.today() })
        reminders.planAlarm = { runCatching { blocks.planAlarm() }.getOrNull() }
        habits = HabitRepository(db, onChanged = { appScope.launch { reminders.check() } })
        books = BookRepository(db, exporter.coversDir)
        favicons = FaviconStore(File(filesDir, "favicons"))
        linkEnricher = LinkEnricher(db, favicons)
        links = LinkRepository(db, onAdded = ::enrichLinks)
        material = app.hodie.data.tasks.ProjectMaterial(db, links, books)
        lists = app.hodie.data.tasks.ListRepository(db, onUrlAdded = ::enrichLinks)
        inbox = InboxService(db, tasks, lists, onLinkAdded = ::enrichLinks)
        appScope.launch { reminders.check() }
        appScope.launch { attachments.sweep() }
        app.hodie.widgets.Widgets.start(this)
        runBackup()
        enrichLinks()
    }

    /** Cópia do dia, se ainda não foi feita, e o alarme da próxima (de madrugada, sem hora exata). */
    fun runBackup() {
        appScope.launch { backupAndArm() }
    }

    suspend fun backupAndArm() {
        try {
            backup.run()
        } finally {
            val am = getSystemService(android.app.AlarmManager::class.java)
            val pi = android.app.PendingIntent.getBroadcast(
                this@HodieApp, 1,
                android.content.Intent(this@HodieApp, app.hodie.reminders.ReminderReceiver::class.java)
                    .setAction(Reminders.ACTION_BACKUP),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
            )
            am.setAndAllowWhileIdle(
                android.app.AlarmManager.RTC_WAKEUP,
                app.hodie.export.AutoBackup.nextRun(System.currentTimeMillis(), java.time.ZoneId.systemDefault()), pi,
            )
        }
    }

    /** Busca título e ícone dos links que ainda não têm (em segundo plano). */
    fun enrichLinks() {
        appScope.launch { linkEnricher.run() }
    }
}
