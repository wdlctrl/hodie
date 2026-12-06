<script lang="ts">
  import { api, type AgendaDay, type BlocksDay, type DayBlock, type Book, type Habit, type LinkItem, type Task, type TaskLists } from '../api'
  import { bookLine, num } from '../format'
  import BookCover from '../lib/BookCover.svelte'
  import HabitValue from '../lib/HabitValue.svelte'
  import SiteIcon from '../lib/SiteIcon.svelte'
  import TaskItem from '../lib/TaskItem.svelte'

  let { lists, agenda, blocks, onPlan, habits, reading, links, onToggle, onOpen, onOpenProject, onOpenHabit, onOpenBook, onOpenLink, onChanged }: {
    lists: TaskLists
    agenda: AgendaDay | null
    blocks: BlocksDay | null
    onPlan: () => void
    /** Hábitos de hoje, ocultos incluídos: contam no total e ficam atrás de [mostrar]. */
    habits: Habit[]
    reading: Book[]
    links: LinkItem[]
    onToggle: (id: number, done: boolean) => void
    onOpen: (t: Task) => void
    onOpenProject: (id: number) => void
    onOpenHabit: (h: Habit) => void
    onOpenBook: (b: Book) => void
    onOpenLink: (l: LinkItem) => void
    onChanged: () => void
  } = $props()

  const all = $derived([...lists.overdue, ...lists.today])
  const byBlocks = $derived(!!blocks?.permission && !!blocks.configured)
  const inBlocks = $derived(new Set(byBlocks ? blocks!.blocks.flatMap((b) => b.taskIds) : []))
  const items = $derived(all.filter((t) => !inBlocks.has(t.id)))
  const open = $derived(lists.overdue.length + lists.today.filter((t) => t.completedAt === null).length)
  const late = $derived(items.filter((t) => t.overdue).length)
  const taskById = $derived(new Map(all.map((t) => [t.id, t])))

  // ---- blocos ----
  let showPastBlocks = $state(false)
  let openBlock = $state<string | null>(null)
  let clock = $state(new Date())
  $effect(() => { const t = setInterval(() => (clock = new Date()), 30_000); return () => clearInterval(t) })
  const bid = (b: DayBlock) => `${b.eventId}@${b.start}`
  const mins = (hm: string) => { const [h, m] = hm.split(':').map(Number); return h * 60 + m }
  const nowMin = $derived(clock.getHours() * 60 + clock.getMinutes())
  const pastBlocks = $derived(blocks?.blocks.filter((b) => b.state === 'past') ?? [])
  const restBlocks = $derived(blocks?.blocks.filter((b) => b.state !== 'past') ?? [])
  const blockTasks = (b: DayBlock) => b.taskIds.map((id) => taskById.get(id)).filter((t): t is Task => !!t)
  const readingTitles = $derived(reading.map((b) => b.title.toLowerCase()))
  function blockSub(b: DayBlock): string | null {
    const ts = blockTasks(b)
    if (ts.length) return (ts.find((t) => t.completedAt === null) ?? ts[0]).title
    if (b.goals.length) return b.goals.map((g) => `${g.name} ${g.count}/${g.target}`).join('  ·  ')
    if (b.kind === 'study' && readingTitles.length) return readingTitles.join('  ·  ')
    return null
  }
  function blockRight(b: DayBlock): string | null {
    const ts = blockTasks(b)
    if (ts.length) return `${ts.filter((t) => t.completedAt !== null).length}/${ts.length}`
    if (b.goals.length) return b.goals.every((g) => g.count >= g.target) ? '✓' : `${b.goals.length} ${b.goals.length === 1 ? 'meta' : 'metas'}`
    if (b.kind === 'plan') return '[planejar]'
    return null
  }
  async function bump(b: DayBlock, goalId: number, delta: number) {
    try { await api.bumpGoal(goalId, b.start, delta); error = null; onChanged() } catch (e) { error = (e as Error).message }
  }

  // Projetos ativos, cada um com o próximo passo (o primeiro aberto).
  const activeProjects = $derived(lists.projects.filter((p) => p.completedAt === null && !p.later)
    .map((p) => ({ p, next: p.subtasks.find((s) => s.completedAt === null) ?? null, done: p.subtasks.filter((s) => s.completedAt !== null).length })))

  let showHidden = $state(false)
  const hiddenCount = $derived(habits.filter((h) => h.hidden).length)
  const shownHabits = $derived(showHidden ? habits : habits.filter((h) => !h.hidden))
  const doneHabits = $derived(habits.filter((h) => h.doneToday).length)

  let valueOf = $state<Habit | null>(null)
  let error = $state<string | null>(null)

  async function tapHabit(h: Habit) {
    if (h.kind === 'numeric') { valueOf = h; return }
    try {
      await (h.doneToday ? api.clearHabit(h.id, lists.date) : api.markHabit(h.id, lists.date, 'done'))
      error = null
      onChanged()
    } catch (e) { error = (e as Error).message }
  }
  const todayMark = (h: Habit) => h.days[h.days.length - 1]

  let showPast = $state(false)
  const past = $derived(agenda?.events.filter((e) => e.state === 'past') ?? [])
  const upcoming = $derived(agenda?.events.filter((e) => e.state !== 'past') ?? [])
  const nowEvent = $derived(agenda?.events.find((e) => e.state === 'now'))
  const dur = (m: number) => (m < 60 ? `${m} min` : m % 60 === 0 ? `${m / 60}h` : `${Math.floor(m / 60)}h${String(m % 60).padStart(2, '0')}`)
</script>

<p class="console summary">
  {open} {open === 1 ? 'tarefa' : 'tarefas'}{#if habits.length}  ·  {doneHabits}/{habits.length} hábitos{/if}{#if reading.length}  ·  lendo {reading.length}{/if}
</p>

{#snippet eventRow(e: import('../api').AgendaEvent)}
  <div class="evrow {e.state}">
    <span class="evtime">{e.start}</span>
    <span class="evbar" style:background={e.state === 'now' ? 'var(--accent)' : e.color}></span>
    <span class="evbody">
      <span class="evtitle">{e.title}</span>
      <span class="evmeta">{[e.state === 'now' ? 'agora' : e.state === 'next' ? 'próximo' : null, `até ${e.end}`, e.minutes ? dur(e.minutes) : null, e.location].filter(Boolean).join(' · ')}</span>
    </span>
  </div>
{/snippet}

{#snippet blockBody(b: DayBlock)}
  {#each b.goals as g (g.id)}
    <div class="goalrow" class:hit={g.count >= g.target}>
      {#if g.target <= 10}<span class="pips" aria-hidden="true">{#each Array(g.target) as _, i}<span class:on={i < g.count}></span>{/each}</span>{/if}
      <span class="gname">{g.name}</span>
      <span class="console gcount">{g.count}/{g.target}</span>
      <button class="cmd dim" aria-label={`Tirar um de ${g.name}`} onclick={() => bump(b, g.id, -1)}>[−]</button>
      <button class="cmd accent" aria-label={`Somar um em ${g.name}`} onclick={() => bump(b, g.id, 1)}>[+1]</button>
    </div>
  {/each}
  {#each blockTasks(b) as t (t.id)}
    <TaskItem task={t} today={lists.date} showTags={false} {onToggle} {onOpen} />
  {/each}
  {#if b.steps.length}
    <p class="console pad">próximos passos</p>
    {#each b.steps as t (t.id)}<TaskItem task={t} today={lists.date} showTags={false} {onToggle} {onOpen} />{/each}
  {/if}
  {#if b.kind === 'study'}
    <p class="muted small pad">{readingTitles.length ? readingTitles.join('  ·  ') : 'nenhum livro em lendo.'}</p>
  {:else if b.kind === 'work' && !b.goals.length && !b.taskIds.length}
    <p class="muted small pad">{b.tag ? `nenhuma tarefa de #${b.tag.name} para hoje.` : 'sem metas nem contexto. ajuste em ajustes › blocos.'}</p>
  {/if}
{/snippet}

{#snippet blockLine(b: DayBlock)}
  {@const sub = blockSub(b)}
  {@const right = blockRight(b)}
  {@const canOpen = b.kind !== 'routine' && (b.goals.length > 0 || b.taskIds.length > 0 || b.steps.length > 0)}
  {@const isOpen = openBlock === bid(b)}
  <div class="blk {b.kind} {b.state}">
    <button class="blkhead" disabled={!canOpen && b.kind !== 'plan'} aria-expanded={canOpen ? isOpen : undefined}
      onclick={() => (b.kind === 'plan' ? onPlan() : (openBlock = isOpen ? null : bid(b)))}>
      <span class="evtime">{b.start}</span>
      <span class="blkdot"></span>
      <span class="blkmain">
        <span class="blktitle">{b.title.toLowerCase()}</span>
        {#if sub && !isOpen}<span class="console blksub">{sub}</span>{/if}
      </span>
      {#if right}<span class="console blkright">{right}</span>{/if}
    </button>
    {#if isOpen}<div class="blkbody">{@render blockBody(b)}</div>{/if}
  </div>
{/snippet}

<div class="cards today" class:three={byBlocks || !!agenda} class:byblocks={byBlocks}>
  {#if byBlocks && blocks}
    <section class="card list blocks">
      <h2 class="split"><span>dia  ·  {blocks.blocks.length} {blocks.blocks.length === 1 ? 'bloco' : 'blocos'}</span>
        {#if pastBlocks.length}<button class="cmd" onclick={() => (showPastBlocks = !showPastBlocks)}>{showPastBlocks ? '[esconder passados]' : pastBlocks.length === 1 ? '[1 já passou]' : `[${pastBlocks.length} já passaram]`}</button>{/if}</h2>
      <div class="planline">
        <span class="console">{blocks.plannedAt ? `planejado às ${new Date(blocks.plannedAt).toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' })}` : 'dia ainda não planejado'}</span>
        <button class="cmd accent" onclick={onPlan}>{blocks.plannedAt ? '[replanejar]' : '[planejar o dia]'}  p</button>
      </div>
      {#if error}<p class="error small" role="alert">{error}</p>{/if}
      {#each blocks.allDay as e (e.id)}
        <div class="allday"><span class="console">dia inteiro</span><span class="evdot" style:background={e.color}></span><span class="evtitle">{e.title}</span></div>
      {/each}
      {#if !blocks.blocks.length}<p class="muted pad">nada na agenda hoje.</p>{/if}
      {#if showPastBlocks}{#each pastBlocks as b (bid(b))}{@render blockLine(b)}{/each}{/if}
      {#each restBlocks as b (bid(b))}
        {#if b.state === 'now' && b.kind !== 'routine'}
          {@const s = mins(b.start)}
          {@const e = mins(b.end)}
          <div class="nowcard">
            <div class="nowbar"><span style:width={`${Math.max(0, Math.min(100, ((nowMin - s) / Math.max(1, e - s)) * 100))}%`}></span></div>
            <div class="nowhead console"><span class="accent">agora</span><span>{b.start}–{b.end}  ·  falta {dur(Math.max(0, e - nowMin))}</span></div>
            <div class="nowtitle">{b.title.toLowerCase()}</div>
            {@render blockBody(b)}
          </div>
        {:else}
          {@render blockLine(b)}
        {/if}
      {/each}
    </section>
  {:else if agenda}
    <section class="card list agenda">
      <h2>agenda{#if agenda.events.length}  ·  {agenda.events.length} {agenda.events.length === 1 ? 'evento' : 'eventos'}{/if}{#if nowEvent}  ·  agora: {nowEvent.title}{/if}</h2>
      {#if !agenda.permission}
        <p class="muted pad">o celular ainda não pode ler o calendário. abra a hoje no app e toque em [permitir].</p>
      {:else}
        {#each agenda.allDay as e (e.id)}
          <div class="allday"><span class="console">dia inteiro</span><span class="evdot" style:background={e.color}></span><span class="evtitle">{e.title}</span></div>
        {/each}
        {#if !agenda.events.length}
          <p class="muted pad">{agenda.allDay.length ? 'nenhum evento com hora.' : 'nada na agenda hoje.'}</p>
        {/if}
        {#if past.length}
          {#if showPast}{#each past as e (e.id + e.start!)}{@render eventRow(e)}{/each}{/if}
          <p class="console hidden-line">{past.length === 1 ? '1 já passou' : `${past.length} já passaram`}
            <button class="cmd" onclick={() => (showPast = !showPast)}>{showPast ? '[esconder]' : '[mostrar]'}</button></p>
        {/if}
        {#each upcoming as e (e.id + e.start!)}{@render eventRow(e)}{/each}
      {/if}
    </section>
  {/if}
  <section class="card list">
    <h2 class:late={late > 0}>{byBlocks ? `sem bloco  ·  ${items.length}` : 'tarefas'}{#if late}  ·  {late} {late === 1 ? 'atrasada' : 'atrasadas'}{/if}</h2>
    {#each items as t (t.id)}
      <TaskItem task={t} today={lists.date} showTags={false} {onToggle} {onOpen} />
    {:else}
      <p class="muted pad">{byBlocks ? 'tudo de hoje está em algum bloco.' : 'nada para hoje.'}</p>
    {/each}
  </section>

  <div class="stack">
    {#if habits.length}
      <section class="card list habits-today">
        <h2>hábitos  ·  hoje  ·  {doneHabits}/{habits.length}</h2>
        {#if error}<p class="error small" role="alert">{error}</p>{/if}
        {#each shownHabits as h (h.id)}
          <div class="hrow">
            <button class="hname" onclick={() => onOpenHabit(h)} title="abrir detalhes">{h.name}</button>
            {#if h.kind === 'numeric'}
              <button class="hval console" class:hit={h.doneToday} onclick={() => tapHabit(h)}
                aria-label={`${h.name}: ${h.todayMeta}. Anotar quantidade.`}>{num(h.todayValue ?? 0)}/{num(h.targetValue ?? 0)}</button>
            {:else}
              {#if h.freqDen > 1 && !h.doneToday}<span class="console hfreq">{h.todayMeta}</span>{/if}
              <button class="hbox" class:on={h.doneToday} role="checkbox" aria-checked={h.doneToday}
                aria-label={`${h.name}: ${h.todayMeta}`} onclick={() => tapHabit(h)}><span></span></button>
            {/if}
          </div>
        {/each}
        {#if hiddenCount}
          <p class="console hidden-line">{hiddenCount === 1 ? '1 hábito oculto' : `${hiddenCount} hábitos ocultos`}
            <button class="cmd" onclick={() => (showHidden = !showHidden)}>{showHidden ? '[esconder]' : '[mostrar]'}</button></p>
        {/if}
      </section>
    {/if}

    {#if activeProjects.length}
      <section class="card list projects-today">
        <h2>projetos  ·  {activeProjects.length} {activeProjects.length === 1 ? 'ativo' : 'ativos'}</h2>
        {#each activeProjects as { p, next, done } (p.id)}
          <div class="prow">
            <div class="prowhead">
              <button class="hname" onclick={() => onOpenProject(p.id)} title="abrir o projeto">{p.title}</button>
              <span class="console">{[p.client, p.kind === 'area' ? null : `${done}/${p.subtasks.length}`].filter(Boolean).join('  ·  ')}</span>
            </div>
            {#if next}
              <div class="pnext">
                <button class="check sm" aria-label={`Concluir ${next.title}`} onclick={() => onToggle(next.id, true)}><span></span></button>
                <button class="link pnexttitle" onclick={() => onOpen(next)}>{next.title}</button>
                {#if next.dueDate}<span class="console" class:late={next.overdue}>{next.dueDate === lists.date ? 'hoje' : next.dueDate.slice(8, 10) + '/' + next.dueDate.slice(5, 7)}</span>{/if}
              </div>
            {:else}
              <button class="cmd pnextempty" onclick={() => onOpenProject(p.id)}>sem próximo passo  [definir]</button>
            {/if}
          </div>
        {/each}
      </section>
    {/if}

    {#if reading.length}
      <section class="card list books">
        <h2>lendo</h2>
        {#each reading as b (b.id)}
          <button class="book compact" onclick={() => onOpenBook(b)}>
            <BookCover book={b} width={28} />
            <span class="bk">
              <span class="title">{b.title}</span>
              <span class="muted small">{[b.author, bookLine(b, lists.date) || null].filter(Boolean).join(' · ')}</span>
            </span>
          </button>
        {/each}
      </section>
    {/if}

    {#if links.length}
      <section class="card list links">
        <h2>links salvos esta semana</h2>
        {#each links.slice(0, 8) as l (l.id)}
          <div class="linkrow compact">
            <SiteIcon domain={l.domain} />
            <span class="lk">
              <a class="title" href={l.url} target="_blank" rel="noopener noreferrer">{l.title ?? l.domain}</a>
              <span class="muted small">{[l.domain, ...l.tags.map((t) => '#' + t.name)].join(' · ')}</span>
            </span>
            <button class="ghost small" onclick={() => onOpenLink(l)}>detalhes</button>
          </div>
        {/each}
      </section>
    {/if}
  </div>
</div>

{#if valueOf}
  <HabitValue habit={valueOf} mark={todayMark(valueOf)} onClose={() => (valueOf = null)} {onChanged} />
{/if}
