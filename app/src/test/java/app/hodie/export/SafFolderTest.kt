package app.hodie.export

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.hodie.FakeDocuments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** A pasta do backup automático pelo caminho de verdade: DocumentsContract e um DocumentsProvider. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SafFolderTest {
    @get:Rule val tmp = TemporaryFolder()
    private val folder by lazy { SafFolder(ApplicationProvider.getApplicationContext(), FakeDocuments.TREE) }

    @Before fun install() = FakeDocuments.install(tmp.root)

    @Test fun nome_da_pasta_sem_o_volume() = assertEquals("Backups/hodie", folder.label)

    @Test fun cria_troca_lista_e_apaga() {
        File(tmp.root, "foto.jpg").writeText("minha")
        folder.create("a.zip").use { it.write("primeira versão".toByteArray()) }
        folder.create("a.zip").use { it.write("nova".toByteArray()) } // o mesmo nome troca, não duplica
        assertEquals(listOf("a.zip", "foto.jpg"), folder.names().sorted())
        assertEquals("nova", File(tmp.root, "a.zip").readText())

        folder.delete("a.zip")
        folder.delete("nunca existiu.zip")
        assertEquals(listOf("foto.jpg"), folder.names())
        assertEquals("minha", File(tmp.root, "foto.jpg").readText())
    }

    @Test fun pasta_que_sumiu_da_erro_em_vez_de_parecer_vazia() {
        val gone = SafFolder(ApplicationProvider.getApplicationContext(), FakeDocuments.TREE.replace(FakeDocuments.AUTHORITY, "app.que.saiu"))
        assertThrows(Exception::class.java) { gone.names() }
    }
}
