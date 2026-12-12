import { describe, expect, it } from 'vitest'
import { statusLabels } from '../../lib/labels'
import type { IncidentStatus } from '../../lib/labels'
import { availableActions } from './availableActions'

const STATUSES = Object.keys(statusLabels) as IncidentStatus[]

describe('availableActions: lo que muestra el panel (spec frontend/002, criterio 1)', () => {
  it.each([
    ['REPORTED', ['validate', 'reject', 'request-info', 'set-priority']],
    ['VALIDATED', ['assign', 'reject', 'set-priority']],
    ['ASSIGNED', ['assign', 'set-priority']],
    ['IN_PROGRESS', ['set-priority', 'assign']],
    ['RESOLVED', ['close', 'reopen', 'set-priority']],
    ['REOPENED', ['assign', 'set-priority']],
    ['REJECTED', []],
    ['CLOSED', []],
  ] as const)('OPERATOR en %s', (status, expected) => {
    expect(availableActions(status, 'OPERATOR')).toEqual(expected)
  })

  it.each([
    ['REPORTED', []],
    ['VALIDATED', []],
    ['ASSIGNED', ['start']],
    ['IN_PROGRESS', ['resolve']],
    ['RESOLVED', []],
    ['REOPENED', []],
    ['REJECTED', []],
    ['CLOSED', []],
  ] as const)('TECHNICIAN en %s', (status, expected) => {
    expect(availableActions(status, 'TECHNICIAN')).toEqual(expected)
  })

  it.each(['CITIZEN', 'ADMIN'] as const)('%s no tiene ninguna acción en ningún estado', role => {
    for (const status of STATUSES) expect(availableActions(status, role)).toEqual([])
  })

  it('la prioridad nunca se ofrece en REJECTED ni en CLOSED (409 INCIDENT_NOT_ACCEPTING_PRIORITY)', () => {
    const withPriority = STATUSES.filter(status => availableActions(status, 'OPERATOR').includes('set-priority'))
    expect(withPriority).toEqual(STATUSES.filter(status => status !== 'REJECTED' && status !== 'CLOSED'))
  })
})
