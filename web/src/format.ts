// Textos de data das listas. Espelha ui/Format.kt do app (só apresentação).
import type { Book, InboxItem, Module, Task } from './api'

const WEEKDAY = ['seg', 'ter', 'qua', 'qui', 'sex', 'sáb', 'dom']
const WEEKDAY_LONG = ['Segunda', 'Terça', 'Quarta', 'Quinta', 'Sexta', 'Sábado', 'Domingo']
const MONTH = ['jan', 'fev', 'mar', 'abr', 'mai', 'jun', 'jul', 'ago', 'set', 'out', 'nov', 'dez']
const MONTH_LONG = ['Janeiro', 'Fevereiro', 'Março', 'Abril', 'Maio', 'Junho', 'Julho', 'Agosto', 'Setembro', 'Outubro', 'Novembro', 'Dezembro']
export const PRIORITY = ['', 'baixa', 'média', 'alta', 'urgente']
export const MODULES: [Module, string][] = [['task', 'Tasks'], ['book', 'Livros'], ['link', 'Links'], ['habit', 'Hábitos'], ['list', 'Listas']]
export const moduleLabel = (m: Module) => MODULES.find(([id]) => id === m)![1]

/** "2026-12-03" → Date local ao meio-dia (sem fuso escorregando). */
export const parseDay = (s: string) => new Date(`${s}T12:00:00`)
const iso = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
export const todayIso = () => iso(new Date())
const weekdayIdx = (d: Date) => (d.getDay() + 6) % 7
const diffDays = (a: string, b: string) => Math.round((parseDay(b).getTime() - parseDay(a).getTime()) / 86_400_000)
const ddmm = (d: Date) => `${String(d.getDate()).padStart(2, '0')}/${String(d.getMonth() + 1).padStart(2, '0')}`

export function day(s: string, today: string): string {
  const d = parseDay(s)
  const diff = diffDays(today, s)
  if (diff === 0) return 'hoje'
  if (diff === 1) return 'amanhã'
  if (diff === -1) return 'ontem'
  if ((diff >= 2 && diff <= 6) || (diff <= -2 && diff >= -6)) return `${WEEKDAY[weekdayIdx(d)]} ${ddmm(d)}`
  if (d.getFullYear() === parseDay(today).getFullYear()) return ddmm(d)
  return `${ddmm(d)}/${d.getFullYear()}`
}

export function taskMeta(t: Task, today: string): string {
  const parts: string[] = []
  if (!t.dueDate) {
    // sem data: nada
  } else if (t.overdue) {
    const n = diffDays(t.dueDate, today)
    parts.push(`atrasada ${n} ${n === 1 ? 'dia' : 'dias'}`)
  } else parts.push(day(t.dueDate, today))
  if (t.dueTime) parts.push(t.dueTime)
  // Repetição e aviso viram ícones (TaskItem).
  return parts.join(' · ')
}

export function upcomingGroup(s: string, today: string): string {
  const d = parseDay(s)
  const diff = diffDays(today, s)
  if (diff === 1) return 'Amanhã'
  if (diff >= 2 && diff <= 6) return `${WEEKDAY_LONG[weekdayIdx(d)]}, ${d.getDate()} ${MONTH[d.getMonth()]}`
  if (diff >= 7 && diff <= 13) return 'Próxima semana'
  if (d.getFullYear() === parseDay(today).getFullYear()) return MONTH_LONG[d.getMonth()]
  return `${MONTH_LONG[d.getMonth()]} de ${d.getFullYear()}`
}

export function doneGroup(ms: number, today: string): string {
  const s = iso(new Date(ms))
  const diff = diffDays(s, today)
  if (diff <= 0) return 'Hoje'
  if (diff === 1) return 'Ontem'
  if (diff < 7) return 'Esta semana'
  const d = parseDay(s)
  if (d.getFullYear() === parseDay(today).getFullYear()) return MONTH_LONG[d.getMonth()]
  return `${MONTH_LONG[d.getMonth()]} de ${d.getFullYear()}`
}

export const doneMeta = (ms: number, today: string) => 'concluída ' + day(iso(new Date(ms)), today)

export function headerWeekday(today: string) {
  const i = weekdayIdx(parseDay(today))
  return WEEKDAY_LONG[i] + (i <= 4 ? '-feira' : '')
}
export function headerDate(today: string) {
  const d = parseDay(today)
  return `${d.getDate()} de ${MONTH_LONG[d.getMonth()].toLowerCase()}`
}
/** "quinta-feira, 3 de dezembro". */
export const longDate = (today: string) => `${headerWeekday(today).toLowerCase()}, ${headerDate(today)}`

export function inboxDetail(item: InboxItem, today: string): string {
  switch (item.module) {
    case 'task': {
      const rec = item.recurrenceLabel ? '↻ ' + item.recurrenceLabel.charAt(0).toLowerCase() + item.recurrenceLabel.slice(1) : null
      return [item.title, item.dueDate ? day(item.dueDate, today) : 'sem data · Backlog', item.dueTime, rec, item.remind ? 'avisa' : null]
        .filter(Boolean).join(' · ')
    }
    case 'book': return item.author ?? 'na fila de leitura'
    case 'habit': return 'novo hábito diário'
    case 'list': return [item.list ?? 'lista padrão', item.title].filter(Boolean).join(' · ')
    default: return item.domain ?? ''
  }
}

export function groupBy<T>(items: T[], key: (t: T) => string): [string, T[]][] {
  const out = new Map<string, T[]>()
  for (const it of items) {
    const k = key(it)
    if (!out.has(k)) out.set(k, [])
    out.get(k)!.push(it)
  }
  return [...out]
}

/** Regra de repetição do editor, ancorada na data da tarefa (igual ao app). */
const RR_DAY = ['MO', 'TU', 'WE', 'TH', 'FR', 'SA', 'SU']
export function repeatRule(mode: string, due: string, custom: string | null): string | null {
  const d = parseDay(due)
  switch (mode) {
    case 'daily': return 'FREQ=DAILY'
    case 'weekly': return `FREQ=WEEKLY;BYDAY=${RR_DAY[weekdayIdx(d)]}`
    case 'monthly': return `FREQ=MONTHLY;BYMONTHDAY=${d.getDate()}`
    case 'custom': return custom
    default: return null
  }
}
export function repeatMode(rule: string | null): string {
  if (!rule) return 'none'
  if (rule === 'FREQ=DAILY') return 'daily'
  if (/^FREQ=WEEKLY(;BYDAY=[A-Z]{2})?$/.test(rule)) return 'weekly'
  if (/^FREQ=MONTHLY(;BYMONTHDAY=\d+)?$/.test(rule)) return 'monthly'
  return 'custom'
}

// ---- hábitos ----
export const WD_SHORT = ['seg', 'ter', 'qua', 'qui', 'sex', 'sáb', 'dom']

/** "qui 3" */
export function dayShort(iso: string): string {
  const d = new Date(iso + 'T12:00:00')
  return `${WD_SHORT[(d.getDay() + 6) % 7]} ${d.getDate()}`
}

/** 8 → "8"; 1.5 → "1,5" */
export function num(v: number): string {
  return Number.isInteger(v) ? String(v) : String(Math.round(v * 100) / 100).replace('.', ',')
}

export function markWord(m: { status: string | null; value: number | null; scheduled: boolean }, unit?: string | null): string {
  if (m.value !== null) return num(m.value) + (unit ? ` ${unit}` : '')
  if (m.status === 'done') return 'feito'
  if (m.status === 'skip') return 'pulado'
  return m.scheduled ? 'vazio' : 'fora da agenda'
}

// ---------- livros (iguais ao Format.kt) ----------

export const BOOK_FORMAT: Record<string, string> = { ebook: 'E-book', paperback: 'Brochura', hardcover: 'Capa dura' }

/** 4.5 → "★★★★½". */
export const stars = (r: number) => '★'.repeat(Math.floor(r)) + (r % 1 >= 0.5 ? '½' : '')

/** dd/mm no ano corrente, dd/mm/aa nos outros. */
export function shortDate(iso: string, today: string): string {
  const dm = `${iso.slice(8, 10)}/${iso.slice(5, 7)}`
  return iso.slice(0, 4) === today.slice(0, 4) ? dm : `${dm}/${iso.slice(2, 4)}`
}

export function bookLine(b: Book, today: string): string {
  switch (b.status) {
    case 'reading': return b.startedDate ? 'começou ' + shortDate(b.startedDate, today) : 'lendo'
    case 'abandoned': return b.finishedDate ? 'abandonado em ' + shortDate(b.finishedDate, today) : 'abandonado'
    case 'finished': {
      const parts = [b.rating ? stars(b.rating) : null, b.finishedDate ? 'terminou ' + shortDate(b.finishedDate, today) : null]
      return parts.filter(Boolean).join(' · ') || 'lido'
    }
    default: return [b.pages ? `${b.pages} páginas` : null, b.publishedYear?.toString() ?? null].filter(Boolean).join(' · ')
  }
}

const SMALL = new Set(['o', 'a', 'os', 'as', 'de', 'da', 'do', 'das', 'dos', 'e', 'the', 'of', 'um', 'uma'])

/** "O Nome do Vento" → "NV". */
export function initials(title: string): string {
  const words = title.split(/[^\p{L}\p{N}]+/u).filter(Boolean)
  const main = words.filter((w) => !SMALL.has(w.toLowerCase()))
  return (main.length ? main : words).slice(0, 2).map((w) => w[0].toUpperCase()).join('') || '?'
}

// ---------- links ----------

/** "hoje", "ontem" ou dd/mm(/aa). */
export function savedLabel(ms: number, today: string): string {
  const d = iso(new Date(ms))
  if (d === today) return 'hoje'
  if (d === iso(new Date(parseDay(today).getTime() - 86_400_000))) return 'ontem'
  return shortDate(d, today)
}

/** "hoje 03:30", "ontem 03:30", "há 5 dias". */
export function backupWhen(ms: number, now = Date.now()): string {
  const d = new Date(ms)
  const start = (x: Date) => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime()
  const days = Math.round((start(new Date(now)) - start(d)) / 86_400_000)
  const hm = `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
  return days <= 0 ? `hoje ${hm}` : days === 1 ? `ontem ${hm}` : `há ${days} dias`
}

/** Dias desde a última cópia (export ou automático); null = nenhuma ainda. */
export function daysWithoutCopy(b: { lastAutoAt: number | null; lastExportAt: number | null }, now = Date.now()): number | null {
  const last = Math.max(b.lastAutoAt ?? 0, b.lastExportAt ?? 0)
  return last ? Math.floor((now - last) / 86_400_000) : null
}

/** "812 B", "34 KB", "1,2 MB". */
export const fileSize = (bytes: number) =>
  bytes < 1_000 ? `${bytes} B` : bytes < 1_000_000 ? `${Math.round(bytes / 1_000)} KB` : `${(bytes / 1_000_000).toFixed(1).replace('.', ',')} MB`
