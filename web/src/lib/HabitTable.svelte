<script lang="ts">
  import { cycleMark, type DayMark, type Habit } from '../api'
  import { dayShort, markWord, WD_SHORT } from '../format'
  import HabitValue from './HabitValue.svelte'

  let { habits, onOpen, onChanged, meta = 'today' }: {
    habits: Habit[]
    onOpen: (h: Habit) => void
    onChanged: () => void
    /** O que vai embaixo do nome: o estado de hoje, a frequência ou nada. */
    meta?: 'today' | 'freq' | 'none'
  } = $props()

  let editing = $state<{ habit: Habit; mark: DayMark } | null>(null)
  let error = $state<string | null>(null)
  // Hoje à esquerda.
  const days = $derived([...(habits[0]?.days ?? [])].reverse())

  async function tap(h: Habit, m: DayMark) {
    if (m.future) return
    if (h.kind === 'numeric') { editing = { habit: h, mark: m }; return }
    try { await cycleMark(h, m); error = null; onChanged() } catch (e) { error = (e as Error).message }
  }
  const wd = (iso: string) => WD_SHORT[(new Date(iso + 'T12:00:00').getDay() + 6) % 7]
</script>

{#if error}<p class="error" role="alert">{error}</p>{/if}
<div class="htable-wrap">
  <table class="htable">
    <thead>
      <tr>
        <th scope="col" class="name">Hábito</th>
        {#each days as d, i}
          <th scope="col" class:today={i === 0}>{i === 0 ? 'hoje' : wd(d.date)}<br />{Number(d.date.slice(8))}</th>
        {/each}
      </tr>
    </thead>
    <tbody>
      {#each habits as h (h.id)}
        <tr>
          <th scope="row" class="name">
            <button class="title link" onclick={() => onOpen(h)}>{h.name}</button>
            {#if meta === 'today'}<div class="meta" class:hit={h.doneToday}>{h.todayMeta}</div>
            {:else if meta === 'freq'}<div class="meta">{[h.goalLabel, h.freqLabel].filter(Boolean).join(' · ')}</div>{/if}
          </th>
          {#each [...h.days].reverse() as m, i}
            <td>
              <button
                class="day"
                class:hit={m.hit}
                class:skip={m.status === 'skip'}
                class:off={!m.scheduled && m.status === null}
                class:val={m.value !== null && !m.hit}
                class:now={i === 0 && m.status === null}
                aria-label={`${h.name}, ${dayShort(m.date)}: ${markWord(m, h.targetUnit)}. ${h.kind === 'numeric' ? 'Abrir para anotar.' : 'Clicar muda.'}`}
                onclick={() => tap(h, m)}
              ><span>{m.value !== null ? markWord(m) : m.status === 'skip' ? '–' : ''}</span></button>
            </td>
          {/each}
        </tr>
      {/each}
    </tbody>
  </table>
</div>
<p class="muted small legend"><span class="day hit"><span></span></span> feito <span class="day skip"><span></span></span> pulado (não quebra a sequência)</p>

{#if editing}
  <HabitValue habit={editing.habit} mark={editing.mark} onClose={() => (editing = null)} {onChanged} />
{/if}
