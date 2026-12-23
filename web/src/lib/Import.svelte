<script lang="ts">
  import { api } from '../api'

  let { onChanged }: { onChanged: () => void } = $props()

  /** De onde dá para importar; `run` envia o arquivo e devolve o resumo do que entrou. */
  const SOURCES: { name: string; note: string; accept: string; run: (f: File) => Promise<string> }[] = [
    {
      name: 'Tasks.org', accept: '.json,application/json',
      note: 'o .json de configurações → backups. o que foi apagado no tasks.org continua aqui.',
      run: async (f) => {
        const r = await api.importTasksOrg(f)
        return `${r.created} novas, ${r.updated} atualizadas (${r.completed} concluídas, ${r.subtasks} subtarefas, ${r.tags} tags).`
      },
    },
    {
      name: 'Loop Habit Tracker', accept: '.db,application/octet-stream,application/x-sqlite3',
      note: 'o .db de configurações → exportar backup completo. traz os hábitos e o histórico, e mantém os dias marcados só aqui.',
      run: async (f) => {
        const r = await api.importLoop(f)
        return `${r.created} novos, ${r.updated} atualizados (${r.archived} arquivados), ${r.checks} dias marcados.`
      },
    },
    {
      name: 'OpenReads', accept: '.zip,application/zip',
      note: 'o .zip de configurações → backup → criar backup. traz os livros, as datas, as notas, as tags e as capas.',
      run: async (f) => {
        const r = await api.importOpenReads(f)
        return `${r.created} novos, ${r.updated} atualizados, ${r.covers} capas${r.skipped ? ` (${r.skipped} ignorados: apagados ou sem título)` : ''}.`
      },
    },
    {
      name: 'Deepr', accept: '.csv,text/csv',
      note: 'o .csv exportado pelo deepr. traz os links com nome, notas e tags; o perfil "Testes" vira a tag #testes.',
      run: async (f) => {
        const r = await api.importDeepr(f)
        return `${r.created} novos, ${r.updated} atualizados${r.skipped ? ` (${r.skipped} linhas sem link)` : ''}.`
      },
    },
  ]
  let state = $state<Record<string, { busy?: boolean; done?: string; error?: string }>>({})

  async function pick(s: (typeof SOURCES)[number], input: HTMLInputElement) {
    const file = input.files?.[0]
    input.value = ''
    if (!file) return
    state[s.name] = { busy: true }
    try {
      state[s.name] = { done: await s.run(file) }
      onChanged()
    } catch (e) {
      state[s.name] = { error: (e as Error).message }
    }
  }
</script>

<section>
  <h3 class="console">importar de outros apps</h3>
  <p class="muted small">pode importar de novo: atualiza o que já veio, sem duplicar.</p>
  {#each SOURCES as s (s.name)}
    {@const st = state[s.name]}
    <div class="setrow">
      <span class="calname"><span>{s.name}</span><small>{s.note}</small>
        {#if st?.done}<span class="small" role="status">{st.done}</span>{/if}
        {#if st?.error}<span class="error small" role="alert">{st.error}</span>{/if}
      </span>
      <label class="cmd accent">{st?.busy ? '[importando…]' : '[escolher arquivo…]'}
        <input class="vh" type="file" accept={s.accept} aria-label={`Importar do ${s.name}`} disabled={st?.busy} onchange={(e) => pick(s, e.currentTarget)} />
      </label>
    </div>
  {/each}
</section>
