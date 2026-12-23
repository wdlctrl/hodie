package app.hodie.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.hodie.R

/** Uma das 5 cores de destaque (as mesmas do akoue). */
data class AccentOption(val id: String, val label: String, val main: Color, val light: Color)

/** Destaque escolhido em Ajustes. É estado do Compose: trocar redesenha o app. */
object Accent {
    val options = listOf(
        AccentOption("orange", "laranja", Color(0xFFFF5500), Color(0xFFFF7733)),
        AccentOption("emerald", "esmeralda", Color(0xFF10B981), Color(0xFF34D399)),
        AccentOption("cyan", "ciano", Color(0xFF06B6D4), Color(0xFF22D3EE)),
        AccentOption("violet", "violeta", Color(0xFF8B5CF6), Color(0xFFA78BFA)),
        AccentOption("pink", "rosa", Color(0xFFEC4899), Color(0xFFF472B6)),
    )
    var current by mutableStateOf(options[0])
    fun byId(id: String?) = options.firstOrNull { it.id == id } ?: options[0]
}

/** Paleta do akoue: preto, cinzas zinc e um destaque. Os nomes antigos continuam para as telas não mudarem de uma vez. */
object Pal {
    val bg = Color(0xFF000000)
    val panel = Color(0xFF0C0C0E)
    val card = Color(0xFF0C0C0E)
    val field = Color(0xFF0D0D0F)
    val raised = Color(0xFF18181B)
    val line = Color(0xFF18181B)
    val border = Color(0xFF27272A)
    val decor = Color(0xFF3F3F46)
    val text = Color(0xFFF4F4F5)
    val white = Color(0xFFFFFFFF)
    val soft = Color(0xFFD4D4D8)
    val muted = Color(0xFFA1A1AA)
    val faint = Color(0xFF71717A)
    val box = Color(0xFF52525B)
    val accent: Color get() = Accent.current.main
    val accentLight: Color get() = Accent.current.light
    /** Texto sobre o destaque: sempre preto. */
    val onAccent = Color(0xFF000000)
    val tagBg = Color(0xFF18181B)
    val tagText: Color get() = Accent.current.light
    /** Atrasado e ações destrutivas. */
    val late = Color(0xFFF87171)
    val medium = Color(0xFFF59E0B)
    val danger = Color(0xFFF87171)
    val ok: Color get() = Accent.current.main

    // Prioridades: baixa, média, alta, urgente (só na borda do quadrado da tarefa).
    val prioLow = Color(0xFFE3C770)
    val prioMedium = Color(0xFFF5A25D)
    val prioHigh = Color(0xFFF2665E)
    val prioUrgent = Color(0xFFB49BFF)
}

val Inter = FontFamily(
    Font(R.font.inter_200, FontWeight.ExtraLight),
    Font(R.font.inter_300, FontWeight.Light),
    Font(R.font.inter_400, FontWeight.Normal),
    Font(R.font.inter_500, FontWeight.Medium),
    Font(R.font.inter_600, FontWeight.SemiBold),
)

val Mono = FontFamily(
    Font(R.font.jbmono_400, FontWeight.Normal),
    Font(R.font.jbmono_500, FontWeight.Medium),
)

/** Rótulo de console: JetBrains Mono, pequeno, cinza. */
fun mono(size: Int = 11, color: Color = Pal.faint, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Mono, fontSize = size.sp, color = color, fontWeight = weight, letterSpacing = 0.4.sp)

private val InterTypography = Typography().let { t ->
    fun TextStyle.inter() = copy(fontFamily = Inter)
    Typography(
        displayLarge = t.displayLarge.inter(), displayMedium = t.displayMedium.inter(), displaySmall = t.displaySmall.inter(),
        headlineLarge = t.headlineLarge.inter(), headlineMedium = t.headlineMedium.inter(), headlineSmall = t.headlineSmall.inter(),
        titleLarge = t.titleLarge.inter(), titleMedium = t.titleMedium.inter(), titleSmall = t.titleSmall.inter(),
        bodyLarge = t.bodyLarge.inter(), bodyMedium = t.bodyMedium.inter(), bodySmall = t.bodySmall.inter(),
        labelLarge = t.labelLarge.inter(), labelMedium = t.labelMedium.inter(), labelSmall = t.labelSmall.inter(),
    )
}

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Pal.accent, onPrimary = Pal.onAccent,
        background = Pal.bg, onBackground = Pal.text,
        surface = Pal.bg, onSurface = Pal.text,
        surfaceVariant = Pal.card, onSurfaceVariant = Pal.muted,
        surfaceContainer = Pal.panel, surfaceContainerLow = Pal.panel, surfaceContainerHigh = Pal.panel, surfaceContainerHighest = Pal.raised,
        outline = Pal.border, outlineVariant = Pal.line, error = Pal.danger,
    ),
    typography = InterTypography,
    content = content,
)

fun priorityColor(p: Int) = when (p) {
    1 -> Pal.prioLow; 2 -> Pal.prioMedium; 3 -> Pal.prioHigh; 4 -> Pal.prioUrgent; else -> Pal.box
}

/** Ícone de repetição (seta em círculo), desenhado à mão: o app não usa pacote de ícones. */
@Composable
fun RepeatIcon(color: Color, size: Dp = 13.dp) = Canvas(Modifier.size(size)) {
    val s = this.size.minDimension
    val stroke = Stroke(width = s * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val r = s * 0.36f
    drawArc(color, startAngle = -60f, sweepAngle = 300f, useCenter = false,
        topLeft = androidx.compose.ui.geometry.Offset(center.x - r, center.y - r),
        size = androidx.compose.ui.geometry.Size(r * 2, r * 2), style = stroke)
    // ponta da seta no fim do arco (ângulo -60°)
    val ex = center.x + r * 0.5f
    val ey = center.y - r * 0.866f
    val p = Path().apply {
        moveTo(ex - s * 0.22f, ey - s * 0.04f)
        lineTo(ex, ey)
        lineTo(ex - s * 0.04f, ey + s * 0.22f)
    }
    drawPath(p, color, style = stroke)
}

/** Ícone de sino (lembrete). */
@Composable
fun ClipIcon(color: Color, size: Dp = 13.dp) = Canvas(Modifier.size(size)) {
    val s = this.size.minDimension
    val p = Path().apply {
        moveTo(s * 0.72f, s * 0.3f)
        lineTo(s * 0.72f, s * 0.68f)
        cubicTo(s * 0.72f, s * 1.0f, s * 0.26f, s * 1.0f, s * 0.26f, s * 0.68f)
        lineTo(s * 0.26f, s * 0.26f)
        cubicTo(s * 0.26f, s * 0.02f, s * 0.57f, s * 0.02f, s * 0.57f, s * 0.26f)
        lineTo(s * 0.57f, s * 0.64f)
    }
    drawPath(p, color, style = Stroke(width = s * 0.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

@Composable
fun BellIcon(color: Color, size: Dp = 13.dp) = Canvas(Modifier.size(size)) {
    val w = this.size.width
    val h = this.size.height
    val stroke = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val p = Path().apply {
        moveTo(w * 0.2f, h * 0.72f)
        lineTo(w * 0.8f, h * 0.72f)
        lineTo(w * 0.72f, h * 0.6f)
        lineTo(w * 0.72f, h * 0.4f)
        cubicTo(w * 0.72f, h * 0.12f, w * 0.28f, h * 0.12f, w * 0.28f, h * 0.4f)
        lineTo(w * 0.28f, h * 0.6f)
        close()
    }
    drawPath(p, color, style = stroke)
    drawLine(color, androidx.compose.ui.geometry.Offset(w * 0.42f, h * 0.86f), androidx.compose.ui.geometry.Offset(w * 0.58f, h * 0.86f), strokeWidth = w * 0.11f, cap = StrokeCap.Round)
}

/** Quadrado de concluir, com 44dp de área de toque. */
@Composable
fun CheckSquare(checked: Boolean, label: String, onToggle: () -> Unit, size: Dp = 22.dp, color: Color = Pal.box) {
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Checkbox, onClickLabel = label, onClick = onToggle)
            .semantics { contentDescription = label; stateDescription = if (checked) "feita" else "pendente" },
        contentAlignment = Alignment.Center,
    ) {
        val shape = RoundedCornerShape(size * 0.25f)
        Box(
            Modifier.size(size * 0.9f).clip(shape)
                .then(if (checked) Modifier.background(Pal.accent) else Modifier.border(1.5.dp, color, shape)),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Canvas(Modifier.size(size * 0.6f)) {
                val w = this.size.width
                val h = this.size.height
                val p = Path().apply {
                    moveTo(0f, h * 0.5f)
                    lineTo(w * 0.38f, h * 0.85f)
                    lineTo(w, h * 0.12f)
                }
                drawPath(p, Pal.onAccent, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Square, join = StrokeJoin.Miter))
            }
        }
    }
}

/** Botão de um grupo de opções (data, repetição, prioridade…). */
@Composable
fun Segment(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clip(shape)
            .then(if (selected) Modifier.background(Pal.text) else Modifier.border(1.dp, Pal.border, shape))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label, fontSize = 14.sp, textAlign = TextAlign.Center,
            color = if (selected) Pal.bg else Pal.muted,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

@Composable
fun SegmentRow(options: List<Pair<String, String>>, selected: String?, onPick: (String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((id, label) in options) Segment(label, id == selected, Modifier.weight(1f)) { onPick(id) }
    }
}

/** Chip de tag (#nome), ligado ou não. */
@Composable
fun TagChip(name: String, on: Boolean, onClick: (() -> Unit)? = null) {
    val shape = RoundedCornerShape(99.dp)
    Box(
        Modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(if (on) Pal.tagBg else Color.Transparent)
            .border(BorderStroke(1.dp, if (on) Pal.accentLight else Pal.border), shape)
            .then(if (onClick != null) Modifier.clickable(role = Role.Checkbox, onClick = onClick) else Modifier)
            .semantics { if (onClick != null) selected = on }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text("#$name", style = mono(12, if (on) Pal.tagText else Pal.muted)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipFlow(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }

/** Título de seção no estilo console: "TAREFAS · 1 ATRASADA". */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, color: Color = Pal.faint) =
    Text(text.uppercase(), style = mono(11, color), modifier = modifier.semantics { heading() })

/** Rótulo de seção com uma ação à direita, como "[todas]". */
@Composable
fun ConsoleLabel(text: String, action: String? = null, color: Color = Pal.faint, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SectionTitle(text, Modifier.weight(1f), color)
        if (action != null && onAction != null) ConsoleButton(action, onClick = onAction)
    }
}

/** Comando entre colchetes, como no akoue: "[novo]". */
@Composable
fun ConsoleButton(label: String, color: Color = Pal.muted, onClickLabel: String? = null, onClick: () -> Unit) =
    Box(
        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(6.dp))
            .clickable(role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = mono(11, color)) }

/** Linha divisória fina entre itens de lista. */
@Composable
fun Hairline(modifier: Modifier = Modifier) =
    Box(modifier.fillMaxWidth().height(1.dp).background(Pal.line))
