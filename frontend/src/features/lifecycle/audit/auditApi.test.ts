import { describe, expect, it } from 'vitest'
import { auditEventsPath, historyPath } from './auditApi'

describe('auditEventsPath', () => {
  it('sin filtros pide la primera página, sin parámetros', () => {
    expect(auditEventsPath()).toBe('/audit/api/v1/audit-events')
  })

  it('lleva los filtros escritos, codificados, y omite los vacíos', () => {
    const path = auditEventsPath({
      incidentUuid: 'no es un uuid&x=1', resourceType: 'INCIDENT', type: '', actorId: '2',
      from: '2026-12-26T23:00:00.000Z', to: '',
    })

    const url = new URL(path, 'http://localhost')
    expect(url.pathname).toBe('/audit/api/v1/audit-events')
    expect([...url.searchParams]).toEqual([
      ['incidentUuid', 'no es un uuid&x=1'], ['resourceType', 'INCIDENT'], ['actorId', '2'],
      ['from', '2026-12-26T23:00:00.000Z'],
    ])
  })
})

describe('historyPath', () => {
  it('abre el panel con ese UUID, codificado', () => {
    expect(historyPath('a b&x=1')).toBe('/audit-panel?incidentUuid=a+b%26x%3D1')
  })
})
