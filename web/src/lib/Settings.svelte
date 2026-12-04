<script lang="ts">
  import { ACCENTS, api, applyAccent, type CalendarInfo, type UiPrefs } from '../api'
  import { enabled, permission, setEnabled, systemSupported } from '../notify'
  import BlockRules from './BlockRules.svelte'

  let { prefs, onClose, onChanged, onAgenda }: {
    prefs: UiPrefs
    onClose: () => void
    onChanged: (p: UiPrefs) => void
    /** A escolha de calendários mudou: a Hoje recarrega a agenda. */
    onAgenda?: () => void
  } = $props()

  let cals = $state<{ permission: boolean; calendars: CalendarInfo[] } | null>(null)
  api.calendars().then((c) => (cals = c)).catch(() => {})
  async function toggleCal(c: CalendarInfo) {
    if (!cals) return
    const hidden = cals.calendars.filter((x) => (x.id === c.id ? !x.hidden : x.hidden)).map((x) => x.id)
    try { cals = await api.setHiddenCalendars(hidden); onAgenda?.() } catch (e) { error = (e as Error).message }
  }
  let error = $state<string | null>(null)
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

<div class="scrim" role="presentation" onclick={onClose}></div>
<div class="dialog settings" role="dialog" aria-modal="true" aria-labelledby="settings-title">
  <header>
    <h2 id="settings-title" class="display">ajustes</h2>
    <button class="cmd" onclick={onClose}>[fechar]</button>
  </header>
  <section>
    <h3 class="console">aparência · cor de destaque</h3>
    <div class="swatches" role="radiogroup" aria-label="Cor de destaque">
      {#each ACCENTS as a (a.id)}
        <button role="radio" aria-checked={prefs.accent === a.id} class="swatch" onclick={() => pick(a.id)}>
          <span class="dot" style:background={a.main}></span>
          <span class="console">{a.label}</span>
        </button>
      {/each}
    </div>
    <p class="muted small">vale para o app e para o painel. o texto sobre o destaque fica sempre preto.</p>
    {#if error}<p class="error small">{error}</p>{/if}
  </section>
  {#if cals}
    <section>
      <h3 class="console">agenda · calendários</h3>
      {#if !cals.permission}
        <p class="muted small">o celular ainda não pode ler o calendário. abra a hoje no app e toque em [permitir].</p>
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
  {/if}
  {#if cals?.permission}
    <section>
      <h3 class="console">agenda · blocos</h3>
      <BlockRules onChanged={onAgenda} />
    </section>
  {/if}
  <section>
    <h3 class="console">notificações · este navegador</h3>
    <button class="cmd" class:accent={notifyOn} role="switch" aria-checked={notifyOn} onclick={toggleNotify}>
      {notifyOn ? '[ligadas]' : '[desligadas]'}
    </button>
    <p class="muted small">{notifyNote}</p>
  </section>
</div>
