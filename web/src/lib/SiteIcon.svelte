<script lang="ts">
  import { faviconUrl } from '../api'

  let { domain, size = 18 }: { domain: string; size?: number } = $props()
  let failed = $state(false)
</script>

{#if !failed}
  <img class="siteicon" src={faviconUrl(domain)} alt="" loading="lazy" width={size} height={size} onerror={() => (failed = true)} />
{:else}
  <span class="siteicon blank" aria-hidden="true" style:width="{size}px" style:height="{size}px" style:font-size="{size * 0.55}px">{domain.slice(0, 1).toUpperCase()}</span>
{/if}
