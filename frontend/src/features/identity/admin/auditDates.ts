// Días del filtro de la auditoría a instantes: el día empieza a medianoche en la hora de España, con su horario de
// verano (spec frontend/008, criterio 12). La API recibe from incluido y to excluido.
const TIME_ZONE = 'Europe/Madrid'
const parts = new Intl.DateTimeFormat('en-US', {
  timeZone: TIME_ZONE, hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit',
})

// Cuánto va la hora de España por delante de UTC en ese instante, en milisegundos
function offsetAt(instant: number): number {
  const value = Object.fromEntries(parts.formatToParts(new Date(instant)).map(part => [part.type, part.value]))
  const asUtc = Date.UTC(Number(value.year), Number(value.month) - 1, Number(value.day),
    Number(value.hour), Number(value.minute), Number(value.second))
  return asUtc - instant
}

/** Un día AAAA-MM-DD que existe en el calendario. */
export function isDay(value: string): boolean {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false
  const [year, month, day] = value.split('-').map(Number)
  const date = new Date(Date.UTC(year, month - 1, day))
  return date.getUTCFullYear() === year && date.getUTCMonth() === month - 1 && date.getUTCDate() === day
}

/** El instante en que empieza un día (AAAA-MM-DD) en España, más `plusDays` días. */
export function startOfMadridDay(day: string, plusDays = 0): string {
  const [year, month, date] = day.split('-').map(Number)
  const midnightAsUtc = Date.UTC(year, month - 1, date + plusDays)
  const guess = midnightAsUtc - offsetAt(midnightAsUtc)
  return new Date(midnightAsUtc - offsetAt(guess)).toISOString()
}
