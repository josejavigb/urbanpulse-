import { describe, expect, it } from 'vitest'
import { relativeTime } from './format'

// 2026-10-30 a las 12:00 en Madrid (UTC+1 en invierno)
const now = new Date('2026-10-30T11:00:00Z')

describe('relativeTime', () => {
  it.each([
    ['2026-10-30T10:59:30Z', 'ahora mismo'],
    ['2026-10-30T10:55:00Z', 'hace 5 min'],
    ['2026-10-30T09:00:00Z', 'hace 2 h'],
    ['2026-10-29T08:00:00Z', 'ayer'],
    ['2026-10-27T11:00:00Z', 'hace 3 días'],
    ['2026-10-12T11:00:00Z', '12 oct 2026'],
  ])('%s → %s', (instant, expected) => {
    expect(relativeTime(instant, now)).toBe(expected)
  })

  it('cuenta los días en hora de Madrid, no en UTC', () => {
    // 23:30 UTC del 28 ya es día 29 en Madrid: con "ahora" a las 00:30 del 31 en Madrid son 2 días
    expect(relativeTime('2026-10-28T23:30:00Z', new Date('2026-10-30T23:30:00Z'))).toBe('hace 2 días')
  })
})
