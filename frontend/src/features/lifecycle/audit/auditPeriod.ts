import type { GroupBy, Period } from './auditApi'

const madridDay = new Intl.DateTimeFormat('en-CA', { timeZone: 'Europe/Madrid', year: 'numeric', month: '2-digit', day: '2-digit' })
// periodStart es un día sin hora: se escribe en UTC, la zona en la que se lee, para que no cambie de día
const dayLabel = new Intl.DateTimeFormat('es-ES', { timeZone: 'UTC', day: 'numeric', month: 'short', year: 'numeric' })

/** El periodo inicial: 30 días de Madrid, hoy incluido. */
export function lastThirtyDays(now: Date = new Date()): Period {
  const to = madridDay.format(now)
  const [year, month, day] = to.split('-').map(Number)
  const from = new Date(Date.UTC(year, month - 1, day - 29)).toISOString().slice(0, 10)
  return { from, to }
}

export function periodLabel(periodStart: string, groupBy: GroupBy): string {
  const day = dayLabel.format(new Date(periodStart))
  return groupBy === 'WEEK' ? `Semana del ${day}` : day
}
