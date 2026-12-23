<script module lang="ts">
  export type SettingsPage = 'aparencia' | 'calendarios' | 'blocos' | 'notificacoes' | 'backup' | 'importar'
</script>

<script lang="ts">
  import { ACCENTS, api, applyAccent, type CalendarInfo, type UiPrefs } from '../api'
  import { enabled, permission, setEnabled, systemSupported } from '../notify'
  import Backup from './Backup.svelte'
  import BlockRules from './BlockRules.svelte'
  import Import from './Import.svelte'

  let { prefs, page = $bindable(), onClose, onChanged, onAgenda, onData }: {
    prefs: UiPrefs
    /** Categoria aberta. */
    page: SettingsPage
    onClose: () => void
    onChanged: (p: UiPrefs) => void
    /** A escolha de calendários mudou: a Hoje recarrega a agenda. */
    onAgenda?: () => void
    /** Restaurou ou importou: o painel recarrega tudo. */
    onData: () => void
  } = $props()

  const PAGES: { id: SettingsPage; label: string }[] = [
    { id: 'aparencia', label: 'aparência' },
    { id: 'calendarios', label: 'calendários' },
    { id: 'blocos', label: 'blocos' },
    { id: 'notificacoes', label: 'notificações' },
    { id: 'backup', label: 'backup' },
    { id: 'importar', label: 'importar' },
  ]
  let error = $state<string | null>(null)
  let cals = $state<{ permission: boolean; calendars: CalendarInfo[] } | null>(null)
  api.calendars().then((c) => (cals = c)).catch((e) => (error = (e as Error).message))
  async function toggleCal(c: CalendarInfo) {
    if (!cals) return
    const hidden = cals.calendars.filter((x) => (x.id === c.id ? !x.hidden : x.hidden)).map((x) => x.id)
    try { cals = await api.setHiddenCalendars(hidden); error = null; onAgenda?.() } catch (e) { error = (e as Error).message }
  }
  let notifyOn = $state(enabled())
  let perm = $state(permission())

  async function toggleNotify() {
    await setEnabled(!notifyOn)
    notifyOn = enabled()
    perm = permission()
  }
  const notifyNote = $derived(
    !notifyOn ? 'os lembretes do celular (avisar no dia e hábitos) também aparecem aqui enquanto o painel estiver aberto.'
    : !systemSupported() ? 'este endereço é http, e o navegador só libera notificação do sistema em https. os lembretes aparecem dentro do painel, com a aba piscando. no chrome dá para liberar em chrome://flags/#unsafely-treat-insecure-origin-as-secure, com o endereço do celular.'
    : perm === 'granted' ? 'notificação do sistema liberada.'
    : perm === 'denied' ? 'o navegador bloqueou as notificações deste site. os lembretes aparecem dentro do painel; para liberar, mude a permissão do site no navegador.'
    : 'aguardando a permissão do navegador. sem ela, os lembretes aparecem dentro do painel.',
  )

  async function pick(id: UiPrefs['accent']) {
    applyAccent(id)
    try {
      onChanged(await api.setUiPrefs({ ...prefs, accent: id }))
      error = null
    } catch (e) {
      applyAccent(prefs.accent)
      error = (e as Error).message
    }
  }
</script>

<svelte:window onkeydown={(e) => { if (e.key === 'Escape') onClose() }} />

<nav class="panorama" aria-label="Ajustes">
  {#each PAGES as p (p.id)}
    <button aria-current={page === p.id ? 'page' : undefined} onclick={() => (page = p.id)}>{p.label}</button>
  {/each}
</nav>
<div class="workspace">
  <main class="setpage">
    {#if error}<p class="error small" role="alert">{error}</p>{/if}
    {#if page === 'aparencia'}
      <section>
        <h3 class="console">cor de destaque</h3>
        <div class="swatches" role="radiogroup" aria-label="Cor de destaque">
          {#each ACCENTS as a (a.id)}
            <button role="radio" aria-checked={prefs.accent === a.id} class="swatch" onclick={() => pick(a.id)}>
              <span class="dot" style:background={a.main}></span>
              <span class="console">{a.label}</span>
            </button>
          {/each}
        </div>
        <p class="muted small">vale para o app e para o painel.</p>
      </section>
    {:else if page === 'calendarios'}
      <section>
        <h3 class="console">calendários na hoje</h3>
        {#if !cals}
          <p class="muted small">carregando…</p>
        {:else if !cals.permission}
          <p class="muted small">o celular ainda não pode ler o calendário. no app, abra ajustes › calendários e toque em [permitir].</p>
        {:else}
          <div class="callist">
            {#each cals.calendars as c (c.id)}
              <button class="calrow" role="switch" aria-checked={!c.hidden} onclick={() => toggleCal(c)}>
                <span class="evdot" style:background={c.color} style:opacity={c.hidden ? 0.35 : 1}></span>
                <span class="calname"><span class:off={c.hidden}>{c.name}</span><small>{c.account}</small></span>
                <span class="console" class:on={!c.hidden}>{c.hidden ? '[fora]' : '[na hoje]'}</span>
              </button>
            {/each}
          </div>
          <p class="muted small">vale para o app e para o painel. só leitura; eventos recusados ficam de fora.</p>
        {/if}
      </section>
    {:else if page === 'blocos'}
      <section>
        <h3 class="console">como cada evento vira bloco</h3>
        <BlockRules onChanged={onAgenda} />
      </section>
    {:else if page === 'notificacoes'}
      <section>
        <h3 class="console">neste navegador</h3>
        <button class="calrow" role="switch" aria-checked={notifyOn} onclick={toggleNotify}>
          <span class="calname">lembretes</span>
          <span class="console" class:on={notifyOn}>{notifyOn ? '[ligados]' : '[desligados]'}</span>
        </button>
        <p class="muted small">{notifyNote}</p>
      </section>
    {/if}
    <!-- Ficam montados: trocar de página não perde uma restauração ou importação em andamento. -->
    <div class="keep" hidden={page !== 'backup'}><Backup onChanged={onData} /></div>
    <div class="keep" hidden={page !== 'importar'}><Import onChanged={onData} /></div>
    <p class="phoneonly">hábitos ocultos, segurança e navegadores pareados ficam em ajustes, no celular.</p>
  </main>
</div>
