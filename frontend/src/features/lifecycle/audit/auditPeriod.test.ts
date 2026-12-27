import { describe, expect, it } from 'vitest'
import { lastThirtyDays, periodLabel } from './auditPeriod'

describe('lastThirtyDays (spec frontend/021, criterio 15)', () => {
  it('a las 00:30 de Madrid, hoy es el día de Madrid aunque en UTC sea el anterior', () => {
    expect(lastThirtyDays(new Date('2026-12-27T23:30:00Z'))).toEqual({ from: '2026-11-29', to: '2026-12-28' })
  })

  it('cuenta días de calendario al cruzar un cambio de hora', () => {
    expect(lastThirtyDays(new Date('2027-04-10T22:30:00Z'))).toEqual({ from: '2027-03-13', to: '2027-04-11' })
  })
})

describe('periodLabel', () => {
  it('escribe el día sin cambiarlo de zona, y la semana por su primer día', () => {
    expect(periodLabel('2026-12-07', 'DAY')).toBe('7 dic 2026')
    expect(periodLabel('2026-12-07', 'WEEK')).toBe('Semana del 7 dic 2026')
  })
})
