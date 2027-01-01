const counts = new Intl.NumberFormat('es-ES')
const hours = new Intl.NumberFormat('es-ES', { maximumFractionDigits: 1 })

export function formatCount(value: number): string {
  return counts.format(value)
}

/** Horas o, a partir de 48 h, días (spec frontend/021, criterio 10). */
export function formatDuration(value: number): string {
  return value < 48 ? `${hours.format(value)} h` : `${hours.format(value / 24)} días`
}
