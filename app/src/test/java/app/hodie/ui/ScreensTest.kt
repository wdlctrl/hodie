package app.hodie.ui

import android.Manifest
import android.os.Looper
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import app.hodie.FakeCalendar
import app.hodie.FakeDocuments
import app.hodie.HodieApp
import app.hodie.data.blocks.GoalInput
import app.hodie.data.blocks.RuleInput
import app.hodie.data.db.BlockRule
import app.hodie.data.db.Habit
import app.hodie.data.db.Setting
import app.hodie.data.habits.HabitInput
import app.hodie.data.tasks.TaskInput
import app.hodie.data.tasks.io
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDate
import java.time.ZoneId

/**
 * As telas pelo que a pessoa vê e toca: o app inteiro (MainActivity, banco, repositórios) no Robolectric.
 * A tela é bem alta para as listas mostrarem tudo sem rolar.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h3000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreensTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    @get:Rule val tmp = TemporaryFolder()
    private val app = ApplicationProvider.getApplicationContext<HodieApp>()
    private val today = LocalDate.now().toString()

    // O banco fica aberto: a tela ainda está de pé aqui, e o Robolectric troca tudo no próximo teste.
    @After fun close() = app.appScope.cancel()

    private fun see(m: SemanticsMatcher) = ui.waitUntilAtLeastOneExists(m, 10_000)
    private fun see(text: String) = see(hasText(text))
    private fun gone(text: String) = ui.waitUntilDoesNotExist(hasText(text), 10_000)
    private fun tap(m: SemanticsMatcher) {
        see(m)
        runCatching { ui.onNode(m).performScrollTo() } // só o que está numa área que rola
        ui.onNode(m).performClick()
    }
    private fun tap(text: String) = tap(hasText(text) and hasClickAction())
    private fun tapLabel(label: String) = tap(hasContentDescription(label) and hasClickAction())
    private fun type(field: String, text: String) {
        val m = hasContentDescription(field) and hasSetTextAction()
        see(m); ui.onNode(m).performTextInput(text)
    }
    private fun until(what: String, ok: suspend () -> Boolean) = ui.waitUntil(what, 10_000) { io { ok() } }

    // ---- Hoje ----

    @Test fun captura_mostra_a_previa_salva_e_conclui() {
        type("Capturar", "Ligar para o banco hoje")
        see("→ Tasks · Ligar para o banco · hoje")
        tap("[salvar]")
        tapLabel("Concluir Ligar para o banco")
        see(hasContentDescription("Reabrir Ligar para o banco"))
        assertNotNull(io { app.tasks.lists() }.today.single().completedAt)
    }

    @Test fun habito_oculto_so_aparece_ao_pedir() {
        io {
            app.habits.create(HabitInput("Leitura"))
            app.habits.setHidden(app.habits.create(HabitInput("Segredo")).id, true)
        }
        see("Leitura")
        see("1 HÁBITO OCULTO")
        assertEquals(0, ui.onAllNodesWithText("Segredo").fetchSemanticsNodes().size)
        tap("[mostrar]")
        see("Segredo")
    }

    // ---- Tasks ----

    @Test fun nova_tarefa_exige_titulo_e_depois_edita() {
        tap("tasks")
        tapLabel("Nova tarefa")
        tap("Salvar")
        see("A tarefa precisa de um título.")
        type("Título", "Proposta")
        tap("Hoje · ${Format.ddmm(LocalDate.now())}")
        tap("Salvar")
        until("tarefa salva") { app.tasks.lists().today.isNotEmpty() }
        val t = io { app.tasks.lists() }.today.single()
        assertEquals("Proposta" to today, t.title to t.dueDate)

        // Editar: abre com o que foi salvo.
        tap("Proposta")
        type("Título", "Nova: ")
        tap("Salvar")
        until("título novo") { app.tasks.get(t.id)!!.title.contains("Nova: ") }
    }

    @Test fun anexo_escolhido_vai_ao_salvar_abre_e_sai() {
        tap("tasks")
        tapLabel("Nova tarefa")
        type("Título", "Boleto")
        tap("[anexar arquivo]")
        val uri = android.net.Uri.parse("content://fotos/conta.pdf")
        shadowOf(app.contentResolver).registerInputStream(uri, "conteúdo".byteInputStream())
        val asked = shadowOf(ui.activity).nextStartedActivityForResult
        ui.runOnUiThread { shadowOf(ui.activity).receiveResult(asked.intent, android.app.Activity.RESULT_OK, android.content.Intent().setData(uri)) }
        see("conta.pdf"); see("vai ao salvar")
        tap("Salvar")
        until("tarefa com anexo") { app.tasks.lists().backlog.singleOrNull()?.attachments?.size == 1 }
        val t = io { app.tasks.lists() }.backlog.single()

        io { app.tasks.update(t.id, TaskInput("Boleto", dueDate = today)) }
        see(hasContentDescription("com anexo"))
        tap("Boleto")
        System.getenv("SHOT")?.let { see("Anexos · 1"); shot(it) }
        while (shadowOf(ui.activity).nextStartedActivity != null) Unit // o seletor, já respondido
        tap("conta.pdf")
        ui.waitUntil("abre em outro app", 10_000) { shadowOf(ui.activity).peekNextStartedActivity() != null }
        val view = shadowOf(ui.activity).nextStartedActivity
        assertEquals(android.content.Intent.ACTION_VIEW to "application/pdf", view.action to view.type)
        assertEquals("app.hodie.files", view.data!!.authority)
        assertEquals("conteúdo", app.contentResolver.openInputStream(view.data!!)!!.use { it.readBytes().decodeToString() })

        tapLabel("Apagar anexo conta.pdf")
        tap("Apagar")
        until("anexo apagado") { app.tasks.get(t.id)!!.attachments.isEmpty() }
        assertEquals(0, app.exporter.attachmentsDir.list()!!.size)
    }

    private fun shot(path: String) = ui.runOnUiThread {
        val v = ui.activity.window.decorView
        val b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(b))
        java.io.File(path).outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun projeto_ganha_passo_e_o_progresso_anda() {
        val p = io { app.tasks.create(TaskInput("Site", kind = "project")) }
        io { app.tasks.create(TaskInput("Wireframe", parentId = p.id)) }
        tap("tasks")
        tap("Projetos 1")
        tap(hasText("Site") and hasClickAction())
        see("A FAZER  ·  1")
        val field = hasSetTextAction()
        see(field)
        ui.onNode(field).performTextInput("Domínio")
        ui.onNode(field).performImeAction()
        see("A FAZER  ·  2")
        tapLabel("Concluir Wireframe")
        see("A FAZER  ·  1")
        assertEquals(1, io { app.tasks.get(p.id) }!!.subtasks.count { it.completedAt != null })
    }

    @Test fun lista_de_compras_marca_e_limpa() {
        type("Capturar", "c: leite, pão")
        tap("[salvar]")
        tap("tasks")
        tap("Listas 2")
        tap(hasText("mercado", substring = true, ignoreCase = true) and hasClickAction())
        see("leite"); see("pão")
        val list = io { app.tasks.lists() }.lists.single()
        assertEquals(listOf("leite", "pão"), list.subtasks.map { it.title })
    }

    // ---- Planejar ----

    private fun calendar() {
        val z = ZoneId.systemDefault()
        fun ms(h: Int, m: Int) = LocalDate.now(z).atTime(h, m).atZone(z).toInstant().toEpochMilli()
        // O dia inteiro num bloco: está sempre "agora", a qualquer hora que o teste rode.
        FakeCalendar.install(Triple("Foco", ms(0, 0), ms(23, 59)))
        shadowOf(app).grantPermissions(Manifest.permission.READ_CALENDAR)
        io { app.blocks.setRule("foco", RuleInput("Foco", BlockRule.KIND_WORK, goals = listOf(GoalInput(name = "Vídeos", target = 2)))) }
    }

    @Test fun planejar_poe_a_tarefa_no_bloco_e_fecha_o_dia() {
        calendar()
        val t = io { app.tasks.create(TaskInput("Wireframe", dueDate = today)) }
        app.openRequest.value = "plan" // como o toque na notificação
        see("Wireframe")
        tap("Wireframe") // abre as opções
        tap("→ 00:00 foco")
        see("1 META  ·  1 EM BLOCOS  ·  0 SEM BLOCO")
        tap("[+]")
        until("alvo do dia") { app.plan.day().blocks.single().goals.single().target == 3 }
        tap("[dia planejado]")
        gone("[dia planejado]")
        assertNotNull(io { app.blocks.day() }.plannedAt)
        assertEquals(listOf(t.id), io { app.blocks.day() }.blocks.single().taskIds)
    }

    // ---- Ajustes ----

    @Test fun chave_de_recuperacao_so_vale_depois_de_confirmada() {
        tap("[ajustes]")
        tap("segurança")
        tap("[gerar chave]")
        val key = hasText("AGE-SECRET-KEY", substring = true)
        see(key)
        val secret = ui.onNode(key).fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].single().text.replace("\n", "")
        val field = hasSetTextAction()
        ui.onNode(field).performTextInput("????")
        tap("[guardei a chave]")
        ui.waitForIdle()
        assertNull(app.exporter.publicKey) // errado: nada muda
        ui.onNode(field).performTextReplacement(secret.takeLast(4))
        tap("[guardei a chave]")
        see("backups criptografados")
        ui.waitUntilDoesNotExist(key, 10_000) // não aparece de novo
        assertNotNull(app.exporter.publicKey)

        tap("[desligar]"); tap("[desligar mesmo]")
        see("backups sem cifra")
        assertNull(app.exporter.publicKey)
    }

    @Test fun copia_automatica_escreve_na_pasta_e_desliga() {
        FakeDocuments.install(tmp.root)
        io { app.db.settings().put(Setting(Setting.AUTO_BACKUP_DIR, FakeDocuments.TREE)) }
        tap("[ajustes]")
        tap("backup")
        see("Backups/hodie")
        tap("[fazer agora]")
        see(hasText("1 de 7 guardadas", substring = true))
        assertEquals(listOf("hodie-auto-$today.zip"), tmp.root.list()!!.toList())
        assertTrue(tmp.root.listFiles()!!.single().length() > 0)
        tap("[desligar]")
        see("desligado")
        assertEquals(1, tmp.root.list()!!.size) // desligar não apaga as cópias
    }

    @Test fun categorias_dos_ajustes_em_fila() {
        io { app.habits.create(HabitInput("Leitura")) }
        tap("[ajustes]")
        see("[ligar]"); see("[salvar certificado]") // abre no painel
        val tab = { name: String -> hasText(name) and hasClickAction() and SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Tab) }
        tap(tab("hábitos"))
        tap("Leitura")
        see("[oculto]")
        tap(tab("blocos"))
        see(hasText("sem acesso ao calendário", substring = true))
        tap(tab("aparência"))
        see("COR DE DESTAQUE")
        tap("[← voltar]") // trocar de categoria não empilha: volta direto
        see("[ajustes]")
    }

    // ---- Trava do app ----

    private fun outAndBack() {
        ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        ui.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
    }

    @Test fun trava_cobre_o_app_e_devolve_o_formulario_como_estava() {
        shadowOf(app.getSystemService(android.app.KeyguardManager::class.java)).setIsDeviceSecure(true)
        var answer = true
        var asked = 0
        app.lock.authenticator = { _, _, done -> asked++; done(answer) }
        tap("[ajustes]")
        tap("segurança")
        tap("[ligar trava]")
        see("pede biometria ou pin")
        tap("na hora")
        tap("[← voltar]")
        tap("tasks")
        tapLabel("Nova tarefa")
        type("Título", "Rascunho")

        answer = false
        asked = 0
        outAndBack()
        see("[desbloquear]")
        ui.waitUntil("pede sozinho", 10_000) { asked == 1 }
        // Pedidos de fora esperam: nem navegador autorizado, nem tela aberta.
        app.pairing.start("Firefox")
        ui.waitForIdle()
        assertEquals(0, ui.onAllNodesWithText("Autorizar", substring = true).fetchSemanticsNodes().size)
        System.getenv("SHOT_LOCK")?.let { shotDialog(it) }

        answer = true
        tap("[desbloquear]")
        gone("[desbloquear]")
        see(hasText("Rascunho") and hasSetTextAction())
        see("Autorizar")
    }

    private fun shotDialog(path: String) = ui.runOnUiThread {
        val v = ShadowDialog.getLatestDialog().window!!.decorView
        val b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(b))
        java.io.File(path).outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    // ---- Pedidos dos widgets ----

    /** No Robolectric, um diálogo com campo de texto nunca fica ocioso para o Compose: aqui só se confere que ele abre. */
    @Test fun habito_numerico_do_widget_abre_no_valor() {
        val h = io { app.habits.create(HabitInput("Água", kind = Habit.KIND_NUMERIC, targetValue = 8.0, targetUnit = "copos", targetType = Habit.TARGET_AT_LEAST)) }
        ui.waitForIdle()
        ui.mainClock.autoAdvance = false
        app.openRequest.value = "habit:${h.id}"
        val end = System.currentTimeMillis() + 10_000
        while (ShadowDialog.getLatestDialog()?.isShowing != true) {
            assertTrue("o diálogo não abriu", System.currentTimeMillis() < end)
            ui.mainClock.advanceTimeByFrame()
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }

    @Test fun tarefa_do_widget_abre_no_formulario() {
        val t = io { app.tasks.create(TaskInput("Dentista", dueDate = today)) }
        app.openRequest.value = "task:${t.id}"
        see(hasText("Dentista") and hasSetTextAction())
    }
}
