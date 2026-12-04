<script lang="ts">
  import { api, type LinkInput, type LinkItem, type Tag } from '../api'
  import Modal from './Modal.svelte'
  import SiteIcon from './SiteIcon.svelte'
  import TagInput from './TagInput.svelte'

  let { id, onClose, onChanged }: { id: number | null; onClose: () => void; onChanged: () => void } = $props()

  const ORIGIN: Record<string, string> = {
    share: 'Compartilhar do Android', app: 'Inbox do app', web: 'Inbox do painel', deepr: 'Importado do Deepr',
  }

  let link = $state<LinkItem | null>(null)
  let error = $state<string | null>(null)
  let allTags = $state<Tag[]>([])
  let url = $state('')
  let title = $state('')
  let notes = $state('')
  let status = $state<LinkItem['status']>('unread')
  let tags = $state<string[]>([])
  let copied = $state(false)
  let firstInput = $state<HTMLInputElement>()
  const snap = () => JSON.stringify([url, title, notes, status, tags])
  let initial = $state(snap())
  const dirty = $derived(snap() !== initial)

  $effect(() => {
    api.linkTags().then((t) => (allTags = t)).catch(() => {})
    if (id === null) return
    api.link(id).then((l) => {
      link = l
      url = l.url; title = l.title ?? ''; notes = l.description ?? ''; status = l.status; tags = l.tags.map((t) => t.name)
      initial = snap()
    }).catch((e) => (error = (e as Error).message))
  })
  $effect(() => { if (id === null) firstInput?.focus() })

  const input = (): LinkInput => ({ url, title: title || null, description: notes || null, status, tags })

  async function save(e: SubmitEvent) {
    e.preventDefault()
    try {
      if (id === null) await api.createLink(input())
      else await api.updateLink(id, input())
      onChanged()
      onClose()
    } catch (err) {
      error = (err as Error).message
    }
  }

  async function remove() {
    if (!confirm('Excluir o link? Para só tirar da lista, use Arquivado.')) return
    await api.deleteLink(id!)
    onChanged()
    onClose()
  }

  async function copy() {
    await navigator.clipboard.writeText(link!.url).catch(() => {})
    copied = true
  }

  const saved = (ms: number) => new Date(ms).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' })
</script>

<Modal title={id === null ? 'Novo link' : 'Link'} {onClose} {dirty}>
  <form class="mform" onsubmit={save}>

    {#if link}
      <div class="linkhead">
        <SiteIcon domain={link.domain} size={36} />
        <div class="grow">
          <strong>{link.title ?? link.domain}</strong>
          <div class="muted small">{link.domain}</div>
        </div>
      </div>
      <div class="inline">
        <a class="button primary" href={link.url} target="_blank" rel="noopener noreferrer">Abrir</a>
        <button type="button" class="ghost" onclick={copy}>{copied ? 'Copiado' : 'Copiar'}</button>
      </div>
      <label class="label" for="l-url">Endereço</label>
      <input id="l-url" bind:value={url} type="url" required />
    {:else}
      <label class="label" for="l-url">Endereço</label>
      <input id="l-url" bind:this={firstInput} bind:value={url} placeholder="https://…" required />
    {/if}
    {#if error}<p class="error" role="alert">{error}</p>{/if}

    <label class="label" for="l-title">Título</label>
    <input id="l-title" bind:value={title} placeholder={id === null ? 'em branco, vem da página' : ''} />

    <label class="label" for="l-notes">Notas</label>
    <textarea id="l-notes" rows="3" bind:value={notes}></textarea>

    <label class="label" for="l-tags">Tags</label>
    <TagInput id="l-tags" bind:value={tags} suggestions={allTags.map((t) => t.name)} />

    <span class="label">Situação</span>
    <div class="seg">
      <button type="button" aria-pressed={status === 'unread'} onclick={() => (status = 'unread')}>Não lido</button>
      <button type="button" aria-pressed={status === 'archived'} onclick={() => (status = 'archived')}>Arquivado</button>
    </div>

    {#if link}
      <dl class="facts">
        <div><dt>Salvo em</dt><dd>{saved(link.createdAt)}</dd></div>
        <div><dt>Origem</dt><dd>{ORIGIN[link.origin ?? ''] ?? 'Criado aqui'}</dd></div>
      </dl>
    {/if}

    <footer>
      {#if id !== null}<button type="button" class="danger" onclick={remove}>Excluir</button>{/if}
      <span class="grow"></span>
      <button type="button" class="ghost" onclick={onClose}>Cancelar</button>
      <button type="submit" class="primary">Salvar</button>
    </footer>
  </form>
</Modal>
