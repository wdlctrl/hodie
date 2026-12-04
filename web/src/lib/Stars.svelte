<script lang="ts">
  /** Cinco estrelas com meia. Clicar dá a nota cheia; clicar de novo, a meia. Sem onPick é só leitura. */
  let { rating, onPick }: { rating: number | null; onPick?: (r: number | null) => void } = $props()
  const r = $derived(rating ?? 0)

  function pick(i: number) {
    if (r === i) onPick?.(i - 0.5)
    else if (r === 0.5 && i === 1) onPick?.(null)
    else onPick?.(i)
  }
  const fill = (i: number) => Math.max(0, Math.min(1, r - (i - 1)))
</script>

{#snippet star(f: number)}
  <svg viewBox="0 0 24 24" aria-hidden="true">
    <path class="off" d="M12 2.5l2.9 6.1 6.6.8-4.9 4.6 1.3 6.6L12 17.3l-5.9 3.3 1.3-6.6-4.9-4.6 6.6-.8z" />
    {#if f >= 1}<path class="on" d="M12 2.5l2.9 6.1 6.6.8-4.9 4.6 1.3 6.6L12 17.3l-5.9 3.3 1.3-6.6-4.9-4.6 6.6-.8z" />
    {:else if f > 0}<path class="on half" d="M12 2.5l2.9 6.1 6.6.8-4.9 4.6 1.3 6.6L12 17.3l-5.9 3.3 1.3-6.6-4.9-4.6 6.6-.8z" />{/if}
  </svg>
{/snippet}

{#if onPick}
  <div class="stars" role="group" aria-label="Nota">
    {#each [1, 2, 3, 4, 5] as i}
      <button type="button" aria-label="{i} {i === 1 ? 'estrela' : 'estrelas'}" aria-pressed={r >= i - 0.5} onclick={() => pick(i)}>{@render star(fill(i))}</button>
    {/each}
    <span class="muted small">{rating === null ? 'sem nota' : String(rating).replace('.', ',')}</span>
  </div>
{:else}
  <span class="stars" role="img" aria-label={rating === null ? 'sem nota' : `nota ${String(rating).replace('.', ',')} de 5`}>
    {#each [1, 2, 3, 4, 5] as i}{@render star(fill(i))}{/each}
  </span>
{/if}
