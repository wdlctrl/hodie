package app.hodie.data.settings

import app.hodie.data.tasks.BadInput
import app.hodie.data.tasks.TestDb
import app.hodie.data.tasks.io
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UiSettingsTest {
    private val t = TestDb()

    @After fun close() = t.close()

    @Test fun destaque_padrao_troca_e_persiste() = io {
        val ui = UiSettings(t.db)
        assertEquals("orange", ui.load().accent)
        ui.update(UiPrefs(accent = "cyan"))
        assertEquals("cyan", ui.prefs.value.accent)
        assertEquals("cyan", UiSettings(t.db).load().accent)
        try { ui.update(UiPrefs(accent = "azul")); fail() } catch (_: BadInput) {}
        assertEquals("cyan", ui.prefs.value.accent)
    }
}
