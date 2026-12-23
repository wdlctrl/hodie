import { test as base, expect, type Page, type Route } from '@playwright/test'
import type { BackupStatus, CalendarInfo, Habit, PlanDay, Task, TaskInput, TaskLists } from '../src/api.ts'

export const TODAY = '2026-12-22'
const YESTERDAY = '2026-12-21'

/** O celular: dados em memória e as rotas que o painel usa. Só o bastante para as telas; as regras têm teste no app. */
export class Phone {
  private nextId = 1
  /** Pedidos que mudam algo, na ordem: "POST /api/tasks/3/done". */
  calls: string[] = []
  /** Rotas que o painel pediu e este celular não conhece. */
  unknown: string[] = []
  paired = true
  /** Respostas trocadas por um teste: caminho → status e corpo. */
  fail = new Map<string, { status: number; error: string }>()
  tasks: Task[] = []
  habits: Habit[] = []
  backup: BackupStatus = { folder: 'Backups/hodie', lastAutoAt: Date.parse('2026-12-22T03:30:00-03:00'), lastExportAt: null, error: null, copies: 3, keep: 7, encrypted: true }
  calendars: CalendarInfo[] = [
    { id: 1, name: 'Pessoal', account: 'eu@exemplo.com', color: '#4285F4', hidden: false },
    { id: 2, name: 'Feriados', account: 'eu@exemplo.com', color: '#0B8043', hidden: false },
  ]
  restore: { status: string; error?: string } = { status: 'pending' }
  plannedAt: number | null = null
  /** Tarefa → início do bloco ('' = hoje sem bloco). */
  placed = new Map<number, string>()
  target = 2

  task(o: Partial<Task> & { title: string }): Task {
    const t: Task = {
      id: this.nextId++, parentId: null, notes: null, dueDate: null, dueTime: null, priority: 0, recurrence: null,
      recurrenceLabel: null, remind: false, completedAt: null, overdue: false, tags: [], subtasks: [], kind: null, client: null,
      later: false, project: null, stageId: null, stages: [], quantity: null, url: null, domain: null, history: [], attachments: [], ...o,
    }
    t.overdue = !!t.dueDate && t.dueDate < TODAY && !t.completedAt
    this.tasks.push(t)
    return t
  }

  habit(o: Partial<Habit> & { name: string }): Habit {
    const day = { date: TODAY, status: null, value: null, hit: false, scheduled: true, future: false } as const
    const h: Habit = {
      id: this.nextId++, description: null, kind: 'boolean', targetValue: null, targetUnit: null, targetType: null, freqNum: 1, freqDen: 1,
      weekdays: null, color: null, reminderTime: null, archived: false, source: null, freqLabel: 'todo dia', goalLabel: null, streak: 0,
      streakText: 'sem sequência', streakUnit: 'dias', bestStreak: 0, bestUnit: 'dias', showToday: true, doneToday: false,
      todayStatus: null, todayValue: null, todayMeta: 'pendente', days: [day], ...o,
    }
    this.habits.push(h)
    return h
  }

  private full(t: Task): Task {
    return { ...t, subtasks: this.tasks.filter((s) => s.parentId === t.id && s.kind !== 'stage'), stages: this.tasks.filter((s) => s.parentId === t.id && s.kind === 'stage') }
  }

  private lists(): TaskLists {
    const top = this.tasks.filter((t) => !t.parentId).map((t) => this.full(t))
    const plain = top.filter((t) => !t.kind)
    const open = plain.filter((t) => !t.completedAt)
    return {
      date: TODAY,
      overdue: open.filter((t) => t.overdue),
      today: plain.filter((t) => t.dueDate === TODAY),
      upcoming: open.filter((t) => t.dueDate && t.dueDate > TODAY),
      backlog: open.filter((t) => !t.dueDate),
      done: plain.filter((t) => t.completedAt),
      projects: top.filter((t) => t.kind === 'project'),
      lists: [],
    }
  }

  private plan(): PlanDay {
    const open = this.tasks.filter((t) => !t.parentId && !t.kind && !t.completedAt)
    const at = (start: string) => open.filter((t) => this.placed.get(t.id) === start)
    return {
      date: TODAY, permission: true, plannedAt: this.plannedAt, routine: ['12:00 almoço'],
      blocks: [
        { start: '09:00', end: '12:00', title: 'Foco', kind: 'work', tag: null, goals: [{ id: 1, name: 'Vídeos', target: this.target, count: 0 }], tasks: at('09:00') },
        { start: '14:00', end: '16:00', title: 'Cliente', kind: 'work', tag: null, goals: [], tasks: at('14:00') },
      ],
      pending: open.filter((t) => t.dueDate && t.dueDate <= TODAY && !this.placed.has(t.id))
        .map((task) => ({ task, group: task.dueDate === YESTERDAY ? 'yesterday' : 'today', wasAt: null, suggest: null })),
      loose: at(''),
    }
  }

  private save(t: Task, i: TaskInput) {
    Object.assign(t, {
      title: i.title, notes: i.notes || null, dueDate: i.dueDate ?? null, dueTime: i.dueTime ?? null, priority: i.priority ?? 0, remind: !!i.remind,
      kind: i.kind === 'task' || !i.kind ? null : i.kind, client: i.client || null, tags: (i.tags ?? []).map((name, id) => ({ id, name, color: null })),
    })
    t.overdue = !!t.dueDate && t.dueDate < TODAY && !t.completedAt
  }

  private answer(method: string, path: string, body: any, name = ''): unknown {
    let m: RegExpMatchArray | null
    const find = (id: string) => this.tasks.find((t) => t.id === Number(id))!
    switch (`${method} ${path}`) {
      case 'GET /api/status': return { app: 'hodie', version: '1', browser: 'Chrome' }
      case 'GET /api/settings/ui': return { accent: 'orange' }
      case 'GET /api/tasks': return this.lists()
      case 'GET /api/tasks/tags': return []
      case 'GET /api/habits': return { date: TODAY, habits: this.habits, archived: [] }
      case 'GET /api/books': return { reading: [], queue: [], finished: [], finishedThisYear: 0, year: 2026 }
      case 'GET /api/links': return { unread: [], archived: [], week: [] }
      case 'GET /api/agenda': return { date: TODAY, permission: true, allDay: [], events: [] }
      case 'GET /api/blocks': return { date: TODAY, permission: true, configured: false, allDay: [], blocks: [], looseTaskIds: [], plannedAt: this.plannedAt }
      case 'GET /api/agenda/calendars': return { permission: true, calendars: this.calendars }
      case 'PUT /api/agenda/calendars':
        this.calendars = this.calendars.map((c) => ({ ...c, hidden: body.hidden.includes(c.id) }))
        return { permission: true, calendars: this.calendars }
      case 'GET /api/blocks/rules': return { permission: true, rules: [
        { key: 'faculdade', name: 'Faculdade', kind: 'study', tag: null, goals: [], seen: 8 },
        { key: 'almoco', name: 'Almoço', kind: 'routine', tag: null, goals: [], seen: 20 },
      ] }
      case 'POST /api/import/deepr': return { created: 5, updated: 2, skipped: 1 }
      case 'GET /api/backup': return this.backup
      case 'POST /api/backup/run': this.backup = { ...this.backup, copies: 4 }; return this.backup
      case 'POST /api/restore': return { id: 'r1', summary: null, encrypted: true }
      case 'GET /api/restore/r1': return this.restore
      case 'POST /api/auth/pair': return { id: 'p1', code: '123456', expiresAt: 0 }
      case 'GET /api/auth/pair/p1': return { status: this.paired ? 'approved' : 'pending' }
      case 'POST /api/tasks': {
        const t = this.task({ title: body.title, parentId: body.parentId ?? null })
        this.save(t, body)
        return this.full(t)
      }
      case 'GET /api/plan': return this.plan()
      case 'POST /api/plan/task':
        if (body.action === 'block') this.placed.set(body.taskId, body.start)
        else if (body.action === 'today') this.placed.set(body.taskId, '')
        else if (body.action === 'unplan') this.placed.delete(body.taskId)
        else find(body.taskId).dueDate = body.action === 'tomorrow' ? '2026-12-23' : null
        return this.plan()
      case 'POST /api/plan/new': this.placed.set(this.task({ title: body.title, dueDate: TODAY }).id, body.start); return this.plan()
      case 'PUT /api/plan/goal': this.target = body.target; return this.plan()
      case 'POST /api/plan/done': this.plannedAt = Date.parse('2026-12-22T07:10:00-03:00'); return this.plan()
    }
    if ((m = path.match(/^\/api\/tasks\/(\d+)\/done$/))) { find(m[1]).completedAt = body.done ? 1 : null; return { task: this.full(find(m[1])), next: null } }
    if ((m = path.match(/^\/api\/tasks\/(\d+)\/attachments$/))) {
      const a = { id: this.nextId++, name, mime: 'application/pdf', size: 1_234_567 }
      find(m[1]).attachments.push(a)
      return a
    }
    if ((m = path.match(/^\/api\/attachments\/(\d+)$/)) && method === 'DELETE') {
      for (const t of this.tasks) t.attachments = t.attachments.filter((a) => a.id !== Number(m![1]))
      return null
    }
    if (path.endsWith('/material')) return { links: [], books: [] }
    if ((m = path.match(/^\/api\/tasks\/(\d+)$/))) {
      if (method === 'PUT') this.save(find(m[1]), body)
      if (method === 'DELETE') { this.tasks = this.tasks.filter((t) => t.id !== Number(m![1])); return null }
      return this.full(find(m[1]))
    }
    if ((m = path.match(/^\/api\/habits\/(\d+)\/checks\//))) {
      const h = this.habits.find((x) => x.id === Number(m![1]))!
      h.doneToday = method === 'PUT'
      return h
    }
    return undefined
  }

  async handle(route: Route) {
    const req = route.request()
    const path = new URL(req.url()).pathname
    const method = req.method()
    if (method !== 'GET') this.calls.push(`${method} ${path}`)
    const bad = this.fail.get(`${method} ${path}`)
    if (bad) return route.fulfill({ status: bad.status, json: { error: bad.error } })
    if (!this.paired && !path.startsWith('/api/auth')) return route.fulfill({ status: 401, json: { error: 'não pareado' } })
    let body: any = null
    try { body = req.postDataJSON() } catch { /* arquivo de backup */ }
    const out = this.answer(method, path, body, new URL(req.url()).searchParams.get('name') ?? '')
    if (out === undefined) { this.unknown.push(`${method} ${path}`); return route.fulfill({ status: 404, json: { error: 'Não encontrado.' } }) }
    if (out === null) return route.fulfill({ status: 204 })
    return route.fulfill({ json: out })
  }
}

/** `phone` já ligado à página, em 22/12/2026 às 10:00. No fim, nenhum erro no console nem rota desconhecida. */
export const test = base.extend<{ phone: Phone; open: () => Promise<Page> }>({
  phone: async ({ page }, use) => {
    const phone = new Phone()
    const errors: string[] = []
    page.on('pageerror', (e) => errors.push(e.message))
    page.on('console', (m) => { if (m.type() === 'error' && !m.text().startsWith('Failed to load resource')) errors.push(m.text()) })
    await page.clock.install({ time: new Date('2026-12-22T10:00:00-03:00') })
    await page.route('**/api/**', (r) => phone.handle(r))
    await use(phone)
    expect(errors, 'erros no console').toEqual([])
    expect(phone.unknown, 'rotas que o celular simulado não conhece').toEqual([])
  },
  open: async ({ page, phone }, use) => {
    void phone
    await use(async () => { await page.goto('/'); return page })
  },
})
export { expect }
