import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { ApiError } from './api.mjs'
import { runPlans } from './runner.mjs'

const tokens = { CITIZEN: ['c0', 'c1'], OPERATOR: ['o0'], TECHNICIAN: ['t0'] }
const plan = (index, overrides = {}) => ({
  index, owner: index % 2, categoryId: 1, title: 'Farola apagada', description: 'd', latitude: 36.72, longitude: -4.42,
  locationSource: 'MAP', photo: false, duplicateOf: null, finalStatus: 'ASSIGNED',
  steps: [
    { action: 'validate', actor: { role: 'OPERATOR', index: 0 }, body: { reason: 'ok' } },
    { action: 'assign', actor: { role: 'OPERATOR', index: 0 }, body: { departmentId: 2, reason: 'ok' } },
  ],
  ...overrides,
})

// Un cliente falso que apunta las llamadas y cuántas hay a la vez
function fakeApi({ failOn } = {}) {
  const calls = []
  let active = 0
  let maxActive = 0
  let ids = 0
  return {
    calls,
    maxActive: () => maxActive,
    async request(method, path, { token, body } = {}) {
      active++
      maxActive = Math.max(maxActive, active)
      await new Promise(resolve => setTimeout(resolve, 2))
      active--
      calls.push({ method, path, token, body })
      if (failOn && path.endsWith(failOn)) throw new ApiError(409, 'INVALID_STATUS_TRANSITION')
      return path === '/api/v1/incidents' ? { id: ++ids } : null
    },
    async upload(token, id) { calls.push({ method: 'UPLOAD', path: `/api/v1/incidents/${id}/attachments`, token }) },
  }
}

describe('ejecución de los planes (criterio 3)', () => {
  it('crea la incidencia con el token de su dueño y hace sus pasos en orden, con el token de cada rol', async () => {
    const api = fakeApi()
    const summary = await runPlans([plan(1, { photo: true })], { api, tokens, concurrency: 1 })
    assert.deepEqual(api.calls.map(call => [call.path, call.token]), [
      ['/api/v1/incidents', 'c1'],
      ['/api/v1/incidents/1/attachments', 'c1'],
      ['/api/v1/incidents/1:validate', 'o0'],
      ['/api/v1/incidents/1:assign', 'o0'],
    ])
    assert.deepEqual(api.calls[3].body, { departmentId: 2, reason: 'ok' })
    assert.deepEqual(summary.byStatus, { ASSIGNED: 1 })
    assert.equal(summary.photos, 1)
  })

  it('un error se cuenta con su paso y su code, y las demás incidencias siguen', async () => {
    const api = fakeApi({ failOn: ':assign' })
    const summary = await runPlans([plan(0), plan(1, { steps: [] , finalStatus: 'REPORTED' })], { api, tokens, concurrency: 1 })
    assert.deepEqual(summary.errors, { 'assign: INVALID_STATUS_TRANSITION': 1 })
    assert.equal(summary.created, 2)
    assert.equal(summary.completed, 1)
    assert.deepEqual(summary.byStatus, { REPORTED: 1 })
  })

  it('las casi repetidas se crean después de todas las originales (criterio 5)', async () => {
    const api = fakeApi()
    const plans = [plan(0), plan(1, { duplicateOf: 0, title: 'duplicada' }), plan(2), plan(3)]
    await runPlans(plans, { api, tokens, concurrency: 4 })
    const created = api.calls.filter(call => call.path === '/api/v1/incidents').map(call => call.body.title)
    assert.equal(created.at(-1), 'duplicada')
  })

  it('nunca trabaja más incidencias a la vez que la concurrencia pedida', async () => {
    const api = fakeApi()
    await runPlans(Array.from({ length: 20 }, (_, i) => plan(i)), { api, tokens, concurrency: 3 })
    assert.ok(api.maxActive() <= 3, `${api.maxActive()} a la vez`)
    assert.equal(api.calls.filter(call => call.path === '/api/v1/incidents').length, 20)
  })
})
