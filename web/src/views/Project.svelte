<script lang="ts">
  import { api, faviconUrl, type Book, type LinkItem, type Material, type Task } from '../api'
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
  /** O campo de cima cria etapa em vez de passo. */
  let stageMode = $state(false)
  /** Etapa que recebe os passos novos; null = fim do projeto. */
  let target = $state<number | null>(null)
  let arranging = $state(false)
  let renaming = $state<number | null>(null)
  let renameText = $state('')

  let material = $state<Material>({ links: [], books: [] })
  let picking = $state(false)
  let q = $state('')
  let allLinks = $state<LinkItem[]>([])
  let allBooks = $state<Book[]>([])

  const open = $derived(project.subtasks.filter((s) => s.completedAt === null))
  const done = $derived(project.subtasks.filter((s) => s.completedAt !== null))
  const isArea = $derived(project.kind === 'area')
  const pct = $derived(project.subtasks.length ? Math.round((done.length / project.subtasks.length) * 100) : 0)
  const closed = $derived(project.completedAt !== null)
  const targetStage = $derived(project.stages.find((s) => s.id === target) ?? null)
  const nextId = $derived(open[0]?.id ?? null)
  const meta = $derived([
    isArea ? 'área' : 'projeto',
    isArea ? `${open.length} ${open.length === 1 ? 'aberta' : 'abertas'}` : `${done.length}/${project.subtasks.length}`,
    project.stages.length ? `${project.stages.length} ${project.stages.length === 1 ? 'etapa' : 'etapas'}` : null,
    project.dueDate && !isArea ? `prazo ${shortDate(project.dueDate, today)}` : null,
    project.later ? 'para depois' : null,
    closed ? 'concluído' : null,
  ].filter(Boolean).join(S))
  /** A ordem do projeto: os passos antes da primeira etapa, depois cada etapa com os dela. */
  const rows = $derived([
    ...open.filter((s) => s.stageId === null),
    ...project.stages.flatMap((st) => [st, ...open.filter((s) => s.stageId === st.id)]),
  ])
  const stageCount = (st: Task) => {
    const mine = project.subtasks.filter((s) => s.stageId === st.id)
    return { done: mine.filter((s) => s.completedAt !== null).length, total: mine.length }
  }

  $effect(() => { api.material(project.id).then((m) => (material = m)).catch(() => {}) })

  async function run(p: Promise<unknown>) {
    try { await p; error = null; onChanged() } catch (e) { error = (e as Error).message }
  }
  function add(e: SubmitEvent) {
    e.preventDefault()
    const title = draft.trim()
    if (!title) return
    draft = ''
    if (stageMode) { stageMode = false; run(api.createTask({ title, parentId: project.id, kind: 'stage' })) }
    else run(api.createTask({ title, parentId: project.id, stageId: target }))
  }
  const move = (id: number, delta: number) => run(api.moveTask(id, delta))
  /** alt+↑/↓ com o foco num passo ou etapa muda a ordem. */
  function moveKey(e: KeyboardEvent, id: number) {
    if (!e.altKey || (e.key !== 'ArrowUp' && e.key !== 'ArrowDown')) return
    e.preventDefault()
    move(id, e.key === 'ArrowUp' ? -1 : 1)
  }
  function rename(e: SubmitEvent, st: Task) {
    e.preventDefault()
    const title = renameText.trim()
    renaming = null
    if (title && title !== st.title) run(api.updateTask(st.id, { title }))
  }
  function removeStage(st: Task) {
    if (!confirm(`Tirar a etapa "${st.title}"? Os passos dela continuam no projeto, junto da etapa de cima.`)) return
    if (target === st.id) target = null
    run(api.deleteTask(st.id))
  }

  // ---- Material ----
  const isUrl = (s: string) => /^https?:\/\//.test(s) || /^[\w-]+(\.[\w-]+)+(\/.*)?$/.test(s)
  const fold = (s: string) => s.normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase()
  const query = $derived(fold(q.trim()))
  const pickLinks = $derived(
    allLinks.filter((l) => !material.links.some((m) => m.id === l.id) && (!query || fold(`${l.title ?? ''} ${l.url}`).includes(query))).slice(0, 8),
  )
  const pickBooks = $derived(
    allBooks.filter((b) => !material.books.some((m) => m.id === b.id) && (!query || fold(`${b.title} ${b.author ?? ''}`).includes(query))).slice(0, 8),
  )
  async function startPick() {
    picking = true
    q = ''
    const [lb, bs] = await Promise.all([api.links(), api.books()]).catch(() => [null, null] as const)
    if (lb) allLinks = [...lb.unread, ...lb.archived]
    if (bs) allBooks = [...bs.reading, ...bs.queue, ...bs.finished]
  }
  async function mat(p: Promise<Material>) {
    try { material = await p; error = null } catch (e) { error = (e as Error).message }
  }
  function pickSubmit(e: SubmitEvent) {
    e.preventDefault()
    const v = q.trim()
    if (isUrl(v)) { picking = false; mat(api.linkMaterial(project.id, { url: v })) }
    else if (pickBooks.length + pickLinks.length === 1) {
      picking = false
      if (pickBooks.length) mat(api.bookMaterial(project.id, pickBooks[0].id))
      else mat(api.linkMaterial(project.id, { linkId: pickLinks[0].id }))
    }
  }
  const BOOK_STATUS: Record<string, string> = { reading: 'lendo', queue: 'próximo', finished: 'lido', abandoned: 'abandonado' }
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
          <input bind:value={draft}
            placeholder={stageMode ? 'nova etapa' : `novo passo em ${(targetStage?.title ?? project.title).toLowerCase()}`}
            aria-label={stageMode ? 'Nova etapa' : `Novo passo em ${targetStage?.title ?? project.title}`}
            onkeydown={(e) => { if (e.key === 'Escape' && stageMode) stageMode = false }} />
        </form>
        <div class="pacts">
          {#if stageMode}<button class="cmd" onclick={() => (stageMode = false)}>[cancelar etapa]</button>
          {:else}<button class="cmd" onclick={() => { stageMode = true; target = null }}>[+ etapa]</button>{/if}
          {#if targetStage && !stageMode}<button class="cmd" onclick={() => (target = null)}>[no fim do projeto]</button>{/if}
          {#if open.length + project.stages.length > 1}
            <button class="cmd" class:accent={arranging} aria-pressed={arranging} onclick={() => (arranging = !arranging)}
              title="Também dá com alt+↑/↓ num passo">{arranging ? '[pronto]' : '[organizar]'}</button>
          {/if}
        </div>
      {/if}
      <h3 class="console phead2">a fazer{S}{open.length}</h3>
      {#each rows as r (r.id)}
        {#if r.kind === 'stage'}
          {@const c = stageCount(r)}
          <!-- svelte-ignore a11y_no_static_element_interactions -->
          <div class="pstage" class:chosen={target === r.id} onkeydown={(e) => moveKey(e, r.id)}>
            {#if renaming === r.id}
              <form class="grow" onsubmit={(e) => rename(e, r)}>
                <!-- svelte-ignore a11y_autofocus -->
                <input class="pstage-in" bind:value={renameText} aria-label="Nome da etapa" autofocus
                  onkeydown={(e) => { if (e.key === 'Escape') renaming = null }} onblur={() => (renaming = null)} />
              </form>
            {:else}
              <button class="pstage-name grow" disabled={arranging}
                title={target === r.id ? 'Parar de pôr passos aqui' : 'Pôr os passos novos nesta etapa'}
                onclick={() => { target = target === r.id ? null : r.id; stageMode = false }}>
                {c.total && c.done === c.total ? '✓ ' : ''}{r.title}</button>
            {/if}
            {#if arranging}
              <button class="cmd" onclick={() => { renaming = r.id; renameText = r.title }}>[renomear]</button>
              <button class="cmd dim" onclick={() => removeStage(r)}>[tirar]</button>
              <button class="cmd" aria-label={`Subir ${r.title}`} onclick={() => move(r.id, -1)}>[↑]</button>
              <button class="cmd" aria-label={`Descer ${r.title}`} onclick={() => move(r.id, 1)}>[↓]</button>
            {:else}
              <span class="console" class:accent={target === r.id}>{target === r.id ? 'passos novos aqui' : `${c.done}/${c.total}`}</span>
            {/if}
          </div>
        {:else}
          <!-- svelte-ignore a11y_no_static_element_interactions -->
          <div class="pstep" class:next={r.id === nextId && !project.later} onkeydown={(e) => moveKey(e, r.id)}>
            <TaskItem task={r} {today} showTags={false} showProject={false} {onToggle} {onOpen} />
            {#if arranging}
              <button class="cmd" aria-label={`Subir ${r.title}`} onclick={() => move(r.id, -1)}>[↑]</button>
              <button class="cmd" aria-label={`Descer ${r.title}`} onclick={() => move(r.id, 1)}>[↓]</button>
            {:else if r.id === nextId && !project.later}<span class="console accent">próximo</span>{/if}
          </div>
        {/if}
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
      <h3 class="console phead2 split"><span>material{S}{material.links.length + material.books.length}</span>
        <button class="cmd" onclick={() => (picking ? (picking = false) : startPick())}>{picking ? '[fechar]' : '[+ ligar]'}</button></h3>
      {#if picking}
        <form class="pick" onsubmit={pickSubmit}>
          <!-- svelte-ignore a11y_autofocus -->
          <input bind:value={q} placeholder="buscar ou colar um endereço" aria-label="Buscar links e livros, ou colar um endereço" autofocus
            onkeydown={(e) => { if (e.key === 'Escape') picking = false }} />
          {#if isUrl(q.trim())}<p class="muted small">enter salva e liga {q.trim()}</p>{/if}
          {#each pickBooks as b (b.id)}
            <button type="button" class="pickrow" onclick={() => { picking = false; mat(api.bookMaterial(project.id, b.id)) }}>
              <span class="console">livro</span><span class="grow">{b.title}</span></button>
          {/each}
          {#each pickLinks as l (l.id)}
            <button type="button" class="pickrow" onclick={() => { picking = false; mat(api.linkMaterial(project.id, { linkId: l.id })) }}>
              <img src={faviconUrl(l.domain)} alt="" width="14" height="14" /><span class="grow">{l.title ?? l.url}</span></button>
          {/each}
          {#if !isUrl(q.trim()) && !pickBooks.length && !pickLinks.length}<p class="muted small">nada encontrado.</p>{/if}
        </form>
      {/if}
      {#each material.books as b (b.id)}
        <div class="mrow">
          <span class="console">livro</span>
          <span class="grow"><span class="mtitle">{b.title}</span><span class="console">{[b.author, BOOK_STATUS[b.status]].filter(Boolean).join(S)}</span></span>
          <button class="cmd dim" aria-label={`Desligar ${b.title}`} onclick={() => mat(api.unbookMaterial(project.id, b.id))}>[×]</button>
        </div>
      {/each}
      {#each material.links as l (l.id)}
        <div class="mrow">
          <img src={faviconUrl(l.domain)} alt="" width="14" height="14" />
          <a class="grow" href={l.url} target="_blank" rel="noopener noreferrer"><span class="mtitle">{l.title ?? l.url}</span><span class="console">{l.domain}</span></a>
          <button class="cmd dim" aria-label={`Desligar ${l.title ?? l.url}`} onclick={() => mat(api.unlinkMaterial(project.id, l.id))}>[×]</button>
        </div>
      {/each}
      {#if !picking && !material.links.length && !material.books.length}
        <p class="muted small">nada ligado. ligue links e livros de consulta.</p>
      {/if}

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
