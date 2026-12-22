<script lang="ts">
  import { api, type CaptureResult, type InboxItem, type Module } from '../api'
  import { MODULES, inboxDetail, moduleLabel } from '../format'

  let { today, onSaved, input = $bindable() }: {
    today: string
    onSaved: () => void
    input?: HTMLInputElement
  } = $props()

  let text = $state('')
  let preview = $state<InboxItem | null>(null)
  let saved = $state<CaptureResult | null>(null)
  let picking = $state(false)
  let error = $state<string | null>(null)
  let timer: ReturnType<typeof setTimeout>

  function onInput() {
    error = null
    clearTimeout(timer)
    const value = text
    if (!value.trim()) { preview = null; return }
    timer = setTimeout(async () => {
      const p = await api.inboxPreview(value).catch(() => undefined)
      if (value === text) preview = p ?? null
    }, 150)
  }

  async function submit(e: SubmitEvent) {
    e.preventDefault()
    if (!text.trim()) return
    try {
      saved = await api.capture(text)
      text = ''
      preview = null
      picking = false
      onSaved()
    } catch (err) {
      error = (err as Error).message
    }
  }

  async function move(m: Module) {
    if (!saved) return
    picking = false
    try {
      saved = await api.moveCapture(saved.captureId, m)
      onSaved()
    } catch (err) {
      error = (err as Error).message
    }
  }

  async function undo() {
    if (!saved) return
    await api.undoCapture(saved.captureId).catch((err: Error) => (error = err.message))
    saved = null
    onSaved()
  }
</script>

<form class="inbox" onsubmit={submit}>
  <label for="capw" class="label">Inbox</label>
  <div class="field">
    <input id="capw" bind:this={input} bind:value={text} oninput={onInput} autocomplete="off"
      placeholder="Capturar… (URL, l:, h:, c:, ou uma tarefa com data)" />
    <kbd>Enter</kbd>
    <button type="submit" class="primary">Salvar</button>
  </div>
  {#if error}
    <div class="hint error" role="alert">{error}</div>
  {:else if preview}
    <div class="hint">→ <b>{moduleLabel(preview.module)}</b> · {inboxDetail(preview, today)}</div>
  {/if}
  {#if saved}
    <div class="hint saved" role="status">
      Salvo em <b>{moduleLabel(saved.item.module)}</b> · {inboxDetail(saved.item, today)} ·
      <button type="button" class="linkish" aria-expanded={picking} onclick={() => (picking = !picking)}>Alterar</button> ·
      <button type="button" class="linkish" onclick={undo}>Desfazer</button>
      {#if picking}
        <span class="modules">
          {#each MODULES as [id, label] (id)}
            <button type="button" class="chip" aria-pressed={saved.item.module === id} onclick={() => move(id)}>{label}</button>
          {/each}
        </span>
      {/if}
    </div>
  {/if}
</form>
