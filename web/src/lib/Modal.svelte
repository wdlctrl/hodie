<script lang="ts">
  import type { Snippet } from 'svelte'

  // Moldura única de todos os modais de item (tarefa, hábito, livro, link):
  // título à esquerda, ações e ✕ à direita, Esc fecha, clicar fora fecha se nada mudou.
  let { title, onClose, children, actions, dirty = false, escape = true, wide = false }: {
    title: string
    onClose: () => void
    children: Snippet
    /** Botões extras no cabeçalho, antes do ✕ (ex.: Editar). */
    actions?: Snippet
    /** Há mudança não salva: clicar fora não fecha. */
    dirty?: boolean
    /** Desligue quando houver um diálogo por cima que trata o próprio Esc. */
    escape?: boolean
    wide?: boolean
  } = $props()

  const uid = `m${Math.random().toString(36).slice(2, 8)}`
  let downOnScrim = false
</script>

<svelte:window onkeydown={(e) => { if (e.key === 'Escape' && escape) onClose() }} />

<div class="overlay item" role="presentation" onmousedown={(e) => (downOnScrim = e.target === e.currentTarget)}
  onclick={(e) => { if (downOnScrim && e.target === e.currentTarget && !dirty) onClose() }}>
  <div class="dialog item" class:wide role="dialog" aria-modal="true" aria-labelledby={uid}>
    <header class="mhead">
      <h2 id={uid}>{title}</h2>
      <div class="mactions">
        {@render actions?.()}
        <button type="button" class="ghost close" onclick={onClose} aria-label="Fechar">✕</button>
      </div>
    </header>
    {@render children()}
  </div>
</div>
