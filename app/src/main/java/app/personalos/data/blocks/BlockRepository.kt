package app.personalos.data.blocks

import androidx.room.withTransaction
import app.personalos.data.agenda.AgendaRepository
import app.personalos.data.db.AppDatabase
import app.personalos.data.db.BlockGoal
import app.personalos.data.db.BlockRule
import app.personalos.data.db.GoalProgress
import app.personalos.data.tasks.BadInput
import app.personalos.data.tasks.TagView
import app.personalos.data.tasks.TaskRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Blocos do dia: a agenda (só leitura) mais as regras de cada nome de evento, as metas e as tarefas do contexto.
 * Chamar fora da thread principal: lê o calendário do aparelho.
 */
class BlockRepository(
    private val db: AppDatabase,
    private val agenda: AgendaRepository,
    private val tasks: TaskRepository,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.blocks()
    private val versionState = MutableStateFlow(0)
    /** Muda quando regras ou contagens mudam (para as telas recarregarem). */
    val version: StateFlow<Int> = versionState

    suspend fun day(): BlocksDay {
        val a = agenda.day()
        val l = tasks.lists()
        val rules = dao.rules().associateBy { it.key }
        return BlockBuilder.build(
            agenda = a,
            rules = rules,
            tags = tags(),
            goals = dao.goals().groupBy { it.ruleKey },
            progress = dao.progress(a.date),
            tasks = l.overdue + l.today,
            planned = dao.planTasks(a.date).associate { it.taskId to it.start },
            plannedAt = dao.plan(a.date)?.plannedAt,
            projects = l.projects,
        )
    }

    suspend fun settings(): BlockSettings {
        val today = agenda.today()
        val seen = agenda.titles(today.minusDays(28), today.plusDays(7))
        val permission = agenda.day(today).permission
        val counts = seen.groupingBy(BlockBuilder::key).eachCount()
        // O nome mostrado é o que mais aparece com essa chave.
        val names = seen.groupBy(BlockBuilder::key).mapValues { (_, v) -> v.groupingBy { it }.eachCount().maxBy { it.value }.key }
        val rules = dao.rules().associateBy { it.key }
        val goals = dao.goals().groupBy { it.ruleKey }
        val tags = tags()
        val keys = (rules.keys + counts.keys)
        val views = keys.map { k ->
            val r = rules[k]
            BlockRuleView(
                key = k,
                name = r?.name ?: names[k] ?: k,
                kind = r?.kind ?: BlockRule.KIND_ROUTINE,
                tag = r?.tagId?.let(tags::get),
                goals = goals[k].orEmpty().map { GoalView(it.id, it.name, it.target) },
                seen = counts[k] ?: 0,
            )
        }
        val order = listOf(BlockRule.KIND_WORK, BlockRule.KIND_STUDY, BlockRule.KIND_PLAN, BlockRule.KIND_ROUTINE)
        return BlockSettings(
            permission,
            views.sortedWith(compareBy({ order.indexOf(it.kind) }, { -it.seen }, { it.name.lowercase() })),
        )
    }

    suspend fun setRule(rawKey: String, input: RuleInput): BlockSettings {
        val key = BlockBuilder.key(rawKey)
        if (key.isEmpty()) throw BadInput("Nome do bloco vazio.")
        if (input.kind !in BlockRule.KINDS) throw BadInput("Tipo de bloco inválido.")
        val name = input.name.trim().ifEmpty { rawKey.trim() }
        // Execução e estudo têm contexto (no estudo, sem tag vale a #estudos).
        val withTag = input.kind == BlockRule.KIND_WORK || input.kind == BlockRule.KIND_STUDY
        val tagName = input.tag?.trim()?.removePrefix("#")?.trim()?.takeIf { withTag && it.isNotEmpty() }
        val goals = input.goals.map { g ->
            val n = g.name.trim()
            if (n.isEmpty()) throw BadInput("Meta sem nome.")
            if (g.target !in 1..99) throw BadInput("O alvo de \"$n\" precisa ficar entre 1 e 99.")
            g.copy(name = n)
        }
        db.withTransaction {
            val tagId = tagName?.let { tasks.tagId(it) }
            dao.putRule(BlockRule(key, name, input.kind, tagId, now()))
            val current = dao.goals().filter { it.ruleKey == key }.associateBy { it.id }
            val kept = HashSet<Long>()
            goals.forEachIndexed { i, g ->
                val old = g.id?.let(current::get)
                if (old != null) {
                    kept += old.id
                    dao.updateGoal(old.copy(name = g.name, target = g.target, position = i))
                } else {
                    dao.insertGoal(BlockGoal(ruleKey = key, name = g.name, target = g.target, position = i))
                }
            }
            for (g in current.values) if (g.id !in kept) dao.updateGoal(g.copy(archivedAt = now()))
        }
        versionState.value++
        return settings()
    }

    /** +1 / −1 numa meta do bloco que começa em [start], hoje. */
    suspend fun bump(b: GoalBump): BlocksDay {
        if (!Regex("\\d{2}:\\d{2}").matches(b.start)) throw BadInput("Horário inválido.")
        dao.goal(b.goalId) ?: throw NoSuchElementException()
        val date = agenda.today().toString()
        val old = dao.progress(b.goalId, date, b.start)
        dao.putProgress(GoalProgress(b.goalId, date, b.start, maxOf(0, (old?.count ?: 0) + b.delta), old?.target))
        versionState.value++
        return day()
    }

    /** Avisa as telas que algo do dia mudou (o planejar mexe nas tarefas e nas metas). */
    fun touch() { versionState.value++ }

    /** Início do bloco "planejar" de hoje, se o dia ainda não foi planejado (para o aviso). */
    suspend fun planAlarm(): Long? {
        val d = day()
        if (d.plannedAt != null || !d.permission) return null
        val b = d.blocks.firstOrNull { it.kind == BlockRule.KIND_PLAN } ?: return null
        return agenda.at(b.start)
    }

    private suspend fun tags(): Map<Long, TagView> =
        db.tags().all().associate { it.id to TagView(it.id, it.name, it.color) }
}
