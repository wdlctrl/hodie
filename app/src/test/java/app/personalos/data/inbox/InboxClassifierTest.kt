package app.personalos.data.inbox

import app.personalos.data.inbox.InboxClassifier.Result
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class InboxClassifierTest {
    // Quinta-feira
    private val today = LocalDate.of(2026, 12, 3)
    private fun c(s: String) = InboxClassifier.classify(s, today)

    @Test fun url_vai_para_links() {
        assertEquals(Result.Link("https://example.com/a?b=1", null), c("https://example.com/a?b=1"))
        assertEquals(Result.Link("http://x.dev/post", "ver depois"), c("ver depois http://x.dev/post."))
    }

    @Test fun url_vence_prefixo() {
        assertEquals(Result.Link("https://site.com", "l: livro"), c("l: livro https://site.com"))
    }

    @Test fun prefixo_l_vai_para_livros() {
        assertEquals(Result.Book("Duna", "Frank Herbert"), c("l: Duna - Frank Herbert"))
        assertEquals(Result.Book("O Hobbit", null), c("L:O Hobbit"))
    }

    @Test fun prefixo_h_vai_para_habitos() {
        assertEquals(Result.Habit("Ler 20 min"), c("h: Ler 20 min"))
    }

    @Test fun titulo_com_hifen_sem_prefixo_e_task() {
        assertEquals(Result.Task("Ligar - João", null, null), c("Ligar - João"))
    }

    @Test fun task_sem_data() {
        assertEquals(Result.Task("Comprar café", null, null), c("Comprar café"))
    }

    @Test fun relativas() {
        assertEquals(Result.Task("Pagar luz", today.plusDays(1), LocalTime.of(14, 0)), c("Pagar luz amanhã 14:00"))
        assertEquals(Result.Task("Pagar luz", today.plusDays(1), LocalTime.of(14, 0)), c("Pagar luz amanhã às 14h"))
        assertEquals(Result.Task("Revisar PR", today, null), c("Revisar PR hoje"))
        assertEquals(Result.Task("Dentista", today.plusDays(2), LocalTime.of(9, 30)), c("Dentista depois de amanhã 9h30"))
    }

    @Test fun dia_da_semana_e_sempre_o_proximo() {
        assertEquals(LocalDate.of(2026, 12, 4), (c("Entregar relatório até sexta") as Result.Task).dueDate)
        assertEquals("Entregar relatório", (c("Entregar relatório até sexta") as Result.Task).title)
        // hoje é quinta: "quinta" = semana que vem
        assertEquals(LocalDate.of(2026, 12, 10), (c("Reunião quinta-feira") as Result.Task).dueDate)
        assertEquals(LocalDate.of(2026, 12, 5), (c("Feira sábado") as Result.Task).dueDate)
    }

    @Test fun data_numerica() {
        assertEquals(Result.Task("Aniversário Ana", LocalDate.of(2026, 12, 12), null), c("Aniversário Ana dia 12/12"))
        // já passou este ano → ano que vem
        assertEquals(LocalDate.of(2027, 3, 1), (c("IPVA 01/03") as Result.Task).dueDate)
        assertEquals(LocalDate.of(2027, 1, 15), (c("Renovar 15/01/27") as Result.Task).dueDate)
    }

    @Test fun data_invalida_fica_no_titulo() {
        assertEquals(Result.Task("Nota 31/02", null, null), c("Nota 31/02"))
    }

    @Test fun so_hora_e_hoje() {
        assertEquals(Result.Task("Call", today, LocalTime.of(16, 0)), c("Call 16h"))
    }

    @Test fun conector_nao_come_fim_de_palavra() {
        assertEquals(Result.Task("Pizza", today, LocalTime.of(20, 0)), c("Pizza 20h"))
        assertEquals(Result.Task("Semana de provas", today.plusDays(1), null), c("Semana de provas amanhã"))
    }

    @Test fun numero_solto_nao_vira_hora() {
        assertEquals(Result.Task("Comprar 2 pães", null, null), c("Comprar 2 pães"))
    }

    @Test fun prefixo_t_e_palavras_do_fim() {
        // O caso real: "Backlog" e o separador saem do título; a data dita vale.
        assertEquals(Result.Task("Pagar CC Inter", LocalDate.of(2026, 12, 7), null), c("t: Pagar CC Inter - 07/12 - Backlog"))
        assertEquals(Result.Task("Ligar - João", null, null), c("t: Ligar - João backlog"))
        assertEquals(Result.Task("Avisar o João", null, null), c("Avisar o João"))
        assertEquals(Result.Task("Pagar luz", today, null, remind = true), c("Pagar luz avisar"))
    }

    @Test fun repeticao() {
        fun r(s: String) = c(s) as Result.Task
        val inter = r("t: Pagar CC Inter todo dia 7 avisar")
        assertEquals("Pagar CC Inter", inter.title)
        assertEquals(LocalDate.of(2026, 12, 7), inter.dueDate)
        assertEquals("FREQ=MONTHLY;BYMONTHDAY=7", inter.recurrence?.format())
        assertEquals(true, inter.remind)
        // Dia já passado neste mês: começa no mês que vem.
        assertEquals(LocalDate.of(2027, 1, 2), r("Aluguel todo mês dia 2").dueDate)
        assertEquals("Aluguel", r("Aluguel todo mês dia 2").title)
        val luz = r("Pagar luz 15/12 mensal")
        assertEquals(LocalDate.of(2026, 12, 15), luz.dueDate)
        assertEquals("FREQ=MONTHLY", luz.recurrence?.format())
        val lixo = r("Tirar o lixo toda segunda 20h")
        assertEquals(LocalDate.of(2026, 12, 7), lixo.dueDate)
        assertEquals("FREQ=WEEKLY;BYDAY=MO", lixo.recurrence?.format())
        assertEquals("Tirar o lixo", lixo.title)
        assertEquals(today, r("Remédio todo dia").dueDate)
        assertEquals("FREQ=DAILY", r("Remédio todo dia").recurrence?.format())
        assertEquals("FREQ=WEEKLY", r("Faxina semanal").recurrence?.format())
        assertEquals("FREQ=YEARLY", r("IPTU 10/02 todo ano").recurrence?.format())
    }

    @Test fun prefixo_de_lista() {
        val d = java.time.LocalDate.of(2026, 12, 3)
        fun list(s: String) = InboxClassifier.classify(s, d) as? InboxClassifier.Result.Shopping
        org.junit.Assert.assertEquals(null, list("c: leite")!!.list)
        org.junit.Assert.assertEquals("farmácia", list("C farmácia : dipirona")!!.list)
        org.junit.Assert.assertEquals("casa nova", list("c casa nova: 2 lâmpadas")!!.list)
        // Hora, endereço e palavras que só começam com c não são lista.
        for (s in listOf("c médico 14:30", "c https://example.com", "comprar: leite", "café: moer", "c leite"))
            org.junit.Assert.assertNull(s, list(s))
    }
}
