<script lang="ts">
  import { api, type DayMark, type Habit } from '../api'
  import { dayShort, num } from '../format'

  let { habit, mark, onClose, onChanged }: {
    habit: Habit
    mark: DayMark
    onClose: () => void
    onChanged: () => void
  } = $props()

  // Valor inicial do dia; o diálogo é recriado a cada abertura.
  const initial = (() => mark.value)()
  let text = $state(initial === null ? '' : num(initial))
  let error = $state<string | null>(null)
  let input = $state<HTMLInputElement>()
  const value = $derived(text.trim() === '' ? null : Number(text.replace(',', '.')))

  $effect(() => { input?.focus(); input?.select() })

  async function run(p: Promise<unknown>) {
    try { await p; onChanged(); onClose() } catch (e) { error = (e as Error).message }
  }
  function save(e: SubmitEvent) {
    e.preventDefault()
    if (value === null) return run(api.clearHabit(habit.id, mark.date))
    if (Number.isNaN(value)) { error = 'Digite um número.'; return }
    run(api.markHabit(habit.id, mark.date, 'done', value))
  }
  const step = (d: number) => (text = num(Math.max(0, (value ?? 0) + d)))
</script>

<svelte:window onkeydown={(e) => { if (e.key === 'Escape') onClose() }} />

<div class="overlay" role="presentation" onclick={(e) => { if (e.target === e.currentTarget) onClose() }}>
  <div class="dialog value" role="dialog" aria-modal="true" aria-labelledby="hv-title">
  <form class="valueform" onsubmit={save}>
    <header><h2 id="hv-title">{habit.name} · {dayShort(mark.date)}</h2><button type="button" class="ghost" aria-label="Fechar" onclick={onClose}>✕</button></header>
    {#if habit.goalLabel}<p class="muted">Meta: {habit.goalLabel}</p>{/if}
    <div class="inline stepper">
      <button type="button" class="ghost" aria-label="Menos um" onclick={() => step(-1)}>−</button>
      <input bind:this={input} bind:value={text} inputmode="decimal" aria-label={`Quantidade${habit.targetUnit ? ` em ${habit.targetUnit}` : ''}`} />
      <button type="button" class="ghost" aria-label="Mais um" onclick={() => step(1)}>+</button>
      {#if habit.targetUnit}<span class="muted">{habit.targetUnit}</span>{/if}
    </div>
    {#if error}<p class="error" role="alert">{error}</p>{/if}
    <footer class="inline">
      <button type="button" class="ghost" onclick={() => run(api.markHabit(habit.id, mark.date, 'skip'))}>Pular dia</button>
      <button type="button" class="ghost" onclick={() => run(api.clearHabit(habit.id, mark.date))}>Limpar</button>
      <span class="grow"></span>
      <button type="submit" class="primary">Salvar</button>
    </footer>
  </form>
  </div>
</div>
