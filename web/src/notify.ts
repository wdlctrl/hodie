// Lembretes no navegador: os mesmos do celular ("avisar no dia" das tarefas e o
// lembrete dos hábitos), disparados pelo painel enquanto ele está aberto.
// Notificação do sistema só existe em contexto seguro (https/localhost); o painel
// roda em http na rede local, então o normal é o aviso dentro da própria página.
import type { BlocksDay, Habit, TaskLists } from './api'

export interface Reminder {
  key: string
  title: string
  body: string
  kind: 'task' | 'habit' | 'plan'
  id: number
}

const PREF = 'pos.notify'
const FIRED = 'pos.notified'
/** Até quanto tempo depois da hora o lembrete ainda vale (painel aberto atrasado). */
const GRACE_MIN = 15

export const systemSupported = () => typeof Notification !== 'undefined' && window.isSecureContext
export const enabled = () => localStorage.getItem(PREF) === 'on'
export const permission = (): NotificationPermission | 'unsupported' =>
  systemSupported() ? Notification.permission : 'unsupported'

export async function setEnabled(on: boolean): Promise<void> {
  localStorage.setItem(PREF, on ? 'on' : 'off')
  if (on && systemSupported() && Notification.permission === 'default') await Notification.requestPermission()
}

const minutes = (hhmm: string) => { const [h, m] = hhmm.split(':').map(Number); return h * 60 + m }

/** Lembretes cuja hora chegou há no máximo GRACE_MIN minutos. */
export function dueNow(lists: TaskLists | null, habits: Habit[], today: string, now = new Date(), blocks: BlocksDay | null = null): Reminder[] {
  const nowMin = now.getHours() * 60 + now.getMinutes()
  const inWindow = (hhmm: string) => { const d = nowMin - minutes(hhmm); return d >= 0 && d <= GRACE_MIN }
  const out: Reminder[] = []
  for (const t of lists?.today ?? []) {
    if (!t.remind || t.completedAt !== null || t.dueDate !== today) continue
    const at = t.dueTime ?? '09:00'
    if (inWindow(at)) out.push({ key: `t${t.id}@${today}`, kind: 'task', id: t.id, title: t.title, body: t.dueTime ? `hoje às ${t.dueTime}` : 'para hoje' })
  }
  for (const h of habits) {
    if (!h.reminderTime || h.archived || !h.showToday || h.doneToday || h.todayStatus !== null) continue
    if (inWindow(h.reminderTime)) out.push({
      key: `h${h.id}@${today}`, kind: 'habit', id: h.id,
      // Oculto: o nome não aparece, como no celular.
      title: h.hidden ? 'Lembrete de hábito' : h.name,
      body: h.hidden ? 'Ainda não marcado hoje' : h.description ?? 'Ainda não marcado hoje',
    })
  }
  // Bloco "planejar" começando e o dia ainda sem plano.
  const plan = blocks?.date === today && !blocks.plannedAt ? blocks.blocks.find((b) => b.kind === 'plan') : undefined
  if (plan && inWindow(plan.start)) out.push({ key: `plan@${today}`, kind: 'plan', id: 0, title: 'Planejar o dia', body: 'Hora de distribuir as tarefas pelos blocos.' })
  return out
}

/** Marca como disparado e devolve só os que ainda não tinham saído hoje. */
export function takeNew(list: Reminder[], today: string): Reminder[] {
  let fired: { date: string; keys: string[] }
  try { fired = JSON.parse(localStorage.getItem(FIRED) ?? '') } catch { fired = { date: today, keys: [] } }
  if (fired?.date !== today) fired = { date: today, keys: [] }
  const fresh = list.filter((r) => !fired.keys.includes(r.key))
  if (fresh.length) localStorage.setItem(FIRED, JSON.stringify({ date: today, keys: [...fired.keys, ...fresh.map((r) => r.key)] }))
  return fresh
}

/** Mostra pelo sistema; devolve false se não deu (aí o painel mostra por dentro). */
export function showSystem(r: Reminder, onClick: () => void): boolean {
  if (!systemSupported() || Notification.permission !== 'granted') return false
  const n = new Notification(r.title, { body: r.body, tag: r.key, icon: '/favicon.svg' })
  n.onclick = () => { window.focus(); onClick(); n.close() }
  return true
}
