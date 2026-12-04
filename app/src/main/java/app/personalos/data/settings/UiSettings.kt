package app.personalos.data.settings

import app.personalos.data.db.AppDatabase
import app.personalos.data.db.Setting
import app.personalos.data.tasks.BadInput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

@Serializable
data class UiPrefs(val accent: String = UiSettings.DEFAULT_ACCENT)

/** Preferências de aparência, guardadas em `settings` (vão no export) e lidas pelo app e pelo painel. */
class UiSettings(private val db: AppDatabase) {
    private val state = MutableStateFlow(UiPrefs())
    val prefs: StateFlow<UiPrefs> = state

    suspend fun load(): UiPrefs {
        state.value = UiPrefs(accent = db.settings().get(Setting.ACCENT)?.takeIf { it in ACCENTS } ?: DEFAULT_ACCENT)
        return state.value
    }

    suspend fun update(p: UiPrefs): UiPrefs {
        if (p.accent !in ACCENTS) throw BadInput("Cor desconhecida.")
        db.settings().put(Setting(Setting.ACCENT, p.accent))
        state.value = p
        return p
    }

    companion object {
        const val DEFAULT_ACCENT = "orange"
        val ACCENTS = listOf("orange", "emerald", "cyan", "violet", "pink")
    }
}
