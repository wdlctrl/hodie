<script lang="ts">
  import { api, type LinkBoard, type LinkItem } from '../api'
  import { savedLabel } from '../format'
  import SiteIcon from '../lib/SiteIcon.svelte'

  let { board, today, onOpen, onNew, onChanged }: {
    board: LinkBoard
    today: string
    onOpen: (l: LinkItem) => void
    onNew: () => void
    onChanged: () => void
  } = $props()

  let tab = $state<'unread' | 'archived'>('unread')
  let query = $state('')
  let tag = $state<string | null>(null)

  const tagNames = $derived(
    [...new Map([...board.unread, ...board.archived].flatMap((l) => l.tags).map((t) => [t.name.toLowerCase(), t.name])).values()]
      .sort((a, b) => a.localeCompare(b, 'pt-BR')),
  )
  const list = $derived.by(() => {
    const q = query.trim().toLowerCase()
    return board[tab].filter((l) =>
      (tag === null || l.tags.some((t) => t.name.toLowerCase() === tag!.toLowerCase())) &&
      (!q || [l.title, l.domain, l.url, l.description, ...l.tags.map((t) => t.name)].some((v) => v?.toLowerCase().includes(q))),
    )
  })

  async function toggle(l: LinkItem) {
    await api.archiveLink(l.id, l.status === 'unread')
    onChanged()
  }
</script>

<div class="toolbar">
  <p class="muted small">{board.unread.length} {board.unread.length === 1 ? 'não lido' : 'não lidos'}. Clique no título para abrir o site; em "detalhes", para editar.</p>
  <button class="primary" onclick={onNew}>Novo link</button>
</div>

<div class="seg tabs" role="tablist" aria-label="Situação">
  <button role="tab" aria-selected={tab === 'unread'} onclick={() => (tab = 'unread')}>Não lidos · {board.unread.length}</button>
  <button role="tab" aria-selected={tab === 'archived'} onclick={() => (tab = 'archived')}>Arquivados · {board.archived.length}</button>
</div>

<div class="linkfilters">
  <input type="search" placeholder="Buscar título, site ou tag" aria-label="Buscar links" bind:value={query} />
  {#if tagNames.length}
    <div class="chips">
      {#each tagNames as n (n)}
        <button class="chip" aria-pressed={tag === n} onclick={() => (tag = tag === n ? null : n)}>#{n}</button>
      {/each}
    </div>
  {/if}
</div>

{#if list.length === 0}
  <p class="muted">
    {#if query || tag}Nada encontrado.
    {:else if tab === 'unread'}Nenhum link por ler. Cole uma URL na Inbox, compartilhe pelo celular ou importe o CSV do Deepr em "Backup e importação…".
    {:else}Nenhum link arquivado.{/if}
  </p>
{:else}
  <section class="card list links">
    {#each list as l (l.id)}
      <div class="linkrow" class:archived={l.status === 'archived'}>
        <SiteIcon domain={l.domain} />
        <span class="lk">
          <a class="title" href={l.url} target="_blank" rel="noopener noreferrer">{l.title ?? l.domain}</a>
          <span class="muted small">{[l.domain, savedLabel(l.createdAt, today), ...l.tags.map((t) => '#' + t.name)].join(' · ')}</span>
          {#if l.description}<span class="soft small desc">{l.description}</span>{/if}
        </span>
        <button class="ghost small" onclick={() => onOpen(l)}>detalhes</button>
        <button class="check" class:on={l.status === 'archived'} aria-label={(l.status === 'unread' ? 'Arquivar ' : 'Desarquivar ') + (l.title ?? l.domain)}
          title={l.status === 'unread' ? 'Arquivar' : 'Voltar para não lidos'} onclick={() => toggle(l)}><span></span></button>
      </div>
    {/each}
  </section>
{/if}
