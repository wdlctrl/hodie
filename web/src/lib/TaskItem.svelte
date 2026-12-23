<script lang="ts">
  import type { Task } from '../api'
  import { PRIORITY, doneMeta, taskMeta } from '../format'

  let { task, today, onToggle, onOpen, showTags = true, showProject = true, done = false }: {
    task: Task
    today: string
    onToggle: (id: number, done: boolean) => void
    onOpen?: (t: Task) => void
    showTags?: boolean
    /** Num passo de projeto, mostra "› projeto" (dentro do próprio projeto, não). */
    showProject?: boolean
    done?: boolean
  } = $props()

  let expanded = $state(false)
  const isDone = $derived(task.completedAt !== null)
  const meta = $derived(done && task.completedAt ? doneMeta(task.completedAt, today) : taskMeta(task, today))
  const subsDone = $derived(task.subtasks.filter((s) => s.completedAt !== null).length)
</script>

<div class="task">
  <div class="row">
    <button class="check p{isDone ? 0 : task.priority}" class:on={isDone}
      aria-label={(isDone ? 'Reabrir ' : 'Concluir ') + task.title + (task.priority && !isDone ? `, prioridade ${PRIORITY[task.priority]}` : '')}
      onclick={() => onToggle(task.id, !isDone)}><span></span></button>
    <div class="body">
      {#if onOpen}
        <button class="title link" class:struck={isDone} onclick={() => onOpen(task)}>{task.title}</button>
      {:else}
        <div class="title" class:struck={isDone}>{task.title}</div>
      {/if}
      {#if meta || (showTags && task.tags.length) || (showProject && task.project) || task.attachments.length || (!isDone && (task.recurrence || task.remind))}
        <div class="meta" class:late={task.overdue && !isDone}>
          {#if showProject && task.project}<span class="proj">› {task.project}</span>{/if}
          {#if meta}<span>{meta}</span>{/if}
          {#if !isDone && task.recurrence}
            <svg class="ico" viewBox="0 0 24 24" role="img" aria-label={`repete: ${task.recurrenceLabel ?? ''}`}><title>{task.recurrenceLabel}</title><path d="M20 12a8 8 0 1 1-2.3-5.6M20 4v4h-4" /></svg>
          {/if}
          {#if !isDone && task.remind}
            <svg class="ico" viewBox="0 0 24 24" role="img" aria-label="com aviso"><title>avisa no dia</title><path d="M6 17h12l-1.5-2V10a4.5 4.5 0 0 0-9 0v5zM10.5 20h3" /></svg>
          {/if}
          {#if task.attachments.length}
            <svg class="ico" viewBox="0 0 24 24" role="img" aria-label="com anexo"><title>{task.attachments.map((a) => a.name).join(', ')}</title><path d="M17 7v9.5a5.4 5.4 0 0 1-10.8 0V6.3a3.7 3.7 0 0 1 7.4 0v9.2" /></svg>
          {/if}
          {#if showTags}{#each task.tags as tag (tag.id)}<span class="tag">#{tag.name}</span>{/each}{/if}
        </div>
      {/if}
    </div>
    {#if task.subtasks.length}
      <button class="subs" aria-expanded={expanded}
        aria-label={`${expanded ? 'Esconder' : 'Mostrar'} subtarefas de ${task.title}`}
        onclick={() => (expanded = !expanded)}>{subsDone}/{task.subtasks.length} {expanded ? '▴' : '▾'}</button>
    {/if}
  </div>
  {#if expanded}
    <div class="children">
      {#each task.subtasks as s (s.id)}
        <div class="row small">
          <button class="check sm" class:on={s.completedAt !== null} aria-label={(s.completedAt ? 'Reabrir ' : 'Concluir ') + s.title}
            onclick={() => onToggle(s.id, s.completedAt === null)}><span></span></button>
          <span class:struck={s.completedAt !== null}>{s.title}</span>
        </div>
      {/each}
    </div>
  {/if}
</div>
