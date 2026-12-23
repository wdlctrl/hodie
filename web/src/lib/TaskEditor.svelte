<script lang="ts">
  import { MAX_ATTACHMENT, api, attachmentUrl, type Attachment, type ProjectKind, type Tag, type Task } from '../api'
  import { fileSize, repeatMode, repeatRule } from '../format'
  import Modal from './Modal.svelte'
  import TagInput from './TagInput.svelte'

  let { id, today, tags, kind: startKind = 'task', onClose, onChanged }: {
    id: number | null
    today: string
    tags: Tag[]
    /** Tipo de um item novo ([+ projeto] abre já como projeto). */
    kind?: 'task' | ProjectKind
    onClose: () => void
    onChanged: () => void
  } = $props()

  let task = $state<Task | null>(null)
  let title = $state('')
  let notes = $state('')
  let dueDate = $state('')
  let dueTime = $state('')
  let remind = $state(false)
  let repeat = $state('none')
  let custom = $state<string | null>(null)
  let priority = $state(0)
  let chosen = $state<string[]>([])
  // Só o valor inicial: o editor remonta a cada abertura.
  // svelte-ignore state_referenced_locally
  let kind = $state<'task' | ProjectKind>(startKind)
  let client = $state('')
  const isProject = $derived(kind !== 'task')
  let newSub = $state('')
  let pendingSubs = $state<string[]>([])
  let pendingFiles = $state<File[]>([])
  let fileError = $state<string | null>(null)
  let sending = $state<string | null>(null)
  let dragging = $state(false)
  /** Criada num salvar que falhou depois (num anexo): salvar de novo atualiza em vez de duplicar. */
  let createdId = $state<number | null>(null)
  let saving = $state(false)
  let error = $state<string | null>(null)
  let titleInput = $state<HTMLInputElement>()

  // Foto do formulário ao abrir, para saber se há mudança não salva.
  const snap = () => JSON.stringify([title, notes, dueDate, dueTime, remind, repeat, priority, chosen, pendingSubs, newSub, kind, client])
  let initial = $state(snap())
  const dirty = $derived(snap() !== initial || pendingFiles.length > 0 || sending !== null)

  async function load(fill: boolean) {
    if (id === null) { titleInput?.focus(); return }
    const t = await api.task(id)
    task = t
    if (!fill) return
    title = t.title
    notes = t.notes ?? ''
    dueDate = t.dueDate ?? ''
    dueTime = t.dueTime ?? ''
    remind = t.remind
    repeat = repeatMode(t.recurrence)
    custom = t.recurrence
    priority = t.priority
    chosen = t.tags.map((x) => x.name)
    kind = t.kind === 'stage' || t.kind === 'list' ? 'task' : (t.kind ?? 'task')
    client = t.client ?? ''
    initial = snap()
    titleInput?.focus()
  }
  $effect(() => { void id; load(true) })

  const hasDate = $derived(!!dueDate || !!dueTime || repeat !== 'none')
  async function save(e?: SubmitEvent) {
    e?.preventDefault()
    if (saving || sending) return
    const date = dueDate || (repeat !== 'none' || dueTime ? today : '')
    // Projeto: a data é o prazo; sem hora, aviso nem repetição.
    const input = {
      title, notes, priority,
      dueDate: isProject ? dueDate || null : date || null,
      dueTime: isProject ? null : dueTime || null,
      remind: !isProject && remind && !!date,
      recurrence: !isProject && date ? repeatRule(repeat, date, custom) : null,
      tags: chosen,
      parentId: task?.parentId ?? null,
      ...(task?.parentId ? {} : { kind, client: isProject ? client.trim() : '' }),
    }
    saving = true
    error = null
    try {
      let target = id ?? createdId
      if (target === null) target = createdId = (await api.createTask(input)).id
      else await api.updateTask(target, input)
      while (pendingSubs.length) {
        await api.createTask({ title: pendingSubs[0], parentId: target })
        pendingSubs = pendingSubs.slice(1)
      }
      pendingFiles = await sendFiles(target, pendingFiles)
      onChanged()
      if (!pendingFiles.length) onClose()
    } catch (err) {
      error = (err as Error).message
    } finally {
      saving = false
    }
  }

  /** Envia um por um; devolve os que não foram, com o motivo em fileError. */
  async function sendFiles(target: number, files: File[]): Promise<File[]> {
    const left: File[] = []
    const errors: string[] = []
    for (const f of files) {
      sending = f.name
      try { await api.attach(target, f) } catch (err) { left.push(f); errors.push(`${f.name}: ${(err as Error).message}`) }
    }
    sending = null
    fileError = errors.length ? errors.join('\n') : null
    return left
  }
  async function addFiles(list: FileList | null | undefined) {
    const files = [...(list ?? [])]
    if (!files.length || sending) return
    const big = files.filter((f) => f.size > MAX_ATTACHMENT)
    const ok = files.filter((f) => f.size <= MAX_ATTACHMENT)
    if (id === null) { pendingFiles = [...pendingFiles, ...ok]; fileError = null }
    else if (ok.length) { await sendFiles(id, ok); await load(false); onChanged() }
    if (big.length) fileError = [fileError, `${big.map((f) => f.name).join(', ')}: passa de 25 MB.`].filter(Boolean).join('\n')
  }
  async function detach(a: Attachment) {
    if (!confirm(`Apagar o anexo "${a.name}"?`)) return
    try { await api.detach(a.id); fileError = null } catch (err) { fileError = (err as Error).message }
    await load(false)
    onChanged()
  }
  const hasFiles = (e: DragEvent) => !!e.dataTransfer?.types.includes('Files')

  async function remove() {
    if (id === null || !confirm(`Excluir "${title}"${task?.subtasks.length ? (isProject ? ' e os passos' : ' e as subtarefas') : ''}?`)) return
    await api.deleteTask(id)
    onChanged()
    onClose()
  }

  async function addSub(e: KeyboardEvent) {
    if (e.key !== 'Enter') return
    e.preventDefault()
    const s = newSub.trim()
    newSub = ''
    if (!s) return
    if (id === null) pendingSubs = [...pendingSubs, s]
    else { await api.createTask({ title: s, parentId: id }); await load(false); onChanged() }
  }
  async function toggleSub(s: Task) {
    await api.setDone(s.id, s.completedAt === null)
    await load(false)
    onChanged()
  }
  async function deleteSub(s: Task) {
    await api.deleteTask(s.id)
    await load(false)
    onChanged()
  }
</script>

<!-- Soltar um arquivo em qualquer lugar anexa; sem isto o navegador sairia do painel para abri-lo. -->
<svelte:window
  ondragover={(e) => { if (hasFiles(e)) { e.preventDefault(); dragging = true } }}
  ondragleave={(e) => { if (!e.relatedTarget) dragging = false }}
  ondrop={(e) => { if (hasFiles(e)) { e.preventDefault(); dragging = false; void addFiles(e.dataTransfer?.files) } }} />

<Modal title={id === null ? (kind === 'task' ? 'Nova tarefa' : kind === 'project' ? 'Novo projeto' : 'Nova área') : kind === 'task' ? 'Tarefa' : kind === 'project' ? 'Projeto' : 'Área'} {onClose} {dirty}>
  <form class="mform" onsubmit={save}>
    <label class="label" for="t-title">Título</label>
    <input id="t-title" bind:this={titleInput} bind:value={title} required />
    {#if error}<p class="error" role="alert">{error}</p>{/if}

    {#if !task?.parentId}
      <div class="grid2">
        <div>
          <label class="label" for="t-kind">Tipo</label>
          <select id="t-kind" bind:value={kind}>
            <option value="task">Tarefa</option>
            <option value="project">Projeto (tem fim)</option>
            <option value="area">Área (contínua)</option>
          </select>
        </div>
        {#if isProject}
          <div>
            <label class="label" for="t-client">Cliente</label>
            <input id="t-client" bind:value={client} placeholder="opcional" />
          </div>
        {/if}
      </div>
      {#if isProject}<p class="muted small">O contexto vem das tags (ex.: #gng): os passos herdam e entram nos blocos dele.</p>{/if}
    {/if}

    {#if isProject}
      <label class="label" for="t-date">Prazo</label>
      <div class="inline">
        <input id="t-date" type="date" bind:value={dueDate} />
        {#if dueDate}<button type="button" class="ghost" onclick={() => (dueDate = '')}>Sem prazo</button>{/if}
      </div>
    {:else}
    <div class="grid2">
      <div>
        <label class="label" for="t-date">Data</label>
        <div class="inline">
          <input id="t-date" type="date" bind:value={dueDate} />
          {#if dueDate}<button type="button" class="ghost" onclick={() => { dueDate = ''; dueTime = ''; remind = false }}>Sem data</button>{/if}
        </div>
      </div>
      <div>
        <label class="label" for="t-time">Hora</label>
        <input id="t-time" type="time" bind:value={dueTime} />
      </div>
    </div>

    <label class="switch">
      <input type="checkbox" bind:checked={remind} disabled={!hasDate} />
      <span>Avisar no dia
        <small>{!hasDate ? 'precisa de uma data' : remind ? `notificação no celular às ${dueTime || '09:00'}` : 'sem notificação'}</small>
      </span>
    </label>

    <div class="grid2">
      <div>
        <label class="label" for="t-rep">Repetir</label>
        <select id="t-rep" bind:value={repeat}>
          <option value="none">Não</option>
          <option value="daily">Diária</option>
          <option value="weekly">Semanal</option>
          <option value="monthly">Mensal</option>
          {#if custom && repeatMode(custom) === 'custom'}<option value="custom">Outra ({custom})</option>{/if}
        </select>
      </div>
      <div>
        <label class="label" for="t-prio">Prioridade</label>
        <select id="t-prio" bind:value={priority}>
          <option value={0}>Nenhuma</option>
          <option value={1}>Baixa</option>
          <option value={2}>Média</option>
          <option value={3}>Alta</option>
          <option value={4}>Urgente</option>
        </select>
      </div>
    </div>
    {#if repeat === 'monthly'}<p class="muted small">Todo mês no dia da data escolhida. Ao concluir, cria a do mês seguinte.</p>{/if}
    {/if}

    <label class="label" for="t-tags">Tags</label>
    <TagInput id="t-tags" bind:value={chosen} suggestions={tags.map((t) => t.name)} />

    <label class="label" for="t-notes">Notas</label>
    <textarea id="t-notes" rows="3" bind:value={notes}></textarea>

    <span class="label">Anexos</span>
    <div class="files" class:dragging>
      {#each task?.attachments ?? [] as a (a.id)}
        <div class="filerow">
          <a href={attachmentUrl(a)} target="_blank" rel="noopener" title={a.name}>{a.name}</a>
          <span class="console">{fileSize(a.size)}</span>
          <button type="button" class="ghost" aria-label={`Apagar anexo ${a.name}`} onclick={() => detach(a)}>✕</button>
        </div>
      {/each}
      {#each pendingFiles as f, i}
        <div class="filerow">
          <span class="fname" title={f.name}>{f.name}</span>
          <span class="console">vai ao salvar</span>
          <button type="button" class="ghost" aria-label={`Apagar anexo ${f.name}`} disabled={saving} onclick={() => (pendingFiles = pendingFiles.filter((_, j) => j !== i))}>✕</button>
        </div>
      {/each}
      {#if fileError}<p class="error" role="alert">{fileError}</p>{/if}
      {#if sending}<p class="console" role="status">enviando {sending}…</p>
      {:else}
        <label class="cmd accent">[anexar arquivo]<input class="vh" type="file" multiple aria-label="Anexar arquivo"
          onchange={(e) => { const el = e.currentTarget; void addFiles(el.files).then(() => (el.value = '')) }} /></label>
        <span class="muted small">{dragging ? 'solte para anexar' : 'ou arraste para cá · até 25 MB'}</span>
      {/if}
    </div>

    {#if !task?.parentId}
      <span class="label">{isProject ? 'Passos' : 'Subtarefas'}</span>
      <div class="subs-list">
        {#each task?.subtasks ?? [] as s (s.id)}
          <div class="row small">
            <button type="button" class="check sm" class:on={s.completedAt !== null}
              aria-label={(s.completedAt ? 'Reabrir ' : 'Concluir ') + s.title} onclick={() => toggleSub(s)}><span></span></button>
            <span class:struck={s.completedAt !== null} class="grow">{s.title}</span>
            <button type="button" class="ghost" aria-label={`Apagar ${s.title}`} onclick={() => deleteSub(s)}>✕</button>
          </div>
        {/each}
        {#each pendingSubs as s}<div class="row small"><span class="muted">• {s}</span></div>{/each}
        <input class="mini" placeholder={isProject ? 'Adicionar passo + Enter' : 'Adicionar subtarefa + Enter'} aria-label={isProject ? 'Adicionar passo' : 'Adicionar subtarefa'} bind:value={newSub} onkeydown={addSub} />
      </div>
    {/if}

    <footer>
      {#if id !== null}<button type="button" class="danger" onclick={remove}>Excluir</button>{/if}
      <span class="grow"></span>
      <button type="button" class="ghost" onclick={onClose}>Cancelar</button>
      <button type="submit" class="primary" disabled={saving || sending !== null}>Salvar</button>
    </footer>
  </form>
</Modal>
