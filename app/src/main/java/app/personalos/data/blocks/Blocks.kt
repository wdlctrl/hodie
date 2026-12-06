package app.personalos.data.blocks

import app.personalos.data.agenda.AgendaDay
import app.personalos.data.agenda.AgendaEvent
import app.personalos.data.db.BlockGoal
import app.personalos.data.db.BlockRule
import app.personalos.data.db.GoalProgress
import app.personalos.data.tasks.TagView
import app.personalos.data.tasks.TaskBoard
import app.personalos.data.tasks.TaskView
import kotlinx.serialization.Serializable
import java.text.Normalizer

@Serializable
data class GoalView(val id: Long, val name: String, val target: Int)

/** Um nome de evento e o que ele vira. Sem regra salva, vem como rotina. */
@Serializable
data class BlockRuleView(
    val key: String,
    val name: String,
    val kind: String,
    val tag: TagView? = null,
    val goals: List<GoalView> = emptyList(),
    /** Quantas vezes apareceu na agenda (4 semanas para trás, 1 para frente). */
    val seen: Int = 0,
)

@Serializable
data class BlockSettings(val permission: Boolean, val rules: List<BlockRuleView>)

@Serializable
data class GoalInput(val id: Long? = null, val name: String, val target: Int)

@Serializable
data class RuleInput(
    val name: String,
    val kind: String,
    /** Nome da tag de contexto, sem "#". */
    val tag: String? = null,
    val goals: List<GoalInput> = emptyList(),
)

@Serializable
data class BlockGoalDay(val id: Long, val name: String, val target: Int, val count: Int)

@Serializable
data class DayBlock(
    val eventId: Long,
    val title: String,
    val color: String,
    val start: String,
    val end: String,
    /** past · now · next · later, como na agenda. */
    val state: String,
    val minutes: Int,
    val key: String,
    /** routine · work · study · plan */
    val kind: String,
    val tag: TagView? = null,
    val goals: List<BlockGoalDay> = emptyList(),
    /** Tarefas de hoje (e atrasadas) do contexto que caem neste bloco. */
    val taskIds: List<Long> = emptyList(),
    /** No estudo: o próximo passo (sem data) de cada projeto ou área ativa do contexto. */
    val steps: List<TaskView> = emptyList(),
)

@Serializable
data class BlocksDay(
    val date: String,
    val permission: Boolean = true,
    /** Há pelo menos uma regra que não é rotina: a Hoje mostra os blocos. */
    val configured: Boolean = false,
    val allDay: List<AgendaEvent> = emptyList(),
    val blocks: List<DayBlock> = emptyList(),
    /** Tarefas de hoje e atrasadas que não caíram em bloco nenhum. */
    val looseTaskIds: List<Long> = emptyList(),
    /** Quando o dia foi planejado (ms); null = ainda não. */
    val plannedAt: Long? = null,
)

@Serializable
data class GoalBump(val goalId: Long, val start: String, val delta: Int)

/** Monta os blocos do dia. Puro: testável sem Android. */
object BlockBuilder {
    private val MARKS = Regex("\\p{M}+")
    private val SPACES = Regex("\\s+")

    /** "  Oração  e Planejamento " → "oracao e planejamento" */
    fun key(title: String): String =
        Normalizer.normalize(title, Normalizer.Form.NFD).replace(MARKS, "")
            .lowercase().trim().replace(SPACES, " ")

    const val STUDY_TAG = "estudos"

    /** O próximo passo sem data de cada projeto ou área ativa com a tag (os com data já vêm como tarefa). */
    fun nextSteps(projects: List<TaskView>, tagId: Long, skip: Collection<Long> = emptyList()): List<TaskView> =
        projects.filter { p -> p.completedAt == null && !p.later && p.tags.any { it.id == tagId } }
            .mapNotNull(TaskBoard::nextStep)
            .filter { it.dueDate == null && it.id !in skip }

    fun build(
        agenda: AgendaDay,
        rules: Map<String, BlockRule>,
        tags: Map<Long, TagView>,
        goals: Map<String, List<BlockGoal>>,
        progress: List<GoalProgress>,
        /** Atrasadas + de hoje (inclui as concluídas hoje, para não sumirem no toque). */
        tasks: List<TaskView>,
        /** Do planejar: tarefa → início do bloco ("" = hoje, sem bloco). */
        planned: Map<Long, String> = emptyMap(),
        plannedAt: Long? = null,
        /** Projetos e áreas, para os próximos passos do estudo. */
        projects: List<TaskView> = emptyList(),
    ): BlocksDay {
        // Estudo sem tag escolhida usa a #estudos, se ela existir.
        val studyTag = tags.values.firstOrNull { key(it.name) == STUDY_TAG }
        val configured = rules.values.any { it.kind != BlockRule.KIND_ROUTINE }
        val done = progress.associateBy { it.goalId to it.start }
        val blocks = agenda.events.map { e ->
            val k = key(e.title)
            val rule = rules[k]
            val kind = rule?.kind ?: BlockRule.KIND_ROUTINE
            val start = e.start ?: "00:00"
            val work = kind == BlockRule.KIND_WORK
            val study = kind == BlockRule.KIND_STUDY
            DayBlock(
                eventId = e.id, title = e.title, color = e.color,
                start = start, end = e.end ?: "24:00", state = e.state, minutes = e.minutes,
                key = k, kind = kind,
                tag = if (work) rule?.tagId?.let(tags::get) else if (study) rule?.tagId?.let(tags::get) ?: studyTag else null,
                goals = if (!work) emptyList() else goals[k].orEmpty().map { g ->
                    val p = done[g.id to start]
                    BlockGoalDay(g.id, g.name, p?.target ?: g.target, p?.count ?: 0)
                },
            )
        }
        // Posta no planejar: fica no bloco escolhido. Sem plano, cada tarefa vai para o primeiro
        // bloco do contexto que ainda não passou. Com o dia planejado, o que não foi posto fica sem bloco.
        val byBlock = HashMap<Int, MutableList<Long>>()
        val loose = mutableListOf<Long>()
        val order = planned.keys.withIndex().associate { (i, id) -> id to i }
        for (t in tasks.sortedBy { order[it.id] ?: Int.MAX_VALUE }) {
            val at = planned[t.id]
            val i = when {
                at != null -> blocks.indexOfFirst { it.start == at && it.kind != BlockRule.KIND_ROUTINE }
                plannedAt != null -> -1
                else -> {
                    val ids = t.tags.mapTo(HashSet()) { it.id }
                    blocks.indexOfFirst { it.state != "past" && it.tag != null && it.tag.id in ids }
                }
            }
            if (i >= 0) byBlock.getOrPut(i) { mutableListOf() }.add(t.id) else loose.add(t.id)
        }
        return BlocksDay(
            date = agenda.date,
            permission = agenda.permission,
            configured = configured,
            allDay = agenda.allDay,
            blocks = blocks.mapIndexed { i, b ->
                val ids = byBlock[i].orEmpty()
                b.copy(taskIds = ids, steps = if (b.kind == BlockRule.KIND_STUDY && b.tag != null) nextSteps(projects, b.tag.id, ids) else emptyList())
            },
            looseTaskIds = loose,
            plannedAt = plannedAt,
        )
    }
}
