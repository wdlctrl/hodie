<script lang="ts">
  import { api, applyAccent, Unauthorized, type AgendaDay, type BlocksDay, type UiPrefs, type Book, type BookShelf, type Habit, type LinkBoard, type LinkItem, type HabitBoard, type Status, type Tag, type Task, type TaskLists } from './api'
  import { daysWithoutCopy, longDate, todayIso } from './format'
  import Settings, { type SettingsPage } from './lib/Settings.svelte'
  import BookDrawer from './lib/BookDrawer.svelte'
  import LinkDrawer from './lib/LinkDrawer.svelte'
  import Links from './views/Links.svelte'
  import Books from './views/Books.svelte'
  import HabitDrawer from './lib/HabitDrawer.svelte'
  import Habits from './views/Habits.svelte'
  import Inbox from './lib/Inbox.svelte'
  import TaskEditor from './lib/TaskEditor.svelte'
  import Tasks from './views/Tasks.svelte'
  import Today from './views/Today.svelte'
  import Plan from './views/Plan.svelte'
  import { dueNow, enabled as notifyOn, showSystem, takeNew, type Reminder } from './notify'

  type View =
    | { kind: 'loading' }
    | { kind: 'offline'; message: string }
    | { kind: 'unpaired'; note?: string }
    | { kind: 'pairing'; code: string }
    | { kind: 'ready'; status: Status }

  let view = $state<View>({ kind: 'loading' })

  async function load() {
    try {
      view = { kind: 'ready', status: await api.status() }
      api.uiPrefs().then((p) => { prefs = p; applyAccent(p.accent) }).catch(() => {})
      refresh()
      checkBackup()
    } catch (e) {
      view = e instanceof Unauthorized
        ? { kind: 'unpaired' }
        : { kind: 'offline', message: 'Não consegui falar com o celular. O servidor está ligado?' }
    }
  }

  async function pair() {
    let req
    try {
      req = await api.pairStart()
    } catch (e) {
      view = { kind: 'unpaired', note: `Não consegui iniciar o pareamento: ${(e as Error).message}` }
      return
    }
    view = { kind: 'pairing', code: req.code }
    while (view.kind === 'pairing') {
      await new Promise((r) => setTimeout(r, 1500))
      const { status } = await api.pairPoll(req.id).catch(() => ({ status: 'expired' as const }))
      if (status === 'approved') return load()
      if (status === 'denied') view = { kind: 'unpaired', note: 'Pedido recusado no celular.' }
      if (status === 'expired') view = { kind: 'unpaired', note: 'O código expirou. Tente de novo.' }
    }
  }

  // ---- dados ----
  let lists = $state<TaskLists | null>(null)
  let tags = $state<Tag[]>([])
  let board = $state<HabitBoard | null>(null)
  let shelf = $state<BookShelf | null>(null)
  let linkBoard = $state<LinkBoard | null>(null)
  let agenda = $state<AgendaDay | null>(null)
  let blocks = $state<BlocksDay | null>(null)
  /** Muda ao salvar algo por cima do planejar (editor de tarefa): ele recarrega. */
  let planKey = $state(0)
  let lostConnection = $state(false)
  let prefs = $state<UiPrefs>({ accent: 'orange' })
  /** Categoria aberta de Ajustes, no lugar dos módulos; null = fechado. */
  let settings = $state<SettingsPage | null>(null)
  /** Dias sem cópia fora do celular; null = em dia (ou ainda não sabe). */
  let copyLate = $state<{ days: number | null } | null>(null)
  function checkBackup() {
    api.backup().then((b) => {
      const d = daysWithoutCopy(b)
      copyLate = d === null || d >= 7 ? { days: d } : null
    }).catch(() => {})
  }

  async function refresh() {
    try {
      ;[lists, tags, board, shelf, linkBoard] = await Promise.all([api.tasks(), api.tags(), api.habits(), api.books(), api.links()])
      lostConnection = false
      // A agenda é à parte: se o calendário falhar, o resto da Hoje continua.
      api.agenda().then((a) => (agenda = a)).catch(() => (agenda = null))
      api.blocks().then((b) => (blocks = b)).catch(() => (blocks = null))
    } catch (e) {
      if (e instanceof Unauthorized) view = { kind: 'unpaired', note: 'O acesso deste navegador foi revogado.' }
      else lostConnection = true
    }
  }

  async function toggle(id: number, done: boolean) {
    await api.setDone(id, done).catch(() => (lostConnection = true))
    refresh()
  }

  // ---- navegação ----
  const NAV = [
    { id: 'hoje', label: 'hoje', key: 'h' },
    { id: 'tasks', label: 'tasks', key: 't' },
    { id: 'livros', label: 'livros', key: 'l' },
    { id: 'links', label: 'links', key: 'k' },
    { id: 'habitos', label: 'hábitos', key: 'b' },
  ]
  let page = $state('hoje')
  let editing = $state<{ id: number | null; kind?: 'task' | 'project' } | null>(null)
  /** Projeto aberto em tasks (null = todas). */
  let taskProject = $state<number | null>(null)
  let habitOpen = $state<{ id: number | null } | null>(null)
  let bookOpen = $state<{ id: number | null } | null>(null)
  let linkOpen = $state<{ id: number | null } | null>(null)
  // Um painel lateral por vez.
  const closeAll = () => { editing = null; habitOpen = null; bookOpen = null; linkOpen = null }
  const openSettings = (p: SettingsPage) => { closeAll(); settings = p }
  const closeSettings = () => { settings = null; checkBackup() }
  const openTask = (id: number | null, kind: 'task' | 'project' = 'task') => { closeAll(); editing = { id, kind } }
  const openProject = (id: number) => { closeAll(); taskProject = id; page = 'tasks' }
  const openHabit = (id: number | null) => { closeAll(); habitOpen = { id } }
  const openBook = (id: number | null) => { closeAll(); bookOpen = { id } }
  const openLink = (id: number | null) => { closeAll(); linkOpen = { id } }
  let inboxInput = $state<HTMLInputElement>()
  const today = $derived(lists?.date ?? todayIso())

  function onKey(e: KeyboardEvent) {
    const el = e.target as HTMLElement
    if (e.ctrlKey || e.metaKey || e.altKey || el.closest('input, textarea, select, [contenteditable]')) return
    if (editing || habitOpen || bookOpen || linkOpen || settings || view.kind !== 'ready') return
    // O planejar tem as próprias teclas (h, a, l, números).
    if (page === 'planejar') return
    if (e.key === 'p') { e.preventDefault(); page = 'planejar'; return }
    if (e.key === ',') { e.preventDefault(); openSettings('aparencia'); return }
    if (e.key === '/') { e.preventDefault(); inboxInput?.focus(); return }
    if (e.key === 'n') { e.preventDefault(); if (page === 'habitos') openHabit(null); else if (page === 'livros') openBook(null); else if (page === 'links') openLink(null); else openTask(null); return }
    const target = NAV.find((n) => n.key === e.key)
    if (target) page = target.id
  }

  // ---- lembretes no navegador ----
  let alerts = $state<Reminder[]>([])
  const baseTitle = document.title
  const openReminder = (r: Reminder) => {
    alerts = alerts.filter((a) => a.key !== r.key)
    if (settings) closeSettings()
    if (r.kind === 'task') openTask(r.id); else if (r.kind === 'plan') page = 'planejar'; else openHabit(r.id)
  }
  function checkReminders() {
    if (view.kind !== 'ready' || !lists || !notifyOn()) return
    const fresh = takeNew(dueNow(lists, board?.habits ?? [], today, new Date(), blocks), today)
    for (const r of fresh) if (!showSystem(r, () => openReminder(r))) alerts = [...alerts, r]
  }
  // Aba piscando enquanto houver lembrete sem resposta.
  $effect(() => {
    const n = alerts.length
    if (!n) { document.title = baseTitle; return }
    let on = false
    const t = setInterval(() => { on = !on; document.title = on ? `(${n}) lembrete · ${baseTitle}` : baseTitle }, 1000)
    return () => { clearInterval(t); document.title = baseTitle }
  })

  load()
  setInterval(() => { if (view.kind === 'ready' && !document.hidden) refresh() }, 60_000)
  setInterval(checkReminders, 20_000)
</script>

<svelte:window onkeydown={onKey} onfocus={() => { if (view.kind === 'ready') refresh() }} />

{#if view.kind !== 'ready'}
  <main class="gate">
    <h1 class="wordmark">hod<span class="idot">ı</span>e</h1>
    {#if view.kind === 'loading'}
      <p class="muted">Conectando…</p>
    {:else if view.kind === 'offline'}
      <p>{view.message}</p>
      <button class="primary" onclick={load}>Tentar de novo</button>
    {:else if view.kind === 'unpaired'}
      <p>Este navegador ainda não foi autorizado.</p>
      {#if view.note}<p class="muted">{view.note}</p>{/if}
      <button class="primary" onclick={pair}>Parear com o celular</button>
    {:else}
      <p>Confirme no celular. O código precisa ser o mesmo:</p>
      <p class="code">{view.code.slice(0, 3)} {view.code.slice(3)}</p>
      <p class="muted">Aguardando aprovação… (expira em 2 minutos)</p>
    {/if}
  </main>
{:else}
  <div class="shell">
    <div class="statusbar console">
      <span class="state" class:off={lostConnection}><span class="dot"></span>{lostConnection ? 'celular: sem resposta' : 'celular: conectado'}  ·  {view.status.browser}  ·  v{view.status.version}</span>
      <span class="actions">
        {#if settings}
          <button class="cmd" title="Voltar (Esc)" onclick={closeSettings}>[← voltar]</button>
        {:else}
          <button class="cmd" onclick={() => openSettings('backup')}>[backup]</button>
          <button class="cmd" title="Ajustes (,)" onclick={() => openSettings('aparencia')}>[ajustes]</button>
        {/if}
      </span>
    </div>
    <div class="body">
      {#if settings}
        <Settings {prefs} bind:page={settings} onAgenda={refresh} onData={refresh} onClose={closeSettings} onChanged={(p) => (prefs = p)} />
      {:else}
      <nav class="panorama" aria-label="Módulos">
        {#each NAV as n (n.id)}
          <button aria-current={page === n.id ? 'page' : undefined} onclick={() => (page = n.id)}>{n.label}<kbd>{n.key}</kbd></button>
        {/each}
      </nav>
      <div class="workspace">
      <main>
        {#if page === 'hoje'}
          <div class="dayline">
            <span class="date">{longDate(today)}</span>
            {#if copyLate}
              <button class="cmd late" onclick={() => openSettings('backup')}>{copyLate.days === null ? 'nenhuma cópia dos dados ainda' : `sem cópia dos dados há ${copyLate.days} dias`}  [backup]</button>
            {/if}
            <span class="console">[/] captura  ·  [n] novo item</span>
          </div>
        {/if}

        {#if page !== 'planejar'}<Inbox {today} onSaved={refresh} bind:input={inboxInput} />{/if}

        {#if !lists}
          <p class="muted">Carregando…</p>
        {:else if page === 'planejar'}
          {#key planKey}<Plan onClose={() => { page = 'hoje'; refresh() }} onOpen={(t: Task) => openTask(t.id)} />{/key}
        {:else if page === 'hoje'}
          <Today {lists} {agenda} {blocks} onPlan={() => (page = 'planejar')} habits={board?.habits.filter((h) => h.showToday) ?? []} reading={shelf?.reading ?? []} links={linkBoard?.week ?? []} onToggle={toggle}
            onOpen={(t: Task) => openTask(t.id)} onOpenProject={openProject} onOpenHabit={(h: Habit) => openHabit(h.id)} onOpenBook={(b: Book) => openBook(b.id)} onOpenLink={(l: LinkItem) => openLink(l.id)} onChanged={refresh} />
        {:else if page === 'tasks'}
          <Tasks {lists} bind:project={taskProject} onToggle={toggle} onOpen={(t: Task) => openTask(t.id)} onNew={() => openTask(null)} onNewProject={() => openTask(null, 'project')} onChanged={refresh} />
        {:else if page === 'livros' && shelf}
          <Books {shelf} {today} onOpen={(b: Book) => openBook(b.id)} onNew={() => openBook(null)} />
        {:else if page === 'links' && linkBoard}
          <Links board={linkBoard} {today} onOpen={(l: LinkItem) => openLink(l.id)} onNew={() => openLink(null)} onChanged={refresh} />
        {:else if page === 'habitos' && board}
          <Habits {board} onOpen={(h: Habit) => openHabit(h.id)} onNew={() => openHabit(null)} onChanged={refresh} />
        {:else}
          <p class="muted">Este módulo ainda não chegou.</p>
        {/if}
      </main>
      {#if editing}
        {#key editing}
          <TaskEditor id={editing.id} kind={editing.kind} {today} {tags} onClose={() => (editing = null)} onChanged={() => { refresh(); if (page === 'planejar') planKey++ }} />
        {/key}
      {/if}
      {#if bookOpen}
        {#key bookOpen}
          <BookDrawer id={bookOpen.id} {today} onClose={() => (bookOpen = null)} onChanged={refresh} />
        {/key}
      {/if}
      {#if linkOpen}
        {#key linkOpen}
          <LinkDrawer id={linkOpen.id} onClose={() => (linkOpen = null)} onChanged={refresh} />
        {/key}
      {/if}
      {#if habitOpen}
        {#key habitOpen}
          <HabitDrawer id={habitOpen.id} {today} onClose={() => (habitOpen = null)} onChanged={refresh} />
        {/key}
      {/if}
      </div>
      {/if}
    </div>
  </div>
  {#if alerts.length}
    <div class="alerts" role="status" aria-live="polite">
      {#each alerts as r (r.key)}
        <div class="alert">
          <span class="console">lembrete · {r.kind === 'task' ? 'tarefa' : r.kind === 'plan' ? 'planejar' : 'hábito'}</span>
          <span class="atitle">{r.title}</span>
          <span class="muted small">{r.body}</span>
          <span class="aact">
            <button class="cmd accent" onclick={() => openReminder(r)}>[abrir]</button>
            <button class="cmd" onclick={() => (alerts = alerts.filter((a) => a.key !== r.key))}>[ok]</button>
          </span>
        </div>
      {/each}
    </div>
  {/if}
{/if}
