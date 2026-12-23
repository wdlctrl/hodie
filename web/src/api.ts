// Cliente da API do celular. Sem regra de negócio aqui (PLANO.md 2.3).

export type PairStatus = 'pending' | 'approved' | 'denied' | 'expired'

export interface Status {
  app: string
  version: string
  browser: string
}

export type RestoreStatus = 'pending' | 'running' | 'done' | 'denied' | 'failed' | 'expired'

export interface BackupSummary {
  exportedAt: string | null
  schemaVersion: number
  counts: Record<string, number>
}

export class Unauthorized extends Error {
  constructor() {
    super('O celular recusou o acesso (401).')
  }
}

async function json<T>(res: Response): Promise<T> {
  if (res.status === 401) throw new Unauthorized()
  if (!res.ok) {
    const body = await res.json().catch(() => ({}))
    throw new Error(body.error ?? `HTTP ${res.status}`)
  }
  return res.json() as Promise<T>
}

export interface Tag {
  id: number
  name: string
  color: string | null
}

export interface Task {
  id: number
  parentId: number | null
  title: string
  notes: string | null
  dueDate: string | null
  dueTime: string | null
  priority: number
  recurrence: string | null
  recurrenceLabel: string | null
  remind: boolean
  completedAt: number | null
  overdue: boolean
  tags: Tag[]
  subtasks: Task[]
  /** 'project' ou 'area' num projeto, 'stage' numa etapa, 'list' numa lista; null numa tarefa. */
  kind: ProjectKind | 'stage' | 'list' | null
  client: string | null
  later: boolean
  /** Num passo de projeto, o título do projeto. */
  project: string | null
  /** Num passo, a etapa em que ele está (null = antes da primeira). */
  stageId: number | null
  /** Num projeto, as etapas na ordem. */
  stages: Task[]
  /** Item de lista. */
  quantity: string | null
  url: string | null
  domain: string | null
  /** Numa lista, os itens já usados que estão fora dela (sugestões). */
  history: Task[]
  attachments: Attachment[]
}

/** Arquivo anexado; [size] em bytes. */
export interface Attachment { id: number; name: string; mime: string; size: number }

/** O mesmo limite do app (AttachmentRepository.MAX_BYTES). */
export const MAX_ATTACHMENT = 25_000_000

export const attachmentUrl = (a: Attachment) => `/api/attachments/${a.id}`

export type ProjectKind = 'project' | 'area'

export interface TaskLists {
  date: string
  overdue: Task[]
  today: Task[]
  upcoming: Task[]
  backlog: Task[]
  done: Task[]
  /** Projetos e áreas (abertos e concluídos), com os passos em subtasks. */
  projects: Task[]
  /** Listas de compras: itens em subtasks (marcados no fim), sugestões em history. */
  lists: Task[]
}

export interface TaskInput {
  title: string
  notes?: string | null
  dueDate?: string | null
  dueTime?: string | null
  priority?: number
  recurrence?: string | null
  remind?: boolean
  tags?: string[]
  parentId?: number | null
  /** 'task', 'project' ou 'area'; sem o campo, não muda. */
  kind?: 'task' | ProjectKind | 'stage' | 'list'
  /** Sem o campo, não muda; '' apaga. */
  client?: string
  later?: boolean
  /** Passo novo: entra no fim desta etapa. */
  stageId?: number | null
}

export interface Material { links: LinkItem[]; books: Book[] }

export type Module = 'task' | 'book' | 'habit' | 'link' | 'list'

export interface InboxItem {
  module: Module
  title: string
  dueDate: string | null
  dueTime: string | null
  author: string | null
  url: string | null
  domain: string | null
  recurrenceLabel: string | null
  remind: boolean
  /** Lista que recebe os itens; null na prévia = a padrão. */
  list: string | null
}

export interface CaptureResult {
  captureId: number
  targetId: number
  item: InboxItem
}

export interface ImportReport {
  created: number
  updated: number
  subtasks: number
  completed: number
  tags: number
}

export interface AgendaEvent {
  id: number
  calendarId: number
  title: string
  location: string | null
  color: string
  start: string | null
  end: string | null
  /** past · now · next · later · allday */
  state: 'past' | 'now' | 'next' | 'later' | 'allday'
  minutes: number
}

export interface AgendaDay {
  date: string
  /** false: o celular ainda não tem permissão de ler o calendário. */
  permission: boolean
  allDay: AgendaEvent[]
  events: AgendaEvent[]
}

export type BlockKind = 'routine' | 'work' | 'study' | 'plan'

export interface BlockGoalDay { id: number; name: string; target: number; count: number }

export interface DayBlock {
  eventId: number
  title: string
  color: string
  start: string
  end: string
  state: 'past' | 'now' | 'next' | 'later'
  minutes: number
  key: string
  kind: BlockKind
  tag: Tag | null
  goals: BlockGoalDay[]
  /** Tarefas de hoje e atrasadas do contexto que caem neste bloco. */
  taskIds: number[]
  /** No estudo: o próximo passo sem data dos projetos e áreas do contexto. */
  steps: Task[]
}

export interface BlocksDay {
  date: string
  permission: boolean
  /** Há pelo menos um bloco que não é rotina: a Hoje mostra os blocos. */
  configured: boolean
  allDay: AgendaEvent[]
  blocks: DayBlock[]
  looseTaskIds: number[]
  /** Quando o dia foi planejado (ms); null = ainda não. */
  plannedAt: number | null
}

export interface PlanBlock { start: string; end: string; title: string; kind: BlockKind; tag: Tag | null; goals: BlockGoalDay[]; tasks: Task[] }
export interface PlanItem {
  task: Task
  /** yesterday · today · context */
  group: 'yesterday' | 'today' | 'context'
  /** De ontem: "17:30", ou "" se estava sem bloco. */
  wasAt: string | null
  suggest: string | null
}
export interface PlanDay { date: string; permission: boolean; plannedAt: number | null; blocks: PlanBlock[]; routine: string[]; pending: PlanItem[]; loose: Task[] }
export type PlanAction = 'block' | 'today' | 'tomorrow' | 'backlog' | 'unplan'

export interface GoalView { id: number; name: string; target: number }
export interface BlockRuleView { key: string; name: string; kind: BlockKind; tag: Tag | null; goals: GoalView[]; seen: number }
export interface BlockSettings { permission: boolean; rules: BlockRuleView[] }
export interface RuleInput { name: string; kind: BlockKind; tag: string | null; goals: { id?: number | null; name: string; target: number }[] }

export interface CalendarInfo {
  id: number
  name: string
  account: string
  color: string
  hidden: boolean
}

export interface DayMark {
  date: string
  status: 'done' | 'skip' | null
  value: number | null
  hit: boolean
  scheduled: boolean
  future: boolean
}

export interface Habit {
  hidden?: boolean
  id: number
  name: string
  description: string | null
  kind: 'boolean' | 'numeric'
  targetValue: number | null
  targetUnit: string | null
  targetType: 'at_least' | 'at_most' | null
  freqNum: number
  freqDen: number
  weekdays: number | null
  color: string | null
  reminderTime: string | null
  archived: boolean
  source: string | null
  freqLabel: string
  goalLabel: string | null
  streak: number
  streakText: string
  streakUnit: string
  bestStreak: number
  bestUnit: string
  showToday: boolean
  doneToday: boolean
  todayStatus: string | null
  todayValue: number | null
  todayMeta: string
  days: DayMark[]
}

export interface HabitBoard {
  date: string
  habits: Habit[]
  archived: Habit[]
}

export interface ChartPoint {
  label: string
  value: number
  year: string | null
}

export interface HabitDetail {
  habit: Habit
  score: number
  scoreMonth: number | null
  scoreYear: number | null
  total: number
  scoreWeeks: ChartPoint[]
  scoreMonths: ChartPoint[]
  countWeeks: ChartPoint[]
  countMonths: ChartPoint[]
  countYears: ChartPoint[]
  calendar: DayMark[]
  streaks: { start: string; end: string; length: number }[]
  frequency: { label: string; year: string | null; counts: number[] }[]
}

export interface HabitInput {
  name: string
  description: string | null
  kind: 'boolean' | 'numeric'
  targetValue: number | null
  targetUnit: string | null
  targetType: 'at_least' | 'at_most' | null
  freqNum: number
  freqDen: number
  weekdays: number | null
  color: string | null
  reminderTime: string | null
}

export interface LoopImportReport {
  created: number
  updated: number
  archived: number
  checks: number
  skipped: number
}

export type BookStatus = 'reading' | 'queue' | 'finished' | 'abandoned'

export interface Book {
  id: number
  title: string
  subtitle: string | null
  author: string | null
  isbn: string | null
  format: 'ebook' | 'paperback' | 'hardcover' | null
  publishedYear: number | null
  pages: number | null
  status: BookStatus
  rating: number | null
  startedDate: string | null
  finishedDate: string | null
  notes: string | null
  /** Muda quando a capa muda; null = sem capa. */
  coverVersion: number | null
  tags: Tag[]
  source: string | null
}

export interface BookShelf {
  reading: Book[]
  queue: Book[]
  finished: Book[]
  finishedThisYear: number
  year: number
}

export interface BookInput {
  title: string
  subtitle: string | null
  author: string | null
  isbn: string | null
  format: Book['format']
  publishedYear: number | null
  pages: number | null
  status: BookStatus
  rating: number | null
  startedDate: string | null
  finishedDate: string | null
  notes: string | null
  tags: string[]
}

export interface OpenReadsImportReport {
  created: number
  updated: number
  covers: number
  skipped: number
}

export interface LinkItem {
  id: number
  url: string
  title: string | null
  domain: string
  description: string | null
  status: 'unread' | 'archived'
  archivedAt: number | null
  createdAt: number
  tags: Tag[]
  source: string | null
  /** app · web · share (Inbox), deepr (importado) ou null. */
  origin: string | null
}

export interface LinkBoard {
  unread: LinkItem[]
  archived: LinkItem[]
  week: LinkItem[]
}

export interface LinkInput {
  url: string
  title: string | null
  description: string | null
  status: LinkItem['status']
  tags: string[]
}

export interface DeeprImportReport {
  created: number
  updated: number
  skipped: number
}

export const faviconUrl = (domain: string) => `/api/favicons/${encodeURIComponent(domain)}`

export const coverUrl = (b: Book) => (b.coverVersion === null ? null : `/api/books/${b.id}/cover?v=${b.coverVersion}`)

function send<T>(method: string, url: string, body?: unknown): Promise<T> {
  return fetch(url, {
    method,
    headers: body === undefined ? undefined : { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  }).then((r) => (r.status === 204 ? (undefined as T) : json<T>(r)))
}

export type UiPrefs = { accent: AccentId }
export type AccentId = 'orange' | 'emerald' | 'cyan' | 'violet' | 'pink'

/** As 5 cores de destaque do akoue: principal e clara. */
export const ACCENTS: { id: AccentId; label: string; main: string; light: string }[] = [
  { id: 'orange', label: 'laranja', main: '#FF5500', light: '#FF7733' },
  { id: 'emerald', label: 'esmeralda', main: '#10B981', light: '#34D399' },
  { id: 'cyan', label: 'ciano', main: '#06B6D4', light: '#22D3EE' },
  { id: 'violet', label: 'violeta', main: '#8B5CF6', light: '#A78BFA' },
  { id: 'pink', label: 'rosa', main: '#EC4899', light: '#F472B6' },
]

/** Aplica a cor de destaque nas variáveis do CSS. */
export function applyAccent(id: string) {
  const a = ACCENTS.find((x) => x.id === id) ?? ACCENTS[0]
  document.documentElement.style.setProperty('--accent', a.main)
  document.documentElement.style.setProperty('--accent-light', a.light)
}

/** Backup automático (pasta escolhida no celular) e último export. Datas em ms. */
export type BackupStatus = {
  folder: string | null
  lastAutoAt: number | null
  lastExportAt: number | null
  error: string | null
  copies: number | null
  keep: number
  /** Export e cópia automática saem cifrados (.zip.age) com a chave de recuperação. */
  encrypted: boolean
}

export const api = {
  uiPrefs: () => fetch('/api/settings/ui').then((r) => json<UiPrefs>(r)),
  setUiPrefs: (p: UiPrefs) => send<UiPrefs>('PUT', '/api/settings/ui', p),
  status: () => fetch('/api/status').then((r) => json<Status>(r)),
  pairStart: () =>
    fetch('/api/auth/pair', { method: 'POST' }).then((r) =>
      json<{ id: string; code: string; expiresAt: number }>(r),
    ),
  pairPoll: (id: string) =>
    fetch(`/api/auth/pair/${encodeURIComponent(id)}`).then((r) => json<{ status: PairStatus }>(r)),
  exportUrl: '/api/export',
  backup: () => send<BackupStatus>('GET', '/api/backup'),
  backupRun: () => send<BackupStatus>('POST', '/api/backup/run'),
  restoreStart: (file: File) =>
    fetch('/api/restore', { method: 'POST', headers: { 'Content-Type': 'application/zip' }, body: file }).then((r) =>
      json<{ id: string; summary: BackupSummary | null; encrypted: boolean }>(r),
    ),
  restorePoll: (id: string) =>
    fetch(`/api/restore/${encodeURIComponent(id)}`).then((r) =>
      json<{ status: RestoreStatus; error?: string | null }>(r),
    ),

  today: () => send<{ date: string; overdue: Task[]; today: Task[]; habits: Habit[]; reading: Book[]; links: LinkItem[] }>('GET', '/api/today'),
  tasks: () => send<TaskLists>('GET', '/api/tasks'),
  agenda: () => send<AgendaDay>('GET', '/api/agenda'),
  calendars: () => send<{ permission: boolean; calendars: CalendarInfo[] }>('GET', '/api/agenda/calendars'),
  setHiddenCalendars: (hidden: number[]) =>
    send<{ permission: boolean; calendars: CalendarInfo[] }>('PUT', '/api/agenda/calendars', { hidden }),
  blocks: () => send<BlocksDay>('GET', '/api/blocks'),
  bumpGoal: (goalId: number, start: string, delta: number) => send<BlocksDay>('POST', '/api/blocks/goal', { goalId, start, delta }),
  plan: () => send<PlanDay>('GET', '/api/plan'),
  planTask: (taskId: number, action: PlanAction, start: string | null = null) => send<PlanDay>('POST', '/api/plan/task', { taskId, action, start }),
  planNew: (title: string, start: string) => send<PlanDay>('POST', '/api/plan/new', { title, start }),
  planGoal: (goalId: number, start: string, target: number) => send<PlanDay>('PUT', '/api/plan/goal', { goalId, start, target }),
  planDone: (planned = true) => send<PlanDay>('POST', '/api/plan/done', { planned }),
  blockRules: () => send<BlockSettings>('GET', '/api/blocks/rules'),
  setBlockRule: (key: string, rule: RuleInput) => send<BlockSettings>('PUT', `/api/blocks/rules/${encodeURIComponent(key)}`, rule),
  tags: () => send<Tag[]>('GET', '/api/tasks/tags'),
  task: (id: number) => send<Task>('GET', `/api/tasks/${id}`),
  createTask: (t: TaskInput) => send<Task>('POST', '/api/tasks', t),
  updateTask: (id: number, t: TaskInput) => send<Task>('PUT', `/api/tasks/${id}`, t),
  setDone: (id: number, done: boolean) =>
    send<{ task: Task; next: Task | null }>('POST', `/api/tasks/${id}/done`, { done }),
  setLater: (id: number, later: boolean) => send<Task>('POST', `/api/tasks/${id}/later`, { later }),
  deleteTask: (id: number) => send<void>('DELETE', `/api/tasks/${id}`),
  attach: (id: number, file: File) =>
    fetch(`/api/tasks/${id}/attachments?name=${encodeURIComponent(file.name)}`, {
      method: 'POST', headers: { 'Content-Type': file.type || 'application/octet-stream' }, body: file,
    }).then((r) => json<Attachment>(r)),
  detach: (attachmentId: number) => send<void>('DELETE', `/api/attachments/${attachmentId}`),
  moveTask: (id: number, delta: number) => send<TaskLists>('POST', `/api/tasks/${id}/move`, { delta }),
  addToList: (id: number, text: string) => send<Task>('POST', `/api/lists/${id}/items`, { text }),
  clearBought: (id: number) => send<Task>('POST', `/api/lists/${id}/clear`),
  editItem: (id: number, i: { name: string; quantity: string | null; url: string | null }) => send<Task>('PUT', `/api/lists/items/${id}`, i),
  setOnList: (id: number, on: boolean) => send<Task>('POST', `/api/lists/items/${id}/onlist`, { on }),
  material: (id: number) => send<Material>('GET', `/api/tasks/${id}/material`),
  linkMaterial: (id: number, r: { linkId?: number; url?: string }) => send<Material>('POST', `/api/tasks/${id}/material/links`, r),
  unlinkMaterial: (id: number, linkId: number) => send<Material>('DELETE', `/api/tasks/${id}/material/links/${linkId}`),
  bookMaterial: (id: number, bookId: number) => send<Material>('POST', `/api/tasks/${id}/material/books`, { bookId }),
  unbookMaterial: (id: number, bookId: number) => send<Material>('DELETE', `/api/tasks/${id}/material/books/${bookId}`),
  inboxPreview: (text: string) =>
    send<InboxItem | undefined>('GET', `/api/inbox/preview?text=${encodeURIComponent(text)}`),
  capture: (text: string) => send<CaptureResult>('POST', '/api/inbox', { text }),
  moveCapture: (id: number, module: Module) => send<CaptureResult>('POST', `/api/inbox/${id}/move`, { module }),
  undoCapture: (id: number) => send<void>('DELETE', `/api/inbox/${id}`),
  habits: () => send<HabitBoard>('GET', '/api/habits'),
  habit: (id: number) => send<HabitDetail>('GET', `/api/habits/${id}`),
  createHabit: (h: HabitInput) => send<Habit>('POST', '/api/habits', h),
  updateHabit: (id: number, h: HabitInput) => send<Habit>('PUT', `/api/habits/${id}`, h),
  archiveHabit: (id: number, archived: boolean) => send<Habit>('POST', `/api/habits/${id}/archive`, { archived }),
  deleteHabit: (id: number) => send<void>('DELETE', `/api/habits/${id}`),
  markHabit: (id: number, date: string, status: 'done' | 'skip', value: number | null = null) =>
    send<Habit>('PUT', `/api/habits/${id}/checks/${date}`, { status, value }),
  clearHabit: (id: number, date: string) => send<Habit>('DELETE', `/api/habits/${id}/checks/${date}`),
  books: () => send<BookShelf>('GET', '/api/books'),
  bookTags: () => send<Tag[]>('GET', '/api/books/tags'),
  book: (id: number) => send<Book>('GET', `/api/books/${id}`),
  createBook: (b: BookInput) => send<Book>('POST', '/api/books', b),
  updateBook: (id: number, b: BookInput) => send<Book>('PUT', `/api/books/${id}`, b),
  deleteBook: (id: number) => send<void>('DELETE', `/api/books/${id}`),
  setBookStatus: (id: number, status: BookStatus) => send<Book>('POST', `/api/books/${id}/status`, { status }),
  rateBook: (id: number, rating: number | null) => send<Book>('PUT', `/api/books/${id}/rating`, { rating }),
  setBookCover: (id: number, file: Blob) =>
    fetch(`/api/books/${id}/cover`, { method: 'PUT', headers: { 'Content-Type': 'application/octet-stream' }, body: file }).then(
      (r) => json<Book>(r),
    ),
  removeBookCover: (id: number) => send<Book>('DELETE', `/api/books/${id}/cover`),
  links: () => send<LinkBoard>('GET', '/api/links'),
  linkTags: () => send<Tag[]>('GET', '/api/links/tags'),
  link: (id: number) => send<LinkItem>('GET', `/api/links/${id}`),
  createLink: (l: LinkInput) => send<LinkItem>('POST', '/api/links', l),
  updateLink: (id: number, l: LinkInput) => send<LinkItem>('PUT', `/api/links/${id}`, l),
  archiveLink: (id: number, archived: boolean) => send<LinkItem>('POST', `/api/links/${id}/archive`, { archived }),
  deleteLink: (id: number) => send<void>('DELETE', `/api/links/${id}`),
  importDeepr: (file: File) =>
    fetch('/api/import/deepr', { method: 'POST', headers: { 'Content-Type': 'text/csv' }, body: file }).then(
      (r) => json<DeeprImportReport>(r),
    ),
  importOpenReads: (file: File) =>
    fetch('/api/import/openreads', { method: 'POST', headers: { 'Content-Type': 'application/zip' }, body: file }).then(
      (r) => json<OpenReadsImportReport>(r),
    ),
  importLoop: (file: File) =>
    fetch('/api/import/loop', { method: 'POST', headers: { 'Content-Type': 'application/octet-stream' }, body: file }).then(
      (r) => json<LoopImportReport>(r),
    ),
  importTasksOrg: (file: File) =>
    fetch('/api/import/tasks-org', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: file }).then(
      (r) => json<ImportReport>(r),
    ),
}

/** Toque num dia booleano: vazio → feito → pulado → vazio. */
export function cycleMark(h: Habit, m: DayMark): Promise<Habit> {
  if (m.status === null) return api.markHabit(h.id, m.date, 'done')
  if (m.status === 'done') return api.markHabit(h.id, m.date, 'skip')
  return api.clearHabit(h.id, m.date)
}
