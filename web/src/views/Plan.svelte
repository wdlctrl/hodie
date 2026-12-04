<script lang="ts">
  import { api, type PlanAction, type PlanBlock, type PlanDay, type PlanItem, type Task } from '../api'
  import { longDate, taskMeta } from '../format'

  let { onClose, onOpen }: { onClose: () => void; onOpen: (t: Task) => void } = $props()

  const S = '  ·  '
  let plan = $state<PlanDay | null>(null)
  let error = $state<string | null>(null)
  let filter = $state<string>('all')
  let selected = $state(0)
  let drafts = $state<Record<string, string>>({})

  async function run(p: Promise<PlanDay>) {
    try { plan = await p; error = null } catch (e) { error = (e as Error).message }
  }
  run(api.plan())

  const GROUPS: { id: PlanItem['group']; label: string }[] = [
    { id: 'yesterday', label: 'de ontem' },
    { id: 'today', label: 'para hoje' },
    { id: 'context', label: 'sem data, do contexto' },
  ]
  const contexts = $derived([...new Map((plan?.blocks ?? []).filter((b) => b.tag).map((b) => [b.tag!.id, b.tag!])).values()])
  const matches = (i: PlanItem) =>
    filter === 'all' ? true
    : filter === 'yesterday' ? i.group === 'yesterday'
    : filter === 'none' ? !i.task.tags.some((t) => contexts.some((c) => c.id === t.id))
    : i.task.tags.some((t) => String(t.id) === filter)
  // Na ordem dos grupos, para as setas andarem do jeito que aparece.
  const visible = $derived(GROUPS.flatMap((g) => (plan?.pending ?? []).filter((i) => i.group === g.id && matches(i))))
  const current = $derived(visible[Math.min(selected, visible.length - 1)] ?? null)
  const count = (pred: (i: PlanItem) => boolean) => (plan?.pending ?? []).filter(pred).length

  const blockLabel = (b: PlanBlock) => `${b.start} ${b.title.toLowerCase()}`
  const blockIndex = (start: string | null) => (plan?.blocks ?? []).findIndex((b) => b.start === start)
  const act = (i: PlanItem, action: PlanAction, start: string | null = null) => run(api.planTask(i.task.id, action, start))
  const wasAt = (i: PlanItem) => (i.wasAt === null ? null : i.wasAt === '' ? 'estava sem bloco' : `estava em ${i.wasAt}`)
  const meta = (i: PlanItem) => [i.task.project ? `› ${i.task.project}` : null, wasAt(i), taskMeta(i.task, plan!.date) || null, i.task.tags.map((t) => '#' + t.name).join(' ') || null].filter(Boolean).join(S)

  function addTask(e: SubmitEvent, b: PlanBlock) {
    e.preventDefault()
    const title = (drafts[b.start] ?? '').trim()
    if (!title) return
    drafts[b.start] = ''
    run(api.planNew(title, b.start))
  }

  async function done() {
    try { await api.planDone(); onClose() } catch (e) { error = (e as Error).message }
  }

  function onKey(e: KeyboardEvent) {
    const el = e.target as HTMLElement
    if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) { e.preventDefault(); done(); return }
    if (el.closest('input, textarea, select, [contenteditable]') || e.ctrlKey || e.metaKey || e.altKey) return
    if (document.querySelector('[role=dialog]')) return
    if (e.key === 'Escape') { onClose(); return }
    if (!current) return
    if (e.key === 'ArrowDown') { e.preventDefault(); selected = Math.min(selected + 1, visible.length - 1) }
    else if (e.key === 'ArrowUp') { e.preventDefault(); selected = Math.max(selected - 1, 0) }
    else if (/^[1-9]$/.test(e.key)) { const b = plan!.blocks[Number(e.key) - 1]; if (b) act(current, 'block', b.start) }
    else if (e.key === 'h') act(current, 'today')
    else if (e.key === 'a') act(current, 'tomorrow')
    else if (e.key === 'l' && current.group !== 'context') act(current, 'backlog')
    else if (e.key === 'Enter') onOpen(current.task)
  }
  const goalsN = $derived((plan?.blocks ?? []).reduce((n, b) => n + b.goals.length, 0))
  const plannedAtText = $derived(plan?.plannedAt ? new Date(plan.plannedAt).toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' }) : null)
</script>

<svelte:window onkeydown={onKey} />

<div class="plan">
  <div class="planhead">
    <button class="cmd" onclick={onClose}>[← hoje]  esc</button>
    <h1 class="display">planejar</h1>
    <div class="dayline">
      <span class="date">{plan ? longDate(plan.date) : ''}</span>
      <span class="console">[↑↓] escolhe{S}[1–{Math.max(1, Math.min(9, plan?.blocks.length ?? 1))}] manda p/ bloco{S}[h] hoje sem bloco{S}[a] amanhã{S}[l] p/ lista{S}[enter] abre</span>
    </div>
  </div>
  {#if error}<p class="error" role="alert">{error}</p>{/if}

  {#if plan && !plan.permission}
    <p class="muted">o celular ainda não pode ler o calendário. abra a hoje no app e toque em [permitir].</p>
  {:else if plan}
    <div class="plancols">
      <section aria-label="Para distribuir">
        <h2 class="console">para distribuir{S}{plan.pending.length}</h2>
        <div class="chips planfilter">
          <button class="chip" aria-pressed={filter === 'all'} onclick={() => (filter = 'all')}>todas {plan.pending.length}</button>
          {#if count((i) => i.group === 'yesterday')}<button class="chip" aria-pressed={filter === 'yesterday'} onclick={() => (filter = 'yesterday')}>de ontem {count((i) => i.group === 'yesterday')}</button>{/if}
          {#each contexts as c (c.id)}
            <button class="chip" aria-pressed={filter === String(c.id)} onclick={() => (filter = String(c.id))}>#{c.name} {count((i) => i.task.tags.some((t) => t.id === c.id))}</button>
          {/each}
          <button class="chip" aria-pressed={filter === 'none'} onclick={() => (filter = 'none')}>sem contexto</button>
        </div>
        {#if !visible.length}<p class="muted pad">{plan.pending.length ? 'nada neste filtro.' : 'tudo distribuído.'}</p>{/if}
        {#each GROUPS as g (g.id)}
          {@const list = visible.filter((i) => i.group === g.id)}
          {#if list.length}
            <p class="console grouplabel" class:late={g.id === 'yesterday'}>{g.label}</p>
            {#each list as i (i.task.id)}
              {@const sel = current?.task.id === i.task.id}
              {@const sug = i.suggest ? plan.blocks[blockIndex(i.suggest)] : null}
              <div class="pitem" class:sel role="group" aria-label={i.task.title}>
                <button class="ptitle" onclick={() => (selected = visible.indexOf(i))} ondblclick={() => onOpen(i.task)}>
                  <span>{i.task.title}</span>
                  <small class:late={i.task.overdue}>{meta(i)}</small>
                </button>
                <div class="pacts">
                  {#if sug}<button class="cmd accent" onclick={() => act(i, 'block', sug.start)}>[{blockIndex(sug.start) + 1} → {blockLabel(sug)}]</button>{/if}
                  {#if sel}
                    {#each plan.blocks as b, n (b.start)}
                      {#if b !== sug}<button class="cmd" onclick={() => act(i, 'block', b.start)}>[{n + 1} → {blockLabel(b)}]</button>{/if}
                    {/each}
                  {/if}
                  <button class="cmd" onclick={() => act(i, 'today')}>[h] sem bloco</button>
                  <button class="cmd" onclick={() => act(i, 'tomorrow')}>[a] amanhã</button>
                  {#if i.group !== 'context'}<button class="cmd dim" onclick={() => act(i, 'backlog')}>[l] p/ lista</button>{/if}
                </div>
              </div>
            {/each}
          {/if}
        {/each}
      </section>

      <section aria-label="Blocos de hoje">
        <h2 class="console">blocos de hoje{S}{plan.blocks.length}</h2>
        {#if !plan.blocks.length}<p class="muted pad">nenhum bloco de execução ou estudo pela frente hoje. marque os tipos em ajustes › blocos.</p>{/if}
        {#each plan.blocks as b, n (b.start)}
          <div class="pblock">
            <div class="pbhead">
              <span class="console">{n + 1}{S}{b.start}–{b.end}</span>
              <span class="pbtitle">{b.title.toLowerCase()}</span>
              <span class="console dim">{[b.tag ? '#' + b.tag.name : b.kind === 'study' ? 'estudo' : null, b.tasks.length ? `${b.tasks.length} ${b.tasks.length === 1 ? 'tarefa' : 'tarefas'}` : null].filter(Boolean).join(S)}</span>
            </div>
            {#each b.goals as g (g.id)}
              <div class="goalrow">
                <span class="console dim">meta</span>
                <span class="gname">{g.name}</span>
                <button class="cmd" aria-label={`Diminuir o alvo de ${g.name} hoje`} onclick={() => g.target > 1 && run(api.planGoal(g.id, b.start, g.target - 1))}>[−]</button>
                <span class="console gcount">{g.target}</span>
                <button class="cmd" aria-label={`Aumentar o alvo de ${g.name} hoje`} onclick={() => g.target < 99 && run(api.planGoal(g.id, b.start, g.target + 1))}>[+]</button>
              </div>
            {/each}
            {#each b.tasks as t (t.id)}
              <div class="ptask">
                <button class="title link" class:struck={t.completedAt !== null} onclick={() => onOpen(t)}>{t.title}</button>
                <button class="cmd dim" aria-label={`Tirar ${t.title} do bloco`} onclick={() => run(api.planTask(t.id, 'unplan'))}>[tirar]</button>
              </div>
            {/each}
            {#if b.kind === 'work'}
              <form class="pnew" onsubmit={(e) => addTask(e, b)}>
                <span class="console accent">&gt;</span>
                <input bind:value={drafts[b.start]} placeholder={`nova tarefa em ${b.title.toLowerCase()}…`} aria-label={`Nova tarefa em ${b.title}`} />
              </form>
            {/if}
          </div>
        {/each}
        {#if plan.loose.length}
          <h2 class="console loosehead">hoje, sem bloco{S}{plan.loose.length}</h2>
          {#each plan.loose as t (t.id)}
            <div class="ptask">
              <button class="title link" onclick={() => onOpen(t)}>{t.title}</button>
              <button class="cmd dim" aria-label={`Tirar ${t.title} do plano`} onclick={() => run(api.planTask(t.id, 'unplan'))}>[tirar]</button>
            </div>
          {/each}
        {/if}
        {#if plan.routine.length}<p class="console routine">rotina{S}{plan.routine.join(S)}</p>{/if}
      </section>
    </div>

    <div class="planbar">
      <span class="console">
        {goalsN} {goalsN === 1 ? 'meta' : 'metas'}{S}{plan.blocks.reduce((n, b) => n + b.tasks.length, 0)} em blocos{S}{plan.loose.length} sem bloco
        {#if count((i) => i.group !== 'context')}{S}<span class="late">{count((i) => i.group !== 'context')} sem lugar</span>{/if}
        {#if plannedAtText}{S}planejado às {plannedAtText}{/if}
      </span>
      <button class="primary" onclick={done}>[dia planejado]  ctrl+enter</button>
    </div>
  {/if}
</div>
