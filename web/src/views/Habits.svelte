<script lang="ts">
  import type { Habit, HabitBoard } from '../api'
  import HabitTable from '../lib/HabitTable.svelte'

  let { board, onOpen, onNew, onChanged }: {
    board: HabitBoard
    onOpen: (h: Habit) => void
    onNew: () => void
    onChanged: () => void
  } = $props()

  let showArchived = $state(false)
  let showHidden = $state(false)
  const hiddenCount = $derived(board.habits.filter((h) => h.hidden).length)
  const shown = $derived(showHidden ? board.habits : board.habits.filter((h) => !h.hidden))
</script>

<div class="toolbar">
  <p class="muted small">Últimos 7 dias. Clique num quadrado para marcar, pular ou limpar; no nome, para ver o histórico.</p>
  <button class="primary" onclick={onNew}>Novo hábito</button>
</div>

{#if board.habits.length === 0}
  <p class="muted">Nenhum hábito ainda. Crie um, use <code>h: nome</code> na Inbox ou importe o backup do Loop em "Backup e importação…".</p>
{:else}
  <section class="card"><HabitTable habits={shown} {onOpen} {onChanged} meta="freq" /></section>
  {#if hiddenCount}
    <p class="console">{hiddenCount === 1 ? '1 hábito oculto' : `${hiddenCount} hábitos ocultos`} <button class="cmd" onclick={() => (showHidden = !showHidden)}>{showHidden ? '[esconder]' : '[mostrar]'}</button></p>
  {/if}
{/if}

{#if board.archived.length}
  <div>
    <button class="linkish" aria-expanded={showArchived} onclick={() => (showArchived = !showArchived)}>
      {board.archived.length === 1 ? '1 hábito arquivado' : `${board.archived.length} hábitos arquivados`}
    </button>
    {#if showArchived}
      <ul class="archived">
        {#each board.archived as h (h.id)}<li><button class="title link" onclick={() => onOpen(h)}>{h.name}</button></li>{/each}
      </ul>
    {/if}
  </div>
{/if}
