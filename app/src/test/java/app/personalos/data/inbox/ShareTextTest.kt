package app.personalos.data.inbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ShareTextTest {
    @Test fun navegador_titulo_vira_nota() {
        val raw = ShareText.compose("https://example.com/artigo", "Um artigo bom")!!
        assertEquals("https://example.com/artigo Um artigo bom", raw)
        val r = InboxClassifier.classify(raw, LocalDate.of(2026, 12, 3))
        assertEquals(InboxClassifier.Result.Link("https://example.com/artigo", "Um artigo bom"), r)
    }

    @Test fun texto_que_ja_tem_o_titulo_fica_como_veio() {
        assertEquals("Um artigo bom https://x.dev/a", ShareText.compose("Um artigo bom https://x.dev/a", "Um artigo bom"))
        assertEquals("Olha isso: https://x.dev/a", ShareText.compose("Olha isso: https://x.dev/a", "Compartilhado via App"))
    }

    @Test fun texto_sem_url_ignora_assunto() {
        assertEquals("t: Pagar luz todo dia 10 avisar", ShareText.compose("  t: Pagar luz todo dia 10 avisar ", "Nota"))
        assertEquals("Só o assunto", ShareText.compose(null, "Só o assunto"))
        assertNull(ShareText.compose("  ", null))
        assertEquals(ShareText.MAX, ShareText.compose("a".repeat(5000), null)!!.length)
    }
}
