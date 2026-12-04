<script lang="ts">
  import Modal from './Modal.svelte'
  import { api, cycleMark, type DayMark, type HabitDetail, type HabitInput } from '../api'
  import { markWord, num } from '../format'
  import HabitValue from './HabitValue.svelte'

  let { id, today, onClose, onChanged }: {
    id: number | null
    today: string
    onClose: () => void
    onChanged: () => void
  } = $props()

  const COLORS = [['#8AB4FF', 'azul'], ['#6FD3A8', 'verde'], ['#F5A25D', 'laranja'], ['#E58FD0', 'rosa'], ['#F5C75D', 'amarelo'], ['#B49BFF', 'lilás']]
  const WD_NAMES = ['segunda', 'terça', 'quarta', 'quinta', 'sexta', 'sábado', 'domingo']

  let detail = $state<HabitDetail | null>(null)
  let scoreMode = $state<'week' | 'month'>('week')
  let countMode = $state<'week' | 'month' | 'year'>('month')
  let calScroll = $state<HTMLDivElement>()
  // O painel é recriado ({#key}) quando o id muda.
  let editing = $state((() => id === null)())
  let valueFor = $state<DayMark | null>(null)
  let error = $state<string | null>(null)

  // formulário
  let name = $state('')
  let description = $state('')
  let kind = $state<'boolean' | 'numeric'>('boolean')
  let targetType = $state<'at_least' | 'at_most'>('at_least')
  let target = $state('')
  let unit = $state('')
  let freq = $state<'daily' | 'weekly' | 'days' | 'other'>('daily')
  let times = $state(3)
  let other = $state<[number, number]>([1, 1])
  let days = $state(1 | 4 | 16)
  let remind = $state(false)
  let reminderTime = $state('21:00')
  let color = $state<string | null>(COLORS[0][0])
  let nameInput = $state<HTMLInputElement>()

  async function load() {
    if (id === null) return
    try {
      detail = await api.habit(id)
    } catch (e) {
      error = (e as Error).message
    }
  }
  $effect(() => { load() })
  // Calendário começa mostrando as semanas mais recentes (à direita).
  $effect(() => { if (detail && calScroll) calScroll.scrollLeft = calScroll.scrollWidth })
  $effect(() => { if (editing) nameInput?.focus() })

  function startEdit() {
    const h = detail!.habit
    name = h.name; description = h.description ?? ''; kind = h.kind
    targetType = h.targetType ?? 'at_least'; target = h.targetValue === null ? '' : num(h.targetValue); unit = h.targetUnit ?? ''
    if (h.weekdays !== null) { freq = 'days'; days = h.weekdays }
    else if (h.freqNum >= h.freqDen) freq = 'daily'
    else if (h.freqDen === 7) { freq = 'weekly'; times = h.freqNum }
    else { freq = 'other'; other = [h.freqNum, h.freqDen] }
    remind = h.reminderTime !== null; reminderTime = h.reminderTime ?? '21:00'
    color = h.color
    error = null
    editing = true
  }

  function input(): HabitInput {
    const numeric = kind === 'numeric'
    const [freqNum, freqDen] = freq === 'weekly' ? [times, 7] : freq === 'other' ? other : [1, 1]
    return {
      name, description: description || null, kind,
      targetValue: numeric ? Number(target.replace(',', '.')) || 0 : null,
      targetUnit: numeric ? unit || null : null,
      targetType: numeric ? targetType : null,
      freqNum, freqDen, weekdays: freq === 'days' ? days : null,
      color, reminderTime: remind ? reminderTime : null,
    }
  }

  async function save(e: SubmitEvent) {
    e.preventDefault()
    try {
      if (id === null) { await api.createHabit(input()); onChanged(); onClose(); return }
      await api.updateHabit(id, input())
      editing = false
      onChanged()
      load()
    } catch (err) {
      error = (err as Error).message
    }
  }

  async function act(p: Promise<unknown>) {
    try { await p; error = null; onChanged(); load() } catch (e) { error = (e as Error).message }
  }

  async function remove() {
    if (!confirm(`Excluir "${detail?.habit.name}" e todo o histórico? Para só tirar da lista, use Arquivar.`)) return
    await act(api.deleteHabit(id!))
    onClose()
  }

  function tap(m: DayMark) {
    if (!detail || m.future) return
    if (detail.habit.kind === 'numeric') valueFor = m
    else act(cycleMark(detail.habit, m))
  }

  const MONTHS = ['jan', 'fev', 'mar', 'abr', 'mai', 'jun', 'jul', 'ago', 'set', 'out', 'nov', 'dez']
  const signed = (v: number | null) => (v === null ? '–' : v > 0 ? `+${v}%` : `${v}%`)
  const shortDate = (iso: string) => `${Number(iso.slice(8))} ${MONTHS[Number(iso.slice(5, 7)) - 1]}. ${iso.slice(0, 4)}`
  const weeks = $derived.by(() => {
    const out: DayMark[][] = []
    for (let i = 0; i < (detail?.calendar.length ?? 0); i += 7) out.push(detail!.calendar.slice(i, i + 7))
    return out
  })
  function monthLabel(week: DayMark[], i: number): string {
    const first = week.find((m) => m.date.endsWith('-01'))
    if (!first && i > 0) return ''
    const iso = (first ?? week[0]).date
    const m = Number(iso.slice(5, 7))
    return `${MONTHS[m - 1]}.` + (m === 1 || i === 0 ? ` ${iso.slice(0, 4)}` : '')
  }
  const scorePoints = $derived(detail ? (scoreMode === 'week' ? detail.scoreWeeks : detail.scoreMonths) : [])
  const countPoints = $derived(detail ? (countMode === 'week' ? detail.countWeeks : countMode === 'year' ? detail.countYears : detail.countMonths) : [])
  const countMax = $derived(Math.max(1, ...countPoints.map((p) => p.value)))
  const streakMax = $derived(Math.max(1, ...(detail?.streaks.map((r) => r.length) ?? [])))
  const freqMax = $derived(Math.max(1, ...(detail?.frequency.flatMap((c) => c.counts) ?? [])))
  const WD = ['seg', 'ter', 'qua', 'qui', 'sex', 'sáb', 'dom']
</script>

<Modal title={editing ? (id === null ? 'Novo hábito' : 'Editar hábito') : (detail?.habit.name ?? 'Hábito')} {onClose}
  dirty={editing} escape={!valueFor} wide={!editing}>
  {#snippet actions()}
    {#if !editing && detail}<button type="button" class="ghost" onclick={startEdit}>Editar</button>{/if}
  {/snippet}
  {#if editing}
    <form class="mform" onsubmit={save}>
      <label class="label" for="h-name">Nome</label>
      <input id="h-name" bind:this={nameInput} bind:value={name} maxlength="200" />
      {#if error}<p class="error" role="alert">{error}</p>{/if}
      <label class="label" for="h-desc">Pergunta ou nota (opcional)</label>
      <input id="h-desc" bind:value={description} maxlength="500" />

      <span class="label">Tipo</span>
      <div class="seg" role="radiogroup" aria-label="Tipo">
        <button type="button" aria-pressed={kind === 'boolean'} onclick={() => (kind = 'boolean')}>Sim / não</button>
        <button type="button" aria-pressed={kind === 'numeric'} onclick={() => (kind = 'numeric')}>Número</button>
      </div>
      {#if kind === 'numeric'}
        <div class="seg" role="radiogroup" aria-label="Meta">
          <button type="button" aria-pressed={targetType === 'at_least'} onclick={() => (targetType = 'at_least')}>Pelo menos</button>
          <button type="button" aria-pressed={targetType === 'at_most'} onclick={() => (targetType = 'at_most')}>No máximo</button>
        </div>
        <div class="grid2">
          <div><label class="label" for="h-target">Meta</label><input id="h-target" bind:value={target} inputmode="decimal" /></div>
          <div><label class="label" for="h-unit">Unidade</label><input id="h-unit" bind:value={unit} maxlength="30" /></div>
        </div>
      {/if}

      <span class="label">Frequência</span>
      <div class="seg" role="radiogroup" aria-label="Frequência">
        <button type="button" aria-pressed={freq === 'daily'} onclick={() => (freq = 'daily')}>Todo dia</button>
        <button type="button" aria-pressed={freq === 'weekly'} onclick={() => (freq = 'weekly')}>X por semana</button>
        <button type="button" aria-pressed={freq === 'days'} onclick={() => (freq = 'days')}>Dias certos</button>
        {#if freq === 'other'}<button type="button" aria-pressed="true">Outra</button>{/if}
      </div>
      {#if freq === 'weekly'}
        <div class="inline stepper">
          <button type="button" class="ghost" aria-label="Menos uma vez" onclick={() => (times = Math.max(1, times - 1))}>−</button>
          <span>{times} {times === 1 ? 'vez' : 'vezes'} por semana</span>
          <button type="button" class="ghost" aria-label="Mais uma vez" onclick={() => (times = Math.min(6, times + 1))}>+</button>
        </div>
      {:else if freq === 'days'}
        <div class="weekdays">
          {#each WD_NAMES as wd, i}
            <button type="button" aria-label={wd} aria-pressed={(days & (1 << i)) !== 0} onclick={() => (days ^= 1 << i)}>{wd[0].toUpperCase()}</button>
          {/each}
        </div>
      {:else if freq === 'other'}
        <p class="muted small">Do Loop: {other[0]} {other[0] === 1 ? 'vez' : 'vezes'} a cada {other[1]} dias.</p>
      {/if}

      <label class="switch">
        <input type="checkbox" bind:checked={remind} />
        <span>Lembrete<small>{remind ? 'notificação no celular se ainda não marcou' : 'sem notificação'}</small></span>
      </label>
      {#if remind}<input type="time" aria-label="Hora do lembrete" bind:value={reminderTime} />{/if}

      <span class="label">Cor</span>
      <div class="colors">
        {#each COLORS as [hex, label]}
          <button type="button" aria-label={`Cor ${label}`} aria-pressed={color?.toUpperCase() === hex} style={`--c:${hex}`} onclick={() => (color = hex)}></button>
        {/each}
        {#if color && !COLORS.some(([hex]) => hex === color?.toUpperCase())}
          <button type="button" aria-label="Cor do Loop" aria-pressed="true" style={`--c:${color}`}></button>
        {/if}
      </div>

      <footer>
        {#if id !== null}<button type="button" class="danger" onclick={remove}>Excluir</button>{/if}
        <span class="grow"></span>
        <button type="button" class="ghost" onclick={() => (id === null ? onClose() : (editing = false))}>Cancelar</button>
        <button type="submit" class="primary">Salvar</button>
      </footer>
    </form>
  {:else if detail}
    {@const h = detail.habit}
    <div class="mbody habit">
    {#if h.description}<p class="question">{h.description}</p>{/if}
    <p class="muted small">{[h.goalLabel, h.freqLabel].filter(Boolean).join(', ')} · lembrete {h.reminderTime ? `às ${h.reminderTime}` : 'desligado'}{h.archived ? ' · arquivado' : ''}</p>
    {#if error}<p class="error" role="alert">{error}</p>{/if}

    <section class="hsec">
      <h3>Visão geral</h3>
      <div class="overview">
        <svg viewBox="0 0 36 36" class="ring" role="img" aria-label={`Estabilidade ${detail.score}%`}>
          <circle cx="18" cy="18" r="14" />
          <circle cx="18" cy="18" r="14" class="on" stroke-dasharray={`${(detail.score / 100) * 88} 88`} />
        </svg>
        <div><b>{detail.score}%</b><span>Estabilidade</span></div>
        <div><b>{signed(detail.scoreMonth)}</b><span>Mês</span></div>
        <div><b>{signed(detail.scoreYear)}</b><span>Ano</span></div>
        <div><b>{detail.total}</b><span>Total</span></div>
      </div>
      <p class="muted small">Sequência atual: {h.streak} {h.streakUnit} · melhor: {h.bestStreak} {h.bestUnit}</p>
    </section>

    <section class="hsec">
      <div class="sechead"><h3>Estabilidade</h3>
        <select aria-label="Agrupar estabilidade por" bind:value={scoreMode}><option value="week">Semana</option><option value="month">Mês</option></select>
      </div>
      <svg class="chart" viewBox="0 0 300 140" preserveAspectRatio="none" role="img"
        aria-label={'Estabilidade: ' + scorePoints.map((p) => `${p.label} ${p.value}%`).join(', ')}>
        {#each [20, 40, 60, 80, 100] as g}<line x1="0" x2="300" y1={130 - g * 1.2} y2={130 - g * 1.2} />{/each}
        <polyline points={scorePoints.map((p, i) => `${(i + 0.5) * (300 / scorePoints.length)},${130 - p.value * 1.2}`).join(' ')} />
        {#each scorePoints as p, i}<circle cx={(i + 0.5) * (300 / scorePoints.length)} cy={130 - p.value * 1.2} r="3" />{/each}
      </svg>
      <div class="xlabels">{#each scorePoints as p}<span>{p.label}{#if p.year}<br />{p.year}{/if}</span>{/each}</div>
    </section>

    <section class="hsec">
      <div class="sechead"><h3>Histórico</h3>
        <select aria-label="Agrupar histórico por" bind:value={countMode}><option value="week">Semana</option><option value="month">Mês</option><option value="year">Ano</option></select>
      </div>
      <div class="bars" role="img" aria-label={'Histórico: ' + countPoints.map((p) => `${p.label} ${p.value}`).join(', ')}>
        {#each countPoints as p}
          <div class="col"><span class="n">{p.value || ''}</span><span class="b" style={`height:${(p.value / countMax) * 100}%`}></span></div>
        {/each}
      </div>
      <div class="xlabels">{#each countPoints as p}<span>{p.label}{#if p.year && countMode !== 'year'}<br />{p.year}{/if}</span>{/each}</div>
    </section>

    <section class="hsec">
      <h3>Calendário</h3>
      <div class="heat">
        <div class="heatscroll" bind:this={calScroll}>
          {#each weeks as week, wi}
            <div class="wk">
              <span class="ml">{monthLabel(week, wi)}</span>
              {#each week as m (m.date)}
                <button class="hd" class:hit={m.hit} class:skip={m.status === 'skip'}
                  aria-label={`${shortDate(m.date)}: ${markWord(m, h.targetUnit)}`} onclick={() => tap(m)}>{Number(m.date.slice(8))}</button>
              {/each}
            </div>
          {/each}
        </div>
        <div class="wdl"><span></span>{#each WD as w}<span>{w}.</span>{/each}</div>
      </div>
      <p class="muted small">{h.kind === 'numeric' ? 'Clique num dia para anotar a quantidade, pular ou limpar.' : 'Clique num dia para marcar, pular ou limpar.'}</p>
    </section>

    {#if detail.streaks.length}
      <section class="hsec">
        <h3>Sequências mais longas</h3>
        {#each detail.streaks as r}
          <div class="streak">
            <span class="muted">{shortDate(r.start)}</span>
            <span class="sb"><span style={`width:${25 + 75 * (r.length / streakMax)}%; opacity:${0.35 + 0.65 * (r.length / streakMax)}`}>{r.length}</span></span>
            <span class="muted">{shortDate(r.end)}</span>
          </div>
        {/each}
      </section>
    {/if}

    <section class="hsec">
      <h3>Frequência</h3>
      <div class="freq" role="img" aria-label="Frequência por dia da semana nos últimos 12 meses">
        {#each WD as w, wd}
          <div class="frow">
            {#each detail.frequency as c}
              <span class="fc">{#if c.counts[wd]}<i style={`width:${4 + 14 * (c.counts[wd] / freqMax)}px; height:${4 + 14 * (c.counts[wd] / freqMax)}px`}></i>{/if}</span>
            {/each}
            <span class="fl">{w}.</span>
          </div>
        {/each}
        <div class="frow xl">{#each detail.frequency as c}<span class="fc">{c.label}{#if c.year}<br />{c.year}{/if}</span>{/each}<span class="fl"></span></div>
      </div>
    </section>

    <footer>
      <span class="muted small grow">{h.source === 'loop' ? 'Importado do Loop' : ''}</span>
      <button class="ghost" onclick={() => act(api.archiveHabit(h.id, !h.archived))}>{h.archived ? 'Desarquivar' : 'Arquivar'}</button>
    </footer>
    </div>
  {:else}
    <p class="muted">Carregando…</p>
  {/if}
</Modal>

{#if valueFor && detail}
  <HabitValue habit={detail.habit} mark={valueFor} onClose={() => (valueFor = null)} onChanged={() => { onChanged(); load() }} />
{/if}
