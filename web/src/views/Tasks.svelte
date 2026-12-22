<script lang="ts">
  import { api, type Task, type TaskLists } from '../api'
  import { doneGroup, groupBy, upcomingGroup } from '../format'
  import TaskItem from '../lib/TaskItem.svelte'
  import Project from './Project.svelte'
  import ShoppingList from './ShoppingList.svelte'

  let { lists, project = $bindable(null), onToggle, onOpen, onNew, onNewProject, onChanged }: {
    lists: TaskLists
    /** Projeto aberto; null = todas as tarefas. */
    project: number | null
    onToggle: (id: number, done: boolean) => void
    onOpen: (t: Task) => void
    onNew: () => void
    onNewProject: () => void
    onChanged: () => void
  } = $props()

  let tag = $state<string | null>(null)
  /** Lista aberta; só vale sem projeto aberto. */
  let listId = $state<number | null>(null)
  let naming = $state(false)
  let listName = $state('')
  let error = $state<string | null>(null)
  let showDone = $state(false)
  let showClosed = $state(false)

  const all = $derived([...lists.overdue, ...lists.today, ...lists.upcoming, ...lists.backlog, ...lists.done])
  const tagNames = $derived([...new Set(all.flatMap((t) => t.tags.map((x) => x.name)))].sort((a, b) => a.localeCompare(b)))
  const f = (ts: Task[]) => (tag ? ts.filter((t) => t.tags.some((x) => x.name === tag)) : ts)

  const columns = $derived([
    {
      title: 'Hoje',
      groups: [['Atrasadas', f(lists.overdue)], ['Hoje', f(lists.today)]].filter(([, ts]) => ts.length) as [string, Task[]][],
    },
    { title: 'Próximos', groups: groupBy(f(lists.upcoming), (t) => upcomingGroup(t.dueDate!, lists.date)) },
    { title: 'Backlog', groups: f(lists.backlog).length ? [['Sem data', f(lists.backlog)]] as [string, Task[]][] : [] },
  ])
  const doneGroups = $derived(groupBy(f(lists.done), (t) => doneGroup(t.completedAt!, lists.date)))
  const openCount = $derived(lists.overdue.length + lists.today.filter((t) => t.completedAt === null).length + lists.upcoming.length + lists.backlog.length)

  // Lateral: contexto (a primeira tag do projeto) › cliente › projeto.
  const contextOf = (p: Task) => p.tags[0]?.name ?? null
  const openProjects = $derived(lists.projects.filter((p) => p.completedAt === null))
  const closedProjects = $derived(lists.projects.filter((p) => p.completedAt !== null))
  const tree = $derived(
    groupBy(openProjects, (p) => contextOf(p) ?? '')
      .sort(([a], [b]) => (a === '' ? 1 : b === '' ? -1 : a.localeCompare(b)))
      .map(([ctx, ps]) => [ctx, groupBy(ps, (p) => p.client ?? '').sort(([a], [b]) => (a === '' ? -1 : b === '' ? 1 : a.localeCompare(b)))] as const),
  )
  const current = $derived(project === null ? null : lists.projects.find((p) => p.id === project) ?? null)
  const count = (p: Task) => {
    const done = p.subtasks.filter((s) => s.completedAt !== null).length
    return p.kind === 'area' ? String(p.subtasks.length - done) : `${done}/${p.subtasks.length}`
  }
  // Projeto apagado ou que sumiu: volta para todas.
  $effect(() => { if (project !== null && !current) project = null })
  // Um de cada vez: abrir um projeto (daqui ou da Hoje) fecha a lista.
  $effect(() => { if (project !== null) listId = null })
  const list = $derived(project === null ? lists.lists.find((l) => l.id === listId) ?? null : null)
  const toBuy = (l: Task) => l.subtasks.filter((s) => s.completedAt === null).length
  const openList = (id: number | null) => { project = null; listId = id }

  async function createList(e: SubmitEvent) {
    e.preventDefault()
    const title = listName.trim()
    if (!title) return
    try {
      const l = await api.createTask({ title, kind: 'list' })
      naming = false; listName = ''; error = null
      openList(l.id)
      onChanged()
    } catch (err) { error = (err as Error).message }
  }
</script>

<div class="tasksgrid">
  <aside class="tside" aria-label="Contextos, projetos e listas">
    <button class="tnav" aria-current={project === null && !list ? 'page' : undefined} onclick={() => openList(null)}>
      <span class="grow">todas as tarefas</span><span class="console">{openCount}</span></button>
    <div class="tsep"></div>
    {#if !lists.projects.length}<p class="muted small pad">nenhum projeto ainda. um projeto junta os passos de uma entrega; o contexto vem da tag (ex.: #gng).</p>{/if}
    {#each tree as [ctx, clients] (ctx)}
      <p class="console tctx">{ctx || 'sem contexto'}</p>
      {#each clients as [client, ps] (client)}
        {#if client}<p class="tclient">{client}</p>{/if}
        {#each ps as p (p.id)}
          <button class="tnav proj" class:deep={!!client} class:later={p.later} aria-current={project === p.id ? 'page' : undefined} onclick={() => (project = p.id)}>
            <span class="grow">{p.title}</span><span class="console">{p.later ? 'depois' : count(p)}</span></button>
        {/each}
      {/each}
    {/each}
    {#if closedProjects.length}
      <button class="cmd tclosed" onclick={() => (showClosed = !showClosed)}>{showClosed ? '[esconder concluídos]' : `[${closedProjects.length} ${closedProjects.length === 1 ? 'concluído' : 'concluídos'}]`}</button>
      {#if showClosed}
        {#each closedProjects as p (p.id)}
          <button class="tnav proj later" aria-current={project === p.id ? 'page' : undefined} onclick={() => (project = p.id)}>
            <span class="grow struck">{p.title}</span><span class="console">{count(p)}</span></button>
        {/each}
      {/if}
    {/if}
    <button class="cmd accent tnew" onclick={onNewProject}>[+ projeto]</button>
    <div class="tsep"></div>
    <p class="console tctx">listas</p>
    {#each lists.lists as l (l.id)}
      <button class="tnav proj" class:later={!toBuy(l)} aria-current={list?.id === l.id ? 'page' : undefined} onclick={() => openList(l.id)}>
        <span class="grow">{l.title}</span><span class="console">{toBuy(l)}</span></button>
    {:else}<p class="muted small pad">nenhuma lista ainda. na inbox, "c: leite, pão" cria a mercado.</p>{/each}
    {#if naming}
      <form class="lnew" onsubmit={createList}>
        <!-- svelte-ignore a11y_autofocus -->
        <input bind:value={listName} placeholder="nome da lista" aria-label="Nome da lista" autofocus
          onkeydown={(e) => { if (e.key === 'Escape') naming = false }} />
      </form>
      {#if error}<p class="error small pad" role="alert">{error}</p>{/if}
    {:else}<button class="cmd accent tnew" onclick={() => (naming = true)}>[+ lista]</button>{/if}
  </aside>

  <div class="tmain">
    {#if current}
      {#key current.id}<Project project={current} today={lists.date} context={contextOf(current)} {onToggle} {onOpen} {onChanged} />{/key}
    {:else if list}
      {#key list.id}<ShoppingList {list} {onToggle} {onChanged} />{/key}
    {:else}
      <div class="toolbar">
        <div class="chips" role="group" aria-label="Filtrar por tag">
          {#each tagNames as name (name)}
            <button class="chip" aria-pressed={tag === name} onclick={() => (tag = tag === name ? null : name)}>#{name}</button>
          {/each}
        </div>
        <button class="primary" onclick={onNew}>Nova tarefa <kbd>n</kbd></button>
      </div>

      <div class="columns">
        {#each columns as col (col.title)}
          <section class="column">
            <h2>{col.title}</h2>
            {#each col.groups as [title, ts] (title)}
              <h3 class:late={title === 'Atrasadas'}>{title}</h3>
              <div class="card list">
                {#each ts as t (t.id)}<TaskItem task={t} today={lists.date} {onToggle} {onOpen} />{/each}
              </div>
            {:else}
              <p class="muted">{tag ? 'Nada com essa tag.' : 'Vazio.'}</p>
            {/each}
          </section>
        {/each}
      </div>

      <section class="done">
        <button class="ghost" aria-expanded={showDone} onclick={() => (showDone = !showDone)}>
          Concluídas · {f(lists.done).length} {showDone ? '▴' : '▾'}
        </button>
        {#if showDone}
          <div class="columns">
            {#each doneGroups as [title, ts] (title)}
              <section class="column">
                <h3>{title}</h3>
                <div class="card list">
                  {#each ts as t (t.id)}<TaskItem task={t} today={lists.date} done {onToggle} {onOpen} />{/each}
                </div>
              </section>
            {/each}
          </div>
        {/if}
      </section>
    {/if}
  </div>
</div>
