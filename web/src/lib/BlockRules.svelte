<script lang="ts">
  import { api, type BlockKind, type BlockRuleView, type BlockSettings, type RuleInput, type Tag } from '../api'

  let { onChanged }: { onChanged?: () => void } = $props()

  const KINDS: { id: BlockKind; label: string; note: string }[] = [
    { id: 'routine', label: 'rotina', note: 'só aparece na linha do dia, em cinza.' },
    { id: 'work', label: 'execução', note: 'mostra as tarefas do contexto e as metas de contagem.' },
    { id: 'study', label: 'estudo', note: 'mostra o que você está lendo e o próximo passo dos projetos e áreas do contexto.' },
    { id: 'plan', label: 'planejar', note: 'a hora de planejar o dia: o celular avisa no início e abre o planejar.' },
  ]
  const GROUPS: { title: string; kinds: BlockKind[] }[] = [
    { title: 'execução', kinds: ['work'] },
    { title: 'especiais', kinds: ['study', 'plan'] },
    { title: 'rotina  ·  só na linha do dia', kinds: ['routine'] },
  ]

  let settings = $state<BlockSettings | null>(null)
  let tags = $state<Tag[]>([])
  let open = $state<string | null>(null)
  let newGoal = $state('')
  let error = $state<string | null>(null)
  api.blockRules().then((s) => (settings = s)).catch((e) => (error = (e as Error).message))
  api.tags().then((t) => (tags = t)).catch(() => {})

  const inputOf = (r: BlockRuleView): RuleInput =>
    ({ name: r.name, kind: r.kind, tag: r.tag?.name ?? null, goals: r.goals.map((g) => ({ id: g.id, name: g.name, target: g.target })) })

  async function save(r: BlockRuleView, input: RuleInput) {
    try {
      settings = await api.setBlockRule(r.key, input)
      error = null
      tags = await api.tags().catch(() => tags)
      onChanged?.()
    } catch (e) { error = (e as Error).message }
  }

  function label(r: BlockRuleView): string {
    if (r.kind === 'study') return `estudo  ·  #${r.tag?.name ?? 'estudos'}`
    if (r.kind !== 'work') return KINDS.find((k) => k.id === r.kind)!.label
    const parts = [r.tag ? `#${r.tag.name}` : null, r.goals.length ? `${r.goals.length} ${r.goals.length === 1 ? 'meta' : 'metas'}` : null].filter(Boolean)
    return parts.length ? parts.join('  ·  ') : 'execução'
  }

  function setTarget(r: BlockRuleView, i: number, target: number) {
    if (target < 1 || target > 99) return
    const input = inputOf(r)
    input.goals[i].target = target
    save(r, input)
  }

  function addGoal(e: SubmitEvent, r: BlockRuleView) {
    e.preventDefault()
    const name = newGoal.trim()
    if (!name) return
    const input = inputOf(r)
    input.goals.push({ name, target: 3 })
    newGoal = ''
    save(r, input)
  }
</script>

<p class="muted small">cada evento da agenda vira um bloco pelo nome. o que não estiver marcado fica como rotina, só na linha do dia. vale para o app e para o painel.</p>
{#if error}<p class="error small" role="alert">{error}</p>{/if}
{#if settings && !settings.permission}
  <p class="muted small">o celular ainda não pode ler o calendário. no app, abra ajustes › calendários e toque em [permitir].</p>
{:else if settings}
  {#if !settings.rules.length}<p class="muted small">nenhum evento com hora nas últimas 4 semanas.</p>{/if}
  <div class="rules">
    {#each GROUPS as grp (grp.title)}
      {@const list = settings.rules.filter((r) => grp.kinds.includes(r.kind))}
      {#if list.length}
        <h4>{grp.title}</h4>
        {#each list as r (r.key)}
          <button class="rulerow" class:routine={r.kind === 'routine'} aria-expanded={open === r.key}
            onclick={() => { open = open === r.key ? null : r.key; newGoal = '' }}>
            <span class="rname"><span>{r.name.toLowerCase()}</span>{#if r.seen}<small>{r.seen}× nas últimas semanas</small>{/if}</span>
            <span class="console">{label(r)}</span>
          </button>
          {#if open === r.key}
            <div class="ruleedit">
              <span class="console">tipo</span>
              <div class="seg" role="group" aria-label="Tipo do bloco">
                {#each KINDS as k (k.id)}
                  <button aria-pressed={r.kind === k.id} onclick={() => save(r, { ...inputOf(r), kind: k.id })}>{k.label}</button>
                {/each}
              </div>
              <p class="muted small">{KINDS.find((k) => k.id === r.kind)!.note}</p>
              {#if r.kind === 'work' || r.kind === 'study'}
                <span class="console">contexto  ·  {r.kind === 'work' ? 'tarefas com esta tag' : 'sem escolha, vale a #estudos'}</span>
                <div class="chips">
                  {#each tags as t (t.id)}
                    <button class="chip" aria-pressed={r.tag?.id === t.id}
                      onclick={() => save(r, { ...inputOf(r), tag: r.tag?.id === t.id ? null : t.name })}>#{t.name}</button>
                  {:else}
                    <p class="muted small">nenhuma tag ainda. crie uma numa tarefa (ex.: #gng).</p>
                  {/each}
                </div>
              {/if}
              {#if r.kind === 'work'}
                <span class="console">metas  ·  contagem por bloco</span>
                {#each r.goals as g, i (g.id)}
                  <div class="goalrow">
                    <span class="gname">{g.name}</span>
                    <button class="cmd" aria-label={`Diminuir alvo de ${g.name}`} onclick={() => setTarget(r, i, g.target - 1)}>[−]</button>
                    <span class="console gcount">{g.target}</span>
                    <button class="cmd" aria-label={`Aumentar alvo de ${g.name}`} onclick={() => setTarget(r, i, g.target + 1)}>[+]</button>
                    <button class="cmd dim" aria-label={`Tirar a meta ${g.name}`}
                      onclick={() => save(r, { ...inputOf(r), goals: inputOf(r).goals.filter((_, j) => j !== i) })}>[tirar]</button>
                  </div>
                {/each}
                <form class="inline" onsubmit={(e) => addGoal(e, r)}>
                  <input bind:value={newGoal} placeholder="nova meta (ex.: fechar cards)" aria-label="Nova meta" />
                  <button type="submit" class="cmd accent">[adicionar]</button>
                </form>
                <p class="muted small">começa com alvo 3; ajuste com [−] e [+].</p>
              {/if}
            </div>
          {/if}
        {/each}
      {/if}
    {/each}
  </div>
{/if}
