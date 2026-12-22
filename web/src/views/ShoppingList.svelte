<script lang="ts">
  import { api, type Task } from '../api'
  import SiteIcon from '../lib/SiteIcon.svelte'

  let { list, onToggle, onChanged }: {
    list: Task
    onToggle: (id: number, done: boolean) => void
    onChanged: () => void
  } = $props()

  const S = '  ·  '
  let draft = $state('')
  let focused = $state(false)
  /** Sugestão escolhida com as setas; -1 = nenhuma (enter põe o texto). */
  let pick = $state(-1)
  let error = $state<string | null>(null)
  let showUsed = $state(false)
  let renaming = $state(false)
  let newName = $state('')
  let editing = $state<number | null>(null)
  let form = $state({ name: '', quantity: '', url: '' })

  const open = $derived(list.subtasks.filter((s) => s.completedAt === null))
  const bought = $derived(list.subtasks.filter((s) => s.completedAt !== null))
  const fold = (s: string) => s.normalize('NFD').replace(/\p{M}+/gu, '').toLowerCase()
  /** O que está sendo digitado: o último item depois da vírgula. */
  const query = $derived(fold(draft.slice(draft.lastIndexOf(',') + 1).trim()))
  const hints = $derived(
    query
      ? list.history.filter((h) => fold(h.title).includes(query))
          .sort((a, b) => Number(fold(b.title).startsWith(query)) - Number(fold(a.title).startsWith(query))).slice(0, 6)
      : [],
  )

  async function run(p: Promise<unknown>): Promise<boolean> {
    try { await p; error = null; onChanged(); return true } catch (e) { error = (e as Error).message; return false }
  }
  function useHint(h: Task) {
    const rest = draft.slice(0, Math.max(0, draft.lastIndexOf(','))).trim()
    draft = rest ? `${rest}, ` : ''
    pick = -1
    run(api.setOnList(h.id, true))
  }
  async function add(e: SubmitEvent) {
    e.preventDefault()
    if (hints[pick]) return useHint(hints[pick])
    const text = draft
    if (text.trim() && await run(api.addToList(list.id, text)) && draft === text) draft = ''
  }
  function addKey(e: KeyboardEvent) {
    if (e.key === 'Escape') { pick = -1; (e.target as HTMLInputElement).blur() }
    if (!hints.length || (e.key !== 'ArrowDown' && e.key !== 'ArrowUp')) return
    e.preventDefault()
    pick = e.key === 'ArrowDown' ? Math.min(pick + 1, hints.length - 1) : Math.max(pick - 1, -1)
  }
  function startEdit(i: Task) {
    editing = i.id
    form = { name: i.title, quantity: i.quantity ?? '', url: i.url ?? '' }
  }
  async function save(e: SubmitEvent) {
    e.preventDefault()
    if (editing !== null && await run(api.editItem(editing, form))) editing = null
  }
  async function rename(e: SubmitEvent) {
    e.preventDefault()
    const title = newName.trim()
    if (title && await run(api.updateTask(list.id, { title }))) renaming = false
  }
  function removeList() {
    if (confirm(`Apagar a lista "${list.title}"? Os itens e as sugestões dela somem de vez.`)) run(api.deleteTask(list.id))
  }
</script>

{#snippet row(i: Task)}
  {#if editing === i.id}
    <form class="sedit" onsubmit={save}>
      <!-- svelte-ignore a11y_autofocus -->
      <input bind:value={form.name} placeholder="nome" aria-label="Nome" autofocus onkeydown={(e) => { if (e.key === 'Escape') editing = null }} />
      <input bind:value={form.quantity} placeholder="quantidade" aria-label="Quantidade" onkeydown={(e) => { if (e.key === 'Escape') editing = null }} />
      <input bind:value={form.url} placeholder="link" aria-label="Link" onkeydown={(e) => { if (e.key === 'Escape') editing = null }} />
      <div class="pacts">
        <button class="cmd accent" type="submit">[salvar]</button>
        <button class="cmd" type="button" onclick={() => (editing = null)}>[cancelar]</button>
        <button class="cmd" type="button" title="Fica guardado como sugestão" onclick={() => { editing = null; run(api.setOnList(i.id, false)) }}>[tirar da lista]</button>
        <button class="cmd late" type="button" onclick={() => { editing = null; run(api.deleteTask(i.id)) }}>[apagar]</button>
      </div>
    </form>
  {:else}
    <div class="sitem">
      <button class="check" class:on={i.completedAt !== null} aria-label={(i.completedAt !== null ? 'Desmarcar ' : 'Comprado: ') + i.title}
        onclick={() => onToggle(i.id, i.completedAt === null)}><span></span></button>
      <button class="sname" class:bought={i.completedAt !== null} title="Editar" onclick={() => startEdit(i)}>
        <span class="grow">{i.title}</span>{#if i.quantity}<span class="sqty">{i.quantity}</span>{/if}</button>
      {#if i.url && i.domain}
        <a class="slink" href={i.url} target="_blank" rel="noopener noreferrer" aria-label={`Abrir ${i.domain}`} title={i.domain}><SiteIcon domain={i.domain} /></a>
      {/if}
    </div>
  {/if}
{/snippet}

<section class="project slist" aria-label={list.title}>
  <p class="console">listas</p>
  {#if renaming}
    <form class="lrename" onsubmit={rename}>
      <!-- svelte-ignore a11y_autofocus -->
      <input bind:value={newName} aria-label="Nome da lista" autofocus onkeydown={(e) => { if (e.key === 'Escape') renaming = false }} />
    </form>
  {:else}
    <div class="phead">
      <h2 class="ptitle-lg">{list.title}</h2>
      <span class="console" class:accent={open.length > 0}>{open.length} a comprar{bought.length ? `${S}${bought.length} ${bought.length === 1 ? 'comprado' : 'comprados'}` : ''}</span>
    </div>
  {/if}
  {#if error}<p class="error" role="alert">{error}</p>{/if}

  <div class="sadd">
    <form class="capture pnew-lg" onsubmit={add}>
      <span class="console accent">&gt;</span>
      <input bind:value={draft} placeholder="adicionar: leite 2, pão" aria-label={`Adicionar a ${list.title}`} autocomplete="off"
        oninput={() => (pick = -1)} onfocus={() => (focused = true)} onblur={() => (focused = false)} onkeydown={addKey} />
    </form>
    {#if focused && hints.length}
      <ul class="tagmenu" role="listbox" aria-label="Já usados">
        {#each hints as h, n (h.id)}
          <!-- svelte-ignore a11y_click_events_have_key_events -->
          <li role="option" aria-selected={n === pick} onmousedown={(e) => e.preventDefault()} onclick={() => useHint(h)}>{[h.title, h.quantity].filter(Boolean).join(S)}</li>
        {/each}
      </ul>
    {/if}
  </div>

  <h3 class="console phead2">a comprar{S}{open.length}</h3>
  {#each open as i (i.id)}{@render row(i)}{:else}<p class="muted pad">{bought.length ? 'tudo comprado.' : 'nada na lista.'}</p>{/each}
  {#if bought.length}
    <h3 class="console phead2 split"><span>comprados{S}{bought.length}</span>
      <button class="cmd" onclick={() => run(api.clearBought(list.id))}>[limpar comprados]</button></h3>
    {#each bought as i (i.id)}{@render row(i)}{/each}
  {/if}
  {#if list.history.length}
    <h3 class="console phead2 split"><span>já usados{S}{list.history.length}</span>
      <button class="cmd" onclick={() => (showUsed = !showUsed)}>{showUsed ? '[esconder]' : '[mostrar]'}</button></h3>
    {#if showUsed}
      {#each list.history as h (h.id)}
        <div class="sitem">
          <button class="sname used" title="Pôr na lista" onclick={() => run(api.setOnList(h.id, true))}>
            <span class="console accent">+</span><span class="grow">{h.title}</span>{#if h.quantity}<span class="sqty">{h.quantity}</span>{/if}</button>
          <button class="cmd dim" aria-label={`Esquecer ${h.title}`} title="Esquecer" onclick={() => run(api.deleteTask(h.id))}>[×]</button>
        </div>
      {/each}
    {/if}
  {/if}
  <div class="pacts">
    <button class="cmd" onclick={() => { newName = list.title; renaming = true }}>[renomear]</button>
    <button class="cmd dim" onclick={removeList}>[apagar lista]</button>
  </div>
</section>
