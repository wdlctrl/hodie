package app.personalos.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.personalos.PersonalOsApp
import app.personalos.data.db.Habit
import app.personalos.data.habits.HabitInput
import app.personalos.data.habits.HabitMath
import app.personalos.data.tasks.BadInput
import kotlinx.coroutines.launch

/** Cores do formulário (as do protótipo). Uma cor vinda do Loop fora delas aparece como 7ª opção. */
val HABIT_COLORS = listOf(
    "#8AB4FF" to "azul", "#6FD3A8" to "verde", "#F5A25D" to "laranja",
    "#E58FD0" to "rosa", "#F5C75D" to "amarelo", "#B49BFF" to "lilás",
)

private val WD_NAMES = listOf("segunda", "terça", "quarta", "quinta", "sexta", "sábado", "domingo")

fun parseColor(hex: String): Color = Color(0xFF000000 or hex.removePrefix("#").toLong(16))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitFormScreen(app: PersonalOsApp, screen: Screen.HabitForm, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    val scope = rememberCoroutineScope()

    var loaded by remember { mutableStateOf(screen.id == null) }
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(Habit.KIND_BOOLEAN) }
    var targetType by remember { mutableStateOf(Habit.TARGET_AT_LEAST) }
    var target by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("") }
    // daily · weekly · days · other (frequência do Loop que não cabe nas três)
    var freq by remember { mutableStateOf("daily") }
    var times by remember { mutableIntStateOf(3) }
    var other by remember { mutableStateOf(1 to 1) }
    var days by remember { mutableIntStateOf(1 or 4 or 16) }
    var reminder by remember { mutableStateOf<String?>(null) }
    var color by remember { mutableStateOf<String?>(HABIT_COLORS[0].first) }
    var originalColor by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pickTime by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val id = screen.id ?: return@LaunchedEffect
        val h = app.habits.get(id) ?: return@LaunchedEffect onDone()
        name = h.name; description = h.description.orEmpty(); kind = h.kind
        targetType = h.targetType ?: Habit.TARGET_AT_LEAST
        target = h.targetValue?.let(HabitMath::num).orEmpty(); unit = h.targetUnit.orEmpty()
        when {
            h.weekdays != null -> { freq = "days"; days = h.weekdays }
            h.freqNum >= h.freqDen -> freq = "daily"
            h.freqDen == 7 -> { freq = "weekly"; times = h.freqNum }
            else -> { freq = "other"; other = h.freqNum to h.freqDen }
        }
        reminder = h.reminderTime
        color = h.color; originalColor = h.color
        loaded = true
    }
    if (!loaded) return

    fun input(): HabitInput {
        val numeric = kind == Habit.KIND_NUMERIC
        val (num, den) = when (freq) {
            "weekly" -> times to 7
            "other" -> other
            else -> 1 to 1
        }
        return HabitInput(
            name = name, description = description, kind = kind,
            targetValue = if (numeric) target.replace(',', '.').toDoubleOrNull() ?: 0.0 else null,
            targetUnit = if (numeric) unit else null,
            targetType = if (numeric) targetType else null,
            freqNum = num, freqDen = den,
            weekdays = if (freq == "days") days else null,
            color = color, reminderTime = reminder,
        )
    }

    fun save() = scope.launch {
        try {
            if (screen.id == null) app.habits.create(input()) else app.habits.update(screen.id, input())
            onDone()
        } catch (e: BadInput) {
            error = e.message
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onDone) { Text("‹", fontSize = 24.sp, color = Pal.text, modifier = Modifier.semantics { contentDescription = "Voltar" }) }
            Text(if (screen.id == null) "Novo hábito" else "Editar hábito", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Box(
                Modifier.height(40.dp).clip(RoundedCornerShape(10.dp)).background(Pal.accent)
                    .clickable(role = Role.Button) { save() }.padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text("Salvar", color = Pal.onAccent, fontWeight = FontWeight.SemiBold) }
        }
        HorizontalDivider(color = Pal.line)

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Field("Nome", name, { name = it; error = null }, big = true)
            error?.let { Text(it, color = Pal.danger, fontSize = 13.sp) }
            Field("Pergunta ou nota (opcional)", description, { description = it })

            Labeled("Tipo") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SegmentRow(listOf(Habit.KIND_BOOLEAN to "Sim / não", Habit.KIND_NUMERIC to "Número"), kind) { kind = it }
                    if (kind == Habit.KIND_NUMERIC) {
                        SegmentRow(listOf(Habit.TARGET_AT_LEAST to "Pelo menos", Habit.TARGET_AT_MOST to "No máximo"), targetType) { targetType = it }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SmallField("Meta", target, { target = it.filter { c -> c.isDigit() || c == ',' || c == '.' }.take(9) }, Modifier.width(100.dp), number = true)
                            SmallField("Unidade", unit, { unit = it.take(30) }, Modifier.weight(1f))
                        }
                    }
                }
            }

            Labeled("Frequência") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val opts = buildList {
                        add("daily" to "Todo dia"); add("weekly" to "X por semana"); add("days" to "Dias certos")
                        if (freq == "other") add("other" to "Outra")
                    }
                    SegmentRow(opts, freq) { freq = it }
                    when (freq) {
                        "weekly" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StepButton("−", "Menos uma vez") { times = maxOf(1, times - 1) }
                            Text("$times ${if (times == 1) "vez" else "vezes"} por semana", modifier = Modifier.width(150.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            StepButton("+", "Mais uma vez") { times = minOf(6, times + 1) }
                        }
                        "days" -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            WD_NAMES.forEachIndexed { i, wd ->
                                val bit = 1 shl i
                                val on = days and bit != 0
                                Box(
                                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(12.dp))
                                        .then(if (on) Modifier.background(Pal.accent) else Modifier.background(Pal.card).border(1.dp, Pal.border, RoundedCornerShape(12.dp)))
                                        .clickable(role = Role.Checkbox) { days = days xor bit }
                                        .semantics { contentDescription = wd; selected = on },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(wd.take(1).uppercase(), color = if (on) Pal.onAccent else Pal.soft, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                                }
                            }
                        }
                        "other" -> Text(
                            "Do Loop: " + HabitMath.freqLabel(Habit(name = "", freqNum = other.first, freqDen = other.second, createdAt = 0, updatedAt = 0)),
                            fontSize = 13.sp, color = Pal.muted,
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.card)
                    .clickable(role = Role.Switch) { if (reminder == null) pickTime = true else reminder = null }
                    .semantics { stateDescription = if (reminder != null) "ligado" else "desligado" }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Lembrete")
                    Text(reminder?.let { "às $it, se ainda não marcou" } ?: "sem notificação", fontSize = 12.sp, color = Pal.muted)
                }
                if (reminder != null) TextButton(onClick = { pickTime = true }) { Text("Mudar hora") }
                val on = reminder != null
                Box(Modifier.width(46.dp).height(28.dp).clip(RoundedCornerShape(99.dp)).background(if (on) Pal.accent else Pal.box)) {
                    Box(Modifier.padding(start = if (on) 21.dp else 3.dp, top = 3.dp).size(22.dp).clip(CircleShape).background(Color.White))
                }
            }

            Labeled("Cor") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val options = HABIT_COLORS + listOfNotNull(
                        originalColor?.takeIf { c -> HABIT_COLORS.none { it.first.equals(c, true) } }?.let { it to "cor do Loop" },
                    )
                    for ((hex, label) in options) {
                        val on = color.equals(hex, true)
                        Box(
                            Modifier.size(44.dp).clickable(role = Role.RadioButton) { color = hex }
                                .semantics { contentDescription = "Cor $label"; selected = on },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(if (on) 34.dp else 30.dp).clip(CircleShape)
                                    .then(if (on) Modifier.border(2.dp, Pal.text, CircleShape).padding(4.dp) else Modifier)
                                    .clip(CircleShape).background(parseColor(hex)),
                            )
                        }
                    }
                }
            }

            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Pal.panel).border(1.dp, Pal.line, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("Como vai aparecer", fontSize = 12.sp, color = Pal.muted)
                Text(summary(input()))
            }

            if (screen.id != null) {
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.heightIn(min = 44.dp)) {
                    Text("Excluir hábito", color = Pal.danger)
                }
            }
        }
    }

    if (pickTime) {
        val (h, m) = (reminder ?: "21:00").split(':').map(String::toInt)
        val state = rememberTimePickerState(initialHour = h, initialMinute = m, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = { reminder = "%02d:%02d".format(state.hour, state.minute); pickTime = false }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancelar") } },
            text = { TimePicker(state) },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Excluir hábito?") },
            text = { Text("\"$name\" e todo o histórico somem de vez. Para só tirar da lista, use Arquivar no detalhe.") },
            confirmButton = {
                TextButton(onClick = { scope.launch { app.habits.delete(screen.id!!); confirmDelete = false; onDone() } }) {
                    Text("Excluir", color = Pal.danger)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

private fun summary(i: HabitInput): String {
    val h = Habit(
        name = i.name, kind = i.kind, targetValue = i.targetValue, targetUnit = i.targetUnit?.ifBlank { null },
        targetType = i.targetType, freqNum = i.freqNum, freqDen = i.freqDen, weekdays = i.weekdays?.takeIf { it != 127 },
        createdAt = 0, updatedAt = 0,
    )
    val goal = HabitMath.goalLabel(h)?.let { "$it, " }.orEmpty()
    val freq = HabitMath.freqLabel(h).let { if (h.weekdays != null && it != "todo dia") "em $it" else it }
    val name = i.name.trim().ifEmpty { "Sem nome" }
    return buildString {
        append("$name: $goal$freq.")
        if (h.weekdays != null) append(" Só aparece em Hoje nesses dias.")
        if (HabitMath.period(h) != HabitMath.Period.DAY) append(" Sai de Hoje quando a meta do período é batida.")
    }
}

@Composable
private fun SmallField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier, number: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 12.sp, color = Pal.muted)
        Box(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(Pal.card)
                .border(1.dp, Pal.border, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 11.dp),
        ) {
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = true,
                textStyle = TextStyle(color = Pal.text, fontSize = 15.sp),
                cursorBrush = SolidColor(Pal.accent),
                keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            )
        }
    }
}
