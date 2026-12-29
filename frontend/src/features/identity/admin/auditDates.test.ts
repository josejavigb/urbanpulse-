import { describe, expect, it } from 'vitest'
import { isDay, startOfMadridDay } from './auditDates'

describe('startOfMadridDay (spec frontend/008, criterio 12)', () => {
  it('en invierno, la medianoche de España es a las 23:00 UTC del día anterior', () => {
    expect(startOfMadridDay('2026-11-06')).toBe('2026-11-05T23:00:00.000Z')
  })

  it('en verano, a las 22:00 UTC', () => {
    expect(startOfMadridDay('2026-07-01')).toBe('2026-06-30T22:00:00.000Z')
  })

  it('suma días, también al cambiar de mes y de horario', () => {
    expect(startOfMadridDay('2026-10-31', 1)).toBe('2026-10-31T23:00:00.000Z')
    expect(startOfMadridDay('2026-10-24', 1)).toBe('2026-10-24T22:00:00.000Z')
  })
})

describe('isDay (spec frontend/022)', () => {
  it('acepta un día del calendario', () => {
    expect(isDay('2028-02-29')).toBe(true)
  })

  it.each(['2026-02-29', '2026-13-01', 'ayer', ''])('rechaza "%s"', value => {
    expect(isDay(value)).toBe(false)
  })
})
