<script lang="ts">
  import { api, type Task } from '../api'
  import { shortDate } from '../format'
  import TaskItem from '../lib/TaskItem.svelte'

  let { project, today, context, onToggle, onOpen, onChanged }: {
    project: Task
    today: string
    /** Nome do contexto (a tag que agrupa na lateral). */
    context: string | null
    onToggle: (id: number, done: boolean) => void
    onOpen: (t: Task) => void
    onChanged: () => void
  } = $props()

  const S = '  ·  '
  let draft = $state('')
  let showDone = $state(false)
  let error = $state<string | null>(null)

  const open = $derived(project.subtasks.filter((s) => s.completedAt === null))
  const done = $derived(project.subtasks.filter((s) => s.completedAt !== null))
  const isArea = $derived(project.kind === 'area')
  const pct = $derived(project.subtasks.length ? Math.round((done.length / project.subtasks.length) * 100) : 0)
  const closed = $derived(project.completedAt !== null)
  const meta = $derived([
    isArea ? 'área' : 'projeto',
    isArea ? `${open.length} ${open.length === 1 ? 'aberta' : 'abertas'}` : `${done.length}/${project.subtasks.length}`,
    project.dueDate && !isArea ? `prazo ${shortDate(project.dueDate, today)}` : null,
    project.later ? 'para depois' : null,
    closed ? 'concluído' : null,
  ].filter(Boolean).join(S))

  async function run(p: Promise<unknown>) {
    try { await p; error = null; onChanged() } catch (e) { error = (e as Error).message }
  }
  function add(e: SubmitEvent) {
    e.preventDefault()
    const title = draft.trim()
    if (!title) return
    draft = ''
    run(api.createTask({ title, parentId: project.id }))
  }
</script>

<section class="project" aria-label={project.title}>
  <p class="console">{[context ?? 'sem contexto', project.client].filter(Boolean).join('  ›  ')}</p>
  <div class="phead">
    <h2 class="ptitle-lg" class:struck={closed}>{project.title}</h2>
    <span class="console" class:accent={!project.later && !closed}>{meta}</span>
  </div>
  {#if !isArea}<div class="pbar" aria-hidden="true"><span style:width={`${pct}%`}></span></div>{/if}
  {#if error}<p class="error" role="alert">{error}</p>{/if}

  <div class="pgrid">
    <div>
      {#if !closed}
        <form class="capture pnew-lg" onsubmit={add}>
          <span class="console accent">&gt;</span>
          <input bind:value={draft} placeholder={`novo passo em ${project.title.toLowerCase()}`} aria-label={`Novo passo em ${project.title}`} />
        </form>
      {/if}
      <h3 class="console phead2">a fazer{S}{open.length}</h3>
      {#each open as s, i (s.id)}
        <div class="pstep" class:next={i === 0 && !project.later}>
          <TaskItem task={s} {today} showTags={false} showProject={false} {onToggle} {onOpen} />
          {#if i === 0 && !project.later}<span class="console accent">próximo</span>{/if}
        </div>
      {:else}
        <p class="muted pad">{project.subtasks.length ? 'todos os passos feitos.' : 'nenhum passo ainda. o primeiro vira o próximo passo.'}</p>
      {/each}
      {#if done.length}
        <h3 class="console phead2 split"><span>feitas{S}{done.length}</span>
          <button class="cmd" onclick={() => (showDone = !showDone)}>{showDone ? '[esconder]' : '[mostrar]'}</button></h3>
        {#if showDone}{#each done as s (s.id)}<TaskItem task={s} {today} done showTags={false} showProject={false} {onToggle} {onOpen} />{/each}{/if}
      {/if}
    </div>

    <aside class="pside">
      <h3 class="console phead2 split"><span>nota</span><button class="cmd" onclick={() => onOpen(project)}>[editar]</button></h3>
      <p class="pnote">{project.notes ?? 'sem nota.'}</p>
      {#if project.tags.length}<p class="console">{project.tags.map((t) => '#' + t.name).join(' ')}</p>{/if}
      <div class="pacts-col">
        {#if !closed}
          <button class="cmd" onclick={() => run(api.setLater(project.id, !project.later))}>{project.later ? '[voltar para ativos]' : '[deixar para depois]'}</button>
        {/if}
        <button class="cmd" class:accent={!closed && !open.length} onclick={() => onToggle(project.id, !closed)}>
          {closed ? '[reabrir]' : isArea ? '[encerrar área]' : '[concluir projeto]'}</button>
      </div>
    </aside>
  </div>
</section>
