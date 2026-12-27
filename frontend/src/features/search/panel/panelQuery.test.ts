import { describe, expect, it } from 'vitest'
import {
  addDays, linkParams, matchingPreset, panelFiltersFromParams, panelFiltersToParams, periodDays, periodError,
  presetPeriod, todayInMadrid,
} from './panelQuery'
import { formatDuration } from './panelFormat'

const TODAY = '2026-12-27'

describe('periodo y filtros del panel (spec frontend/021)', () => {
  it('hoy es el día de Málaga, no el del navegador', () => {
    expect(todayInMadrid(new Date('2026-12-27T23:30:00Z'))).toBe('2026-12-28')
    expect(todayInMadrid(new Date('2026-07-01T21:59:00Z'))).toBe('2026-07-01')
  })

  it.each([
    ['day', '2026-12-27'], ['week', '2026-12-21'], ['month', '2026-11-28'], ['half-year', '2026-06-29'],
    ['year', '2025-12-28'],
  ] as const)('el periodo rápido %s empieza el %s y acaba hoy (criterio 2)', (key, from) => {
    const period = presetPeriod(key, TODAY)
    expect(period).toEqual({ createdFrom: from, createdTo: TODAY })
    expect(matchingPreset(period, TODAY)).toBe(key)
  })

  it('sin periodo en la URL, o con uno que no vale, usa "1 mes" (criterios 1 y 5)', () => {
    for (const query of ['', 'createdFrom=2026-12-01', 'createdFrom=2026-12-10&createdTo=2026-12-01',
      'createdFrom=2025-01-01&createdTo=2026-12-27', 'createdFrom=2026-02-30&createdTo=2026-03-01']) {
      const { filters, periodFromUrl } = panelFiltersFromParams(new URLSearchParams(query), TODAY)
      expect(periodFromUrl).toBe(false)
      expect([filters.createdFrom, filters.createdTo]).toEqual(['2026-11-28', TODAY])
    }
  })

  it('respeta un periodo válido y los filtros de la URL, e ignora los que no valen (criterio 5)', () => {
    const { filters, periodFromUrl } = panelFiltersFromParams(new URLSearchParams(
      'createdFrom=2026-01-01&createdTo=2026-03-31&statuses=CLOSED&statuses=NOPE&priority=HIGH&categoryId=x&districtId=d-1&departmentId=3',
    ), TODAY)
    expect(periodFromUrl).toBe(true)
    expect(filters).toEqual({
      createdFrom: '2026-01-01', createdTo: '2026-03-31', statuses: ['CLOSED'], categoryId: '', priority: 'HIGH',
      districtId: 'd-1', departmentId: '3',
    })
    expect(panelFiltersToParams(filters).toString())
      .toBe('statuses=CLOSED&createdFrom=2026-01-01&createdTo=2026-03-31&priority=HIGH&districtId=d-1&departmentId=3')
  })

  it('un periodo no puede pasar de 366 días ni empezar después de acabar (criterio 3)', () => {
    expect(periodDays('2026-01-01', '2026-12-31')).toBe(365)
    expect(periodError('2024-01-01', '2024-12-31')).toBeUndefined()
    expect(periodError('2025-12-27', '2026-12-27')).toBeUndefined()
    expect(periodError('2025-12-26', '2026-12-27')).toBe('El periodo no puede pasar de 366 días.')
    expect(periodError('2026-12-10', '2026-12-01')).toBe('La fecha de inicio no puede ser posterior a la de fin.')
    expect(periodError('', '2026-12-01')).toBe('Indica la fecha de inicio y la de fin.')
    expect(addDays('2026-03-28', 2)).toBe('2026-03-30')
  })

  it('los enlaces llevan todos los estados si no hay ninguno marcado (criterio 16)', () => {
    const base = { createdFrom: '2026-12-01', createdTo: TODAY, categoryId: '', priority: '' as const, districtId: '', departmentId: '' }
    expect(linkParams({ ...base, statuses: [] }).getAll('statuses')).toEqual([
      'REPORTED', 'VALIDATED', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED', 'REOPENED', 'CLOSED', 'REJECTED',
    ])
    expect(linkParams({ ...base, statuses: ['CLOSED'] }).getAll('statuses')).toEqual(['CLOSED'])
  })

  it('el tiempo de resolución va en horas y, desde 48 h, en días (criterio 10)', () => {
    expect(formatDuration(5.25)).toBe('5,3 h')
    expect(formatDuration(72)).toBe('3 días')
  })
})
