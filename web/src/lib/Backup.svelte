<script lang="ts">
  import { backupWhen } from '../format'
  import { api, type BackupStatus, type BackupSummary } from '../api'

  let { onChanged }: { onChanged: () => void } = $props()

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
  api.backup().then((b) => (auto = b)).catch((e) => (autoError = (e as Error).message))

  async function runAuto() {
    autoBusy = true
    autoError = null
    try { auto = await api.backupRun() } catch (e) { autoError = (e as Error).message } finally { autoBusy = false }
  }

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
      else if (res.status === 'denied') restore = { kind: 'idle', note: 'restauração recusada no celular.' }
      else if (res.status === 'expired') restore = { kind: 'idle', note: 'o pedido expirou. envie o arquivo de novo.' }
      else if (res.status === 'failed') restore = { kind: 'idle', note: `a restauração falhou: ${res.error ?? 'erro desconhecido'}. os dados não foram alterados.` }
    }
  }

  const total = (s: BackupSummary) => Object.values(s.counts).reduce((a, b) => a + b, 0)
</script>

<section>
  <h3 class="console">cópia automática · no celular</h3>
  {#if auto?.folder}
    <div class="setrow">
      <span class="calname"><span>{auto.folder}</span>
        <small>{auto.lastAutoAt ? `última ${backupWhen(auto.lastAutoAt)}` : 'nenhuma ainda'}{auto.copies !== null ? `  ·  ${auto.copies} de ${auto.keep} guardadas` : ''}{auto.encrypted ? '  ·  cifrada' : ''}</small></span>
      <button class="cmd accent" disabled={autoBusy} onclick={runAuto}>{autoBusy ? '[copiando…]' : '[fazer agora]'}</button>
    </div>
    {#if auto.error}<p class="error small" role="alert">falhou: {auto.error}</p>{/if}
    <p class="muted small">uma por dia, de madrugada (ou quando o app abrir, se passou).</p>
  {:else if auto}
    <p class="muted small">desligada. para ligar, escolha a pasta no celular, em ajustes › backup. com ela sincronizada com o pc (ex.: syncthing), sempre existe uma cópia fora do celular.</p>
  {:else if !autoError}
    <p class="muted small">carregando…</p>
  {/if}
  {#if autoError}<p class="error small" role="alert">{autoError}</p>{/if}
</section>

<section>
  <h3 class="console">exportar</h3>
  <div class="setrow">
    <span class="calname"><span>baixar todos os dados</span>
      {#if auto}<small>{auto.lastExportAt ? `último ${backupWhen(auto.lastExportAt)}` : 'nenhum export ainda'}</small>{/if}</span>
    <a class="cmd accent" href={api.exportUrl} download onclick={() => setTimeout(() => api.backup().then((b) => (auto = b)).catch(() => {}), 3000)}>[exportar]</a>
  </div>
  <p class="muted small">json, sqlite, capas e anexos num .zip{auto?.encrypted ? ', cifrado com a chave de recuperação (.zip.age)' : ''}.</p>
</section>

<section>
  <h3 class="console">restaurar</h3>
  {#if restore.kind === 'idle'}
    <div class="setrow">
      <span class="calname"><span>trocar todos os dados pelos de um backup</span></span>
      <label class="cmd accent">[escolher backup…]
        <input class="vh" type="file" accept=".zip,.age,application/zip" onchange={(e) => restoreFrom(e.currentTarget)} />
      </label>
    </div>
    {#if restore.note}<p class="small" role="alert">{restore.note}</p>{/if}
  {:else if restore.kind === 'uploading'}
    <p class="muted">enviando e conferindo o arquivo…</p>
  {:else if restore.kind === 'waiting'}
    {#if restore.summary}
      <p>backup{restore.summary.exportedAt ? ` de ${restore.summary.exportedAt.slice(0, 16).replace('T', ' ')} (utc)` : ''} com {total(restore.summary)} registros.</p>
      <p class="muted small">confirme no celular… (expira em 5 minutos)</p>
    {:else}
      <p>backup criptografado.</p>
      <p class="muted small">digite a chave de recuperação no celular e confirme lá… (expira em 5 minutos). a chave nunca passa pelo navegador.</p>
    {/if}
  {:else if restore.kind === 'running'}
    <p class="muted">restaurando…</p>
  {:else}
    <p role="status">backup restaurado.</p>
  {/if}
  <p class="muted small">aceita o .zip ou .zip.age do export. precisa de aprovação no celular.</p>
</section>
