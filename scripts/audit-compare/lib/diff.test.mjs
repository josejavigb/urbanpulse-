import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { diff } from './diff.mjs'

const base = {
  eventId: 'e1',
  type: 'INCIDENT_VALIDATED',
  occurredAt: '2026-12-21T10:00:00.000001Z',
  actorId: '7',
  incidentUuid: 'u1',
  fromStatus: 'REGISTERED',
  toStatus: 'VALIDATED',
  relatedIncidentUuid: null,
  resourceType: 'INCIDENT',
  resourceId: '3',
  detailMd5: 'abc',
}
const log = (changes = {}) => ({ ...base, ...changes })
// Como lo guarda el servicio: con incidencia no llega el recurso
const event = (changes = {}) => ({ ...base, resourceType: null, resourceId: null, hasText: true, ...changes })
const category = { incidentUuid: null, resourceType: 'CATEGORY', resourceId: '9007199254740993' }

const summary = ({ compared, missing, extra, different, pending, rejected, exitCode }) =>
  ({ compared, missing, extra, different, pending, rejected, exitCode })
const empty = { compared: 0, missing: [], extra: [], different: [], pending: [], rejected: [], exitCode: 0 }

describe('registros iguales (criterio 11)', () => {
  it('cuenta los comparados y termina con 0', () => {
    const result = diff({ logs: [log(), log({ eventId: 'e2', ...category })], events: [event(), event({ eventId: 'e2', ...category })] })
    assert.deepEqual(summary(result), { ...empty, compared: 2 })
  })

  it('sin eventos, termina con 0', () => {
    assert.deepEqual(summary(diff({ logs: [], events: [] })), empty)
  })

  it('no compara el id de una INCIDENT sin UUID, que no se envía', () => {
    const changes = { incidentUuid: null, resourceType: 'INCIDENT' }
    const result = diff({ logs: [log({ ...changes, resourceId: '3' })], events: [event({ ...changes, resourceId: null })] })
    assert.equal(result.exitCode, 0)
  })

  it('no compara un detalle cuyo texto ya se borró del servicio', () => {
    const result = diff({ logs: [log()], events: [event({ detailMd5: null, hasText: true })] })
    assert.equal(result.exitCode, 0)
  })
})

describe('diferencias (criterio 12)', () => {
  it('uno que falta en el servicio', () => {
    assert.deepEqual(summary(diff({ logs: [log()], events: [] })), { ...empty, missing: ['e1'], exitCode: 1 })
  })

  it('uno que sobra en el servicio', () => {
    assert.deepEqual(summary(diff({ logs: [], events: [event()] })), { ...empty, extra: ['e1'], exitCode: 1 })
  })

  for (const field of ['type', 'occurredAt', 'actorId', 'incidentUuid', 'fromStatus', 'toStatus', 'relatedIncidentUuid']) {
    it(`${field} distinto`, () => {
      const result = diff({ logs: [log()], events: [event({ [field]: 'otro' })] })
      assert.deepEqual(result.different, [{ eventId: 'e1', fields: [field] }])
      assert.equal(result.exitCode, 1)
    })
  }

  it('recurso distinto si la acción no es sobre una incidencia', () => {
    const result = diff({ logs: [log(category)], events: [event({ ...category, resourceType: 'TEAM', resourceId: '9007199254740992' })] })
    assert.deepEqual(result.different, [{ eventId: 'e1', fields: ['resourceType', 'resourceId'] }])
  })

  it('detalle distinto', () => {
    assert.deepEqual(diff({ logs: [log()], events: [event({ detailMd5: 'xyz' })] }).different,
      [{ eventId: 'e1', fields: ['detail'] }])
  })

  it('detalle que nunca llegó al servicio', () => {
    assert.deepEqual(diff({ logs: [log()], events: [event({ detailMd5: null, hasText: false })] }).different,
      [{ eventId: 'e1', fields: ['detail'] }])
  })
})

describe('en camino (criterio 13)', () => {
  const pending = [{ eventId: 'e1', inRange: true }]

  it('falta en el servicio y está pendiente: código 2', () => {
    assert.deepEqual(summary(diff({ logs: [log()], events: [], pending })), { ...empty, pending: ['e1'], exitCode: 2 })
  })

  it('falta en audit_logs y está pendiente', () => {
    assert.deepEqual(summary(diff({ logs: [], events: [event()], pending })), { ...empty, pending: ['e1'], exitCode: 2 })
  })

  it('pendiente en los dos listeners y en ningún registro: sale una vez, si cae en las fechas', () => {
    const result = diff({ logs: [], events: [], pending: [...pending, ...pending, { eventId: 'e2', inRange: false }] })
    assert.deepEqual(summary(result), { ...empty, pending: ['e1'], exitCode: 2 })
  })

  it('si está en los dos, se compara aunque conste como pendiente', () => {
    assert.deepEqual(summary(diff({ logs: [log()], events: [event()], pending })), { ...empty, compared: 1 })
    assert.equal(diff({ logs: [log()], events: [event({ type: 'OTRO' })], pending }).exitCode, 1)
  })

  it('una diferencia gana a un evento en camino en el código de salida', () => {
    assert.equal(diff({ logs: [log(), log({ eventId: 'e2' })], events: [], pending }).exitCode, 1)
  })
})

describe('rechazado (criterio 14)', () => {
  const rejected = [{ eventId: 'e1' }]

  it('falta porque el servicio lo rechazó: cuenta como diferencia', () => {
    assert.deepEqual(summary(diff({ logs: [log()], events: [], rejected })), { ...empty, rejected: ['e1'], exitCode: 1 })
  })

  it('si además está pendiente, sale como en camino', () => {
    const result = diff({ logs: [log()], events: [], rejected, pending: [{ eventId: 'e1', inRange: true }] })
    assert.deepEqual(summary(result), { ...empty, pending: ['e1'], exitCode: 2 })
  })

  it('si está en los dos, no se informa', () => {
    assert.deepEqual(summary(diff({ logs: [log()], events: [event()], rejected })), { ...empty, compared: 1 })
  })
})
