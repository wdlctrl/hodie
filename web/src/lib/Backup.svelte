<script lang="ts">
  import { backupWhen } from '../format'
  import { api, type BackupStatus, type BackupSummary, type ImportReport, type DeeprImportReport, type LoopImportReport, type OpenReadsImportReport } from '../api'

  let { onClose, onChanged }: { onClose: () => void; onChanged: () => void } = $props()

  type Restore =
    | { kind: 'idle'; note?: string }
    | { kind: 'uploading' }
    | { kind: 'waiting'; summary: BackupSummary | null }
    | { kind: 'running' }
    | { kind: 'done' }

  let restore = $state<Restore>({ kind: 'idle' })
  let auto = $state<BackupStatus | null>(null)
  let autoBusy = $state(false)
  let autoError = $state<string | null>(null)
  api.backup().then((b) => (auto = b)).catch(() => {})

  async function runAuto() {
    autoBusy = true
    autoError = null
    try { auto = await api.backupRun() } catch (e) { autoError = (e as Error).message } finally { autoBusy = false }
  }

  let importing = $state(false)
  let report = $state<ImportReport | null>(null)
  let importError = $state<string | null>(null)

  async function restoreFrom(input: HTMLInputElement) {
    const file = input.files?.[0]
    input.value = ''
    if (!file) return
    restore = { kind: 'uploading' }
    let id: string
    try {
      const res = await api.restoreStart(file)
      id = res.id
      restore = { kind: 'waiting', summary: res.summary }
    } catch (e) {
      restore = { kind: 'idle', note: (e as Error).message }
      return
    }
    while (restore.kind === 'waiting' || restore.kind === 'running') {
      await new Promise((r) => setTimeout(r, 1500))
      const res = await api.restorePoll(id).catch((e: Error) => ({ status: 'failed' as const, error: e.message }))
      if (res.status === 'running') restore = { kind: 'running' }
      else if (res.status === 'done') { restore = { kind: 'done' }; onChanged() }
      else if (res.status === 'denied') restore = { kind: 'idle', note: 'Restauração recusada no celular.' }
      else if (res.status === 'expired') restore = { kind: 'idle', note: 'O pedido expirou. Envie o arquivo de novo.' }
      else if (res.status === 'failed') restore = { kind: 'idle', note: `A restauração falhou: ${res.error ?? 'erro desconhecido'}. Os dados não foram alterados.` }
    }
  }

  async function importFrom(input: HTMLInputElement) {
    const file = input.files?.[0]
    input.value = ''
    if (!file) return
    importing = true
    importError = null
    report = null
    try {
      report = await api.importTasksOrg(file)
      onChanged()
    } catch (e) {
      importError = (e as Error).message
    } finally {
      importing = false
    }
  }

  let loopBusy = $state(false)
  let loopReport = $state<LoopImportReport | null>(null)
  let loopError = $state<string | null>(null)

  async function importLoop(input: HTMLInputElement) {
    const file = input.files?.[0]
    input.value = ''
    if (!file) return
    loopBusy = true
    loopError = null
    loopReport = null
    try {
      loopReport = await api.importLoop(file)
      onChanged()
    } catch (e) {
      loopError = (e as Error).message
    } finally {
      loopBusy = false
    }
  }

  let orBusy = $state(false)
  let orReport = $state<OpenReadsImportReport | null>(null)
  let orError = $state<string | null>(null)

  async function importOpenReads(input: HTMLInputElement) {
    const file = input.files?.[0]
    input.value = ''
    if (!file) return
    orBusy = true
    orError = null
    orReport = null
    try {
      orReport = await api.importOpenReads(file)
      onChanged()
    } catch (e) {
      orError = (e as Error).message
    } finally {
      orBusy = false
    }
  }

  let dpBusy = $state(false)
  let dpReport = $state<DeeprImportReport | null>(null)
  let dpError = $state<string | null>(null)

  async function importDeepr(input: HTMLInputElement) {
    const file = input.files?.[0]
    input.value = ''
    if (!file) return
    dpBusy = true
    dpError = null
    dpReport = null
    try {
      dpReport = await api.importDeepr(file)
      onChanged()
    } catch (e) {
      dpError = (e as Error).message
    } finally {
      dpBusy = false
    }
  }

  const total = (s: BackupSummary) => Object.values(s.counts).reduce((a, b) => a + b, 0)
</script>

<svelte:window onkeydown={(e) => { if (e.key === 'Escape') onClose() }} />

<div class="overlay" role="presentation" onclick={(e) => { if (e.target === e.currentTarget) onClose() }}>
  <div class="dialog" role="dialog" aria-modal="true" aria-labelledby="bk-title">
    <header><h2 id="bk-title">Backup e importação</h2><button class="ghost" aria-label="Fechar" onclick={onClose}>✕</button></header>

    <section>
      <h3>Exportar</h3>
      <p class="muted">Baixa todos os dados (JSON + SQLite + capas) num .zip{auto?.encrypted ? ', cifrado com a chave de recuperação (.zip.age)' : ''}.</p>
      <a class="button" href={api.exportUrl} download onclick={() => setTimeout(() => api.backup().then((b) => (auto = b)).catch(() => {}), 3000)}>Exportar</a>
      {#if auto}<p class="muted small">{auto.lastExportAt ? `Último export: ${backupWhen(auto.lastExportAt)}.` : 'Nenhum export ainda.'}</p>{/if}
    </section>

    <section>
      <h3>Cópia automática</h3>
      {#if !auto}
        <p class="muted">Carregando…</p>
      {:else if !auto.folder}
        <p class="muted">Desligada. Para ligar, escolha a pasta no celular, em Ajustes › backup. Uma cópia por dia, guardando as {auto.keep} últimas; com a pasta sincronizada com o PC (ex.: Syncthing), sempre existe uma cópia fora do celular.</p>
      {:else}
        <p>Pasta <strong>{auto.folder}</strong>{auto.copies !== null ? ` · ${auto.copies} de ${auto.keep} guardadas` : ''}{auto.encrypted ? ' · cifrada' : ''}.</p>
        <p class="muted">{auto.lastAutoAt ? `Última: ${backupWhen(auto.lastAutoAt)}.` : 'Nenhuma ainda.'} Uma por dia, de madrugada (ou quando o app abrir, se passou).</p>
        {#if auto.error}<p class="error" role="alert">Falhou: {auto.error}</p>{/if}
        <button class="button" disabled={autoBusy} onclick={runAuto}>{autoBusy ? 'Copiando…' : 'Fazer agora'}</button>
        {#if autoError}<p class="error" role="alert">{autoError}</p>{/if}
      {/if}
    </section>

    <section>
      <h3>Restaurar</h3>
      <p class="muted">Substitui todos os dados pelos de um .zip (ou .zip.age) exportado. Precisa de aprovação no celular; num backup cifrado, a chave de recuperação é digitada lá.</p>
      {#if restore.kind === 'idle'}
        {#if restore.note}<p role="alert">{restore.note}</p>{/if}
        <label class="button">Escolher backup…
          <input type="file" accept=".zip,.age,application/zip" hidden onchange={(e) => restoreFrom(e.currentTarget)} />
        </label>
      {:else if restore.kind === 'uploading'}
        <p class="muted">Enviando e conferindo o arquivo…</p>
      {:else if restore.kind === 'waiting'}
        {#if restore.summary}
          <p>Backup{restore.summary.exportedAt ? ` de ${restore.summary.exportedAt.slice(0, 16).replace('T', ' ')} (UTC)` : ''} com {total(restore.summary)} registros.</p>
          <p class="muted">Confirme no celular… (expira em 5 minutos)</p>
        {:else}
          <p>Backup criptografado.</p>
          <p class="muted">Digite a chave de recuperação no celular e confirme lá… (expira em 5 minutos). A chave nunca passa pelo navegador.</p>
        {/if}
      {:else if restore.kind === 'running'}
        <p class="muted">Restaurando…</p>
      {:else}
        <p role="status">Backup restaurado.</p>
      {/if}
    </section>

    <section>
      <h3>Importar do Tasks.org</h3>
      <p class="muted">O .json de Configurações → Backups. Pode importar de novo: atualiza o que já veio e não duplica. O que foi apagado no Tasks.org continua aqui.</p>
      <label class="button">{importing ? 'Importando…' : 'Escolher tasks.json…'}
        <input type="file" accept=".json,application/json" hidden disabled={importing} onchange={(e) => importFrom(e.currentTarget)} />
      </label>
      {#if report}
        <p role="status">{report.created} novas, {report.updated} atualizadas ({report.completed} concluídas, {report.subtasks} subtarefas, {report.tags} tags).</p>
      {/if}
      {#if importError}<p class="error" role="alert">{importError}</p>{/if}
    </section>

    <section>
      <h3>Importar do Loop Habit Tracker</h3>
      <p class="muted">O arquivo .db de Configurações → Exportar backup completo. Traz os hábitos e todo o histórico. Pode importar de novo: atualiza pelo hábito do Loop, sem duplicar, e mantém os dias marcados só aqui.</p>
      <label class="button">{loopBusy ? 'Importando…' : 'Escolher backup do Loop…'}
        <input type="file" accept=".db,application/octet-stream,application/x-sqlite3" hidden disabled={loopBusy} onchange={(e) => importLoop(e.currentTarget)} />
      </label>
      {#if loopReport}
        <p role="status">{loopReport.created} novos, {loopReport.updated} atualizados ({loopReport.archived} arquivados), {loopReport.checks} dias marcados.</p>
      {/if}
      {#if loopError}<p class="error" role="alert">{loopError}</p>{/if}
    </section>

    <section>
      <h3>Importar do OpenReads</h3>
      <p class="muted">O .zip de Configurações → Backup → Criar backup. Traz os livros, as datas de leitura, as notas, as tags e as capas. Pode importar de novo: atualiza pelo livro do OpenReads, sem duplicar.</p>
      <label class="button">{orBusy ? 'Importando…' : 'Escolher backup do OpenReads…'}
        <input type="file" accept=".zip,application/zip" hidden disabled={orBusy} onchange={(e) => importOpenReads(e.currentTarget)} />
      </label>
      {#if orReport}
        <p role="status">{orReport.created} novos, {orReport.updated} atualizados, {orReport.covers} capas{orReport.skipped ? ` (${orReport.skipped} ignorados: apagados ou sem título)` : ''}.</p>
      {/if}
      {#if orError}<p class="error" role="alert">{orError}</p>{/if}
    </section>

    <section>
      <h3>Importar do Deepr</h3>
      <p class="muted">O .csv exportado pelo Deepr. Traz os links com nome, notas e tags; o perfil "Testes" vira a tag #testes. Pode importar de novo: atualiza pela URL, sem duplicar.</p>
      <label class="button">{dpBusy ? 'Importando…' : 'Escolher deepr.csv…'}
        <input type="file" accept=".csv,text/csv" hidden disabled={dpBusy} onchange={(e) => importDeepr(e.currentTarget)} />
      </label>
      {#if dpReport}
        <p role="status">{dpReport.created} novos, {dpReport.updated} atualizados{dpReport.skipped ? ` (${dpReport.skipped} linhas sem link)` : ''}.</p>
      {/if}
      {#if dpError}<p class="error" role="alert">{dpError}</p>{/if}
    </section>
  </div>
</div>
