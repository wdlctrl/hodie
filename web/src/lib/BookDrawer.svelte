<script lang="ts">
  import { api, type Book, type BookInput, type BookStatus, type Tag } from '../api'
  import { BOOK_FORMAT, shortDate } from '../format'
  import BookCover from './BookCover.svelte'
  import Modal from './Modal.svelte'
  import Stars from './Stars.svelte'
  import TagInput from './TagInput.svelte'

  let { id, today, onClose, onChanged }: {
    id: number | null
    today: string
    onClose: () => void
    onChanged: () => void
  } = $props()

  const STATUS: [BookStatus, string][] = [['queue', 'Próximos'], ['reading', 'Lendo'], ['finished', 'Lido'], ['abandoned', 'Largado']]

  let book = $state<Book | null>(null)
  // O painel é recriado ({#key}) quando o id muda.
  let editing = $state((() => id === null)())
  let error = $state<string | null>(null)
  let allTags = $state<Tag[]>([])

  // formulário
  let title = $state('')
  let author = $state('')
  let subtitle = $state('')
  let status = $state<BookStatus>('queue')
  let started = $state('')
  let finished = $state('')
  let rating = $state<number | null>(null)
  let format = $state<Book['format']>(null)
  let year = $state('')
  let pages = $state('')
  let isbn = $state('')
  let notes = $state('')
  let tags = $state<string[]>([])
  let cover = $state<Blob | null>(null)
  let coverPreview = $state<string | null>(null)
  let dropCover = $state(false)
  let titleInput = $state<HTMLInputElement>()

  async function load() {
    if (id === null) return
    try { book = await api.book(id) } catch (e) { error = (e as Error).message }
  }
  $effect(() => { load(); api.bookTags().then((t) => (allTags = t)).catch(() => {}) })
  $effect(() => { if (editing) titleInput?.focus() })

  function startEdit() {
    const b = book!
    title = b.title; author = b.author ?? ''; subtitle = b.subtitle ?? ''
    status = b.status; started = b.startedDate ?? ''; finished = b.finishedDate ?? ''
    rating = b.rating; format = b.format
    year = b.publishedYear?.toString() ?? ''; pages = b.pages?.toString() ?? ''
    isbn = b.isbn ?? ''; notes = b.notes ?? ''; tags = b.tags.map((t) => t.name)
    cover = null; coverPreview = null; dropCover = false
    error = null
    editing = true
  }

  const hasStart = $derived(status !== 'queue')
  const hasEnd = $derived(status === 'finished' || status === 'abandoned')

  function input(): BookInput {
    const n = (s: string) => (s.trim() === '' ? null : Number(s))
    return {
      title, author: author || null, subtitle: subtitle || null, isbn: isbn || null, format,
      publishedYear: n(year), pages: n(pages), status,
      rating: status === 'queue' ? null : rating,
      startedDate: hasStart ? started || today : null,
      finishedDate: hasEnd ? finished || today : null,
      notes: notes || null, tags,
    }
  }

  async function save(e: SubmitEvent) {
    e.preventDefault()
    try {
      const saved = id === null ? await api.createBook(input()) : await api.updateBook(id, input())
      if (cover) await api.setBookCover(saved.id, cover)
      else if (dropCover && saved.coverVersion !== null) await api.removeBookCover(saved.id)
      onChanged()
      if (id === null) { onClose(); return }
      editing = false
      load()
    } catch (err) {
      error = (err as Error).message
    }
  }

  async function act(p: Promise<unknown>) {
    try { await p; error = null; onChanged(); load() } catch (e) { error = (e as Error).message }
  }

  async function remove() {
    if (!confirm(`Apagar "${book?.title}"? A capa também some.`)) return
    await act(api.deleteBook(id!))
    onClose()
  }

  /** Reduz a imagem para no máximo 1200 px de altura, em JPEG (fica bem abaixo dos 5 MB). */
  async function pickCover(el: HTMLInputElement) {
    const file = el.files?.[0]
    el.value = ''
    if (!file) return
    try {
      const img = await createImageBitmap(file)
      const scale = Math.min(1, 1200 / img.height)
      const canvas = document.createElement('canvas')
      canvas.width = Math.round(img.width * scale)
      canvas.height = Math.round(img.height * scale)
      canvas.getContext('2d')!.drawImage(img, 0, 0, canvas.width, canvas.height)
      const blob = await new Promise<Blob | null>((r) => canvas.toBlob(r, 'image/jpeg', 0.85))
      if (!blob) throw new Error()
      cover = blob
      if (coverPreview) URL.revokeObjectURL(coverPreview)
      coverPreview = URL.createObjectURL(blob)
      dropCover = false
    } catch {
      error = 'Não deu para ler essa imagem.'
    }
  }

  const action = $derived.by((): [string, BookStatus] | null => {
    if (!book) return null
    if (book.status === 'queue') return ['Começar a ler', 'reading']
    if (book.status === 'reading') return ['Marcar como lido', 'finished']
    return ['Ler de novo', 'reading']
  })
  const facts = $derived.by(() => {
    if (!book) return []
    const b = book
    return ([
      ['Formato', b.format ? BOOK_FORMAT[b.format] : null],
      ['Ano', b.publishedYear?.toString() ?? null],
      ['Páginas', b.pages?.toString() ?? null],
      ['ISBN', b.isbn],
      ['Começou', b.startedDate ? shortDate(b.startedDate, today) : null],
      [b.status === 'abandoned' ? 'Parou' : 'Terminou', b.finishedDate ? shortDate(b.finishedDate, today) : null],
    ] as [string, string | null][]).filter(([, v]) => v !== null)
  })
</script>

<Modal title={editing ? (id === null ? 'Novo livro' : 'Editar livro') : 'Livro'} {onClose} dirty={editing}>
  {#snippet actions()}
    {#if !editing && book}<button type="button" class="ghost" onclick={startEdit}>Editar</button>{/if}
  {/snippet}
  {#if editing}
    <form class="mform" onsubmit={save}>

      <div class="bookhead">
        <div class="coverpick">
          <label class="coverbtn" title="Escolher capa">
            {#if coverPreview}<img class="cover" src={coverPreview} alt="" style:width="80px" style:height="120px" />
            {:else if book && book.coverVersion !== null && !dropCover}<BookCover {book} width={80} />
            {:else}<span class="cover empty">Capa</span>{/if}
            <input type="file" accept="image/*" hidden onchange={(e) => pickCover(e.currentTarget)} />
          </label>
          {#if coverPreview || (book?.coverVersion !== null && book && !dropCover)}
            <button type="button" class="linkish small" onclick={() => { cover = null; coverPreview = null; dropCover = true }}>tirar</button>
          {/if}
        </div>
        <div class="grow fields">
          <label class="label" for="b-title">Título</label>
          <input id="b-title" bind:this={titleInput} bind:value={title} required />
          <label class="label" for="b-author">Autor</label>
          <input id="b-author" bind:value={author} />
        </div>
      </div>
      {#if error}<p class="error" role="alert">{error}</p>{/if}

      <label class="label" for="b-sub">Subtítulo</label>
      <input id="b-sub" bind:value={subtitle} />

      <span class="label">Situação</span>
      <div class="seg">
        {#each STATUS as [s, label] (s)}<button type="button" aria-pressed={status === s} onclick={() => (status = s)}>{label}</button>{/each}
      </div>
      {#if hasStart}
        <div class="grid2">
          <div>
            <label class="label" for="b-start">Começou em</label>
            <input id="b-start" type="date" bind:value={started} placeholder={today} />
          </div>
          {#if hasEnd}
            <div>
              <label class="label" for="b-end">{status === 'abandoned' ? 'Parou em' : 'Terminou em'}</label>
              <input id="b-end" type="date" bind:value={finished} />
            </div>
          {/if}
        </div>
        <p class="muted small">Data em branco = hoje.</p>
        <span class="label">Nota</span>
        <Stars {rating} onPick={(r) => (rating = r)} />
      {/if}

      <span class="label">Formato</span>
      <div class="seg">
        {#each Object.entries(BOOK_FORMAT) as [f, label] (f)}
          <button type="button" aria-pressed={format === f} onclick={() => (format = format === f ? null : (f as Book['format']))}>{label}</button>
        {/each}
      </div>
      <div class="grid2">
        <div><label class="label" for="b-year">Ano</label><input id="b-year" inputmode="numeric" bind:value={year} /></div>
        <div><label class="label" for="b-pages">Páginas</label><input id="b-pages" inputmode="numeric" bind:value={pages} /></div>
      </div>
      <label class="label" for="b-isbn">ISBN</label>
      <input id="b-isbn" bind:value={isbn} />

      <label class="label" for="b-tags">Tags</label>
      <TagInput id="b-tags" bind:value={tags} suggestions={allTags.map((t) => t.name)} />

      <label class="label" for="b-notes">Notas</label>
      <textarea id="b-notes" rows="3" bind:value={notes}></textarea>

      <footer>
        {#if id !== null}<button type="button" class="danger" onclick={remove}>Apagar</button>{/if}
        <span class="grow"></span>
        <button type="button" class="ghost" onclick={() => (id === null ? onClose() : (editing = false))}>Cancelar</button>
        <button type="submit" class="primary">Salvar</button>
      </footer>
    </form>
  {:else if book}
    <div class="mbody">
    <div class="bookhead">
      <BookCover {book} width={110} />
      <div class="grow">
        <h2>{book.title}</h2>
        {#if book.subtitle}<p class="soft">{book.subtitle}</p>{/if}
        {#if book.author}<p class="muted">{book.author}</p>{/if}
        {#if book.status === 'abandoned'}<p class="late small">Abandonado</p>{/if}
        {#if book.tags.length}<p class="small tagline">{book.tags.map((t) => '#' + t.name).join(' ')}</p>{/if}
      </div>
    </div>
    {#if facts.length}
      <dl class="facts">
        {#each facts as [k, v] (k)}<div><dt>{k}</dt><dd>{v}</dd></div>{/each}
      </dl>
    {/if}
    {#if book.status !== 'queue'}
      <div>
        <span class="label">Nota</span>
        <Stars rating={book.rating} onPick={(r) => act(api.rateBook(book!.id, r))} />
      </div>
    {/if}
    {#if book.notes}<p class="soft notes">{book.notes}</p>{/if}
    {#if error}<p class="error" role="alert">{error}</p>{/if}
    <footer>
      {#if book.status === 'reading'}<button class="ghost" onclick={() => act(api.setBookStatus(book!.id, 'abandoned'))}>Abandonar</button>{/if}
      <span class="grow"></span>
      {#if action}<button class="primary" onclick={() => act(api.setBookStatus(book!.id, action![1]))}>{action[0]}</button>{/if}
    </footer>
    </div>
  {:else if error}
    <p class="error" role="alert">{error}</p>
  {/if}
</Modal>
