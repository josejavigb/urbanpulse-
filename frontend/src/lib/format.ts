const TIME_ZONE = 'Europe/Madrid'
const MINUTE = 60_000
const HOUR = 60 * MINUTE

const dayKey = new Intl.DateTimeFormat('en-CA', { timeZone: TIME_ZONE, year: 'numeric', month: '2-digit', day: '2-digit' })
const fullDate = new Intl.DateTimeFormat('es-ES', { timeZone: TIME_ZONE, day: 'numeric', month: 'short', year: 'numeric' })
const dateAndTime = new Intl.DateTimeFormat('es-ES', { timeZone: TIME_ZONE, dateStyle: 'medium', timeStyle: 'short' })

// Días de calendario entre dos instantes, en hora de Madrid
function calendarDaysBetween(from: Date, to: Date): number {
  const [fy, fm, fd] = dayKey.format(from).split('-').map(Number)
  const [ty, tm, td] = dayKey.format(to).split('-').map(Number)
  return Math.round((Date.UTC(ty, tm - 1, td) - Date.UTC(fy, fm - 1, fd)) / (24 * HOUR))
}

/** "ahora mismo", "hace 5 min", "hace 2 h", "ayer", "hace 3 días" o la fecha, en hora de Madrid. */
export function relativeTime(instant: string | Date, now: Date = new Date()): string {
  const date = typeof instant === 'string' ? new Date(instant) : instant
  const elapsed = now.getTime() - date.getTime()
  if (elapsed < MINUTE) return 'ahora mismo'
  if (elapsed < HOUR) return `hace ${Math.floor(elapsed / MINUTE)} min`
  if (elapsed < 24 * HOUR) return `hace ${Math.floor(elapsed / HOUR)} h`
  const days = calendarDaysBetween(date, now)
  if (days <= 1) return 'ayer'
  if (days < 7) return `hace ${days} días`
  return fullDate.format(date)
}

/** Fecha y hora exactas, en hora de Madrid. */
export function exactDateTime(instant: string): string {
  return dateAndTime.format(new Date(instant))
}

/** Cuántos reportes tiene una incidencia, para el personal (spec frontend/023). */
export function reportsLabel(count: number): string {
  return `${count} ${count === 1 ? 'reporte' : 'reportes'}`
}
