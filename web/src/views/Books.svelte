<script lang="ts">
  import type { Book, BookShelf } from '../api'
  import { BOOK_FORMAT, bookLine } from '../format'
  import BookCover from '../lib/BookCover.svelte'

  let { shelf, today, onOpen, onNew }: {
    shelf: BookShelf
    today: string
    onOpen: (b: Book) => void
    onNew: () => void
  } = $props()

  const TABS = [['reading', 'Lendo'], ['queue', 'Próximos'], ['finished', 'Lidos']] as const
  type Tab = (typeof TABS)[number][0]
  // Abre na primeira estante com livro.
  let tab = $state<Tab>((() => (shelf.reading.length ? 'reading' : shelf.queue.length ? 'queue' : shelf.finished.length ? 'finished' : 'reading'))())
  const list = $derived(shelf[tab])
</script>

<div class="toolbar">
  <p class="muted small">{shelf.finishedThisYear} {shelf.finishedThisYear === 1 ? 'lido' : 'lidos'} em {shelf.year}</p>
  <button class="primary" onclick={onNew}>Novo livro</button>
</div>

<div class="seg tabs" role="tablist" aria-label="Estantes">
  {#each TABS as [id, label] (id)}
    <button role="tab" aria-selected={tab === id} onclick={() => (tab = id)}>{label} · {shelf[id].length}</button>
  {/each}
</div>

{#if list.length === 0}
  <p class="muted">
    {#if tab === 'reading'}Nada sendo lido. Abra um livro em Próximos e clique em "Começar a ler".
    {:else if tab === 'queue'}Fila vazia. Crie um livro ou escreva <code>l: Título - Autor</code> na Inbox.
    {:else}Nenhum livro lido ainda. Dá para importar o backup do OpenReads em "Backup e importação…".{/if}
  </p>
{:else}
  <section class="card list books">
    {#each list as b (b.id)}
      <button class="book" class:abandoned={b.status === 'abandoned'} onclick={() => onOpen(b)}>
        <BookCover book={b} />
        <span class="bk">
          <span class="title">{b.title}</span>
          {#if b.author}<span class="muted small">{b.author}</span>{/if}
          {#if b.format || b.tags.length}
            <span class="faint small">{[b.format ? BOOK_FORMAT[b.format] : null, ...b.tags.map((t) => '#' + t.name)].filter(Boolean).join(' · ')}</span>
          {/if}
          {#if bookLine(b, today)}
            <span class="small line" class:late={b.status === 'abandoned'} class:rated={b.status === 'finished' && b.rating}>{bookLine(b, today)}</span>
          {/if}
        </span>
      </button>
    {/each}
  </section>
{/if}
