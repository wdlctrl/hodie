<script lang="ts">
  // Tags digitadas, com sugestões das já usadas. Enter, vírgula ou Tab confirmam;
  // Backspace no campo vazio tira a última; ↑/↓ escolhem a sugestão.
  let { value = $bindable([]), suggestions, id }: { value: string[]; suggestions: string[]; id?: string } = $props()

  let text = $state('')
  let focused = $state(false)
  let active = $state(0)
  let input = $state<HTMLInputElement>()
  const lid = `tl${Math.random().toString(36).slice(2, 8)}`

  const norm = (s: string) => s.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase()
  const has = (n: string) => value.some((t) => t.toLowerCase() === n.toLowerCase())
  const query = $derived(norm(text.trim().replace(/^#/, '')))
  const options = $derived.by(() => {
    if (!query) return []
    const pool = [...new Set(suggestions)].filter((s) => !has(s))
    const starts = pool.filter((s) => norm(s).startsWith(query))
    const inside = pool.filter((s) => !norm(s).startsWith(query) && norm(s).includes(query))
    return [...starts, ...inside].slice(0, 8)
  })
  const open = $derived(focused && options.length > 0)
  $effect(() => { void query; active = 0 })

  function add(name: string) {
    const n = name.trim().replace(/^#/, '').replace(/,$/, '').trim()
    // Reaproveita a grafia de uma tag existente ("aleevia" vira "Aleevia").
    const known = suggestions.find((s) => s.toLowerCase() === n.toLowerCase())
    if (n && !has(n)) value = [...value, known ?? n]
    text = ''
  }
  const remove = (name: string) => { value = value.filter((t) => t !== name); input?.focus() }

  function onKey(e: KeyboardEvent) {
    if (e.key === 'ArrowDown' && open) { e.preventDefault(); active = (active + 1) % options.length }
    else if (e.key === 'ArrowUp' && open) { e.preventDefault(); active = (active - 1 + options.length) % options.length }
    else if (e.key === 'Enter' || e.key === ',' || (e.key === 'Tab' && text.trim())) {
      if (!text.trim()) { if (e.key === ',') e.preventDefault(); return }
      e.preventDefault()
      add(open ? options[active] : text)
    } else if (e.key === 'Escape' && open) { e.stopPropagation(); text = '' }
    else if (e.key === 'Backspace' && !text && value.length) value = value.slice(0, -1)
  }
</script>

<!-- svelte-ignore a11y_click_events_have_key_events, a11y_no_static_element_interactions -->
<div class="taginput" class:focus={focused} onclick={() => input?.focus()}>
  {#each value as t (t)}
    <span class="tagpill">#{t}<button type="button" aria-label={`Tirar a tag ${t}`} onclick={(e) => { e.stopPropagation(); remove(t) }}>×</button></span>
  {/each}
  <input {id} bind:this={input} bind:value={text} onkeydown={onKey} autocomplete="off"
    onfocus={() => (focused = true)} onblur={() => { focused = false; if (text.trim()) add(text) }}
    placeholder={value.length ? '' : 'digite uma tag'} role="combobox" aria-expanded={open} aria-controls={lid} aria-autocomplete="list"
    aria-activedescendant={open ? `${lid}-${active}` : undefined} />
  {#if open}
    <ul class="tagmenu" id={lid} role="listbox">
      {#each options as o, i (o)}
        <li id={`${lid}-${i}`} role="option" aria-selected={i === active}
          onmousedown={(e) => { e.preventDefault(); add(o) }} onmouseenter={() => (active = i)}>#{o}</li>
      {/each}
    </ul>
  {/if}
</div>
