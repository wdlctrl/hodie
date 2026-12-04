<script lang="ts">
  import { coverUrl, type Book } from '../api'
  import { initials } from '../format'

  let { book, width = 44 }: { book: Book; width?: number } = $props()

  const COLORS = ['#3B4A6B', '#5B3B5E', '#3B5E54', '#6B5A3B', '#4A3B6B', '#5E3B3B', '#3B5A6B', '#4F5E3B']
  // Mesmo hash do String.hashCode() do Kotlin, para a cor bater com a do app.
  function hash(s: string) {
    let h = 0
    for (let i = 0; i < s.length; i++) h = (Math.imul(31, h) + s.charCodeAt(i)) | 0
    return h
  }
  const url = $derived(coverUrl(book))
  const bg = $derived(COLORS[((hash(book.title) % COLORS.length) + COLORS.length) % COLORS.length])
  let failed = $state(false)
</script>

{#if url && !failed}
  <img class="cover" src={url} alt="" loading="lazy" style:width="{width}px" style:height="{width * 1.5}px" onerror={() => (failed = true)} />
{:else}
  <span class="cover blank" aria-hidden="true" style:width="{width}px" style:height="{width * 1.5}px" style:background={bg}
    style:font-size="{width / 2.6}px">{initials(book.title)}</span>
{/if}
