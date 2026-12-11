import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { ApiError } from '../../api/client'
import { saveSession } from '../../session/storage'
import { server, startApiServer, tokenOf, users } from '../../test/server'
import { activeDepartmentId, assign, fetchActiveDepartments, fetchPrioritySuggestion, runAction, setPriority } from './lifecycleApi'

startApiServer()

type Captured = { method: string; path: string; body: unknown; authorization: string | null }

// Responde a cualquier acción de la incidencia 42 y anota qué llegó
function capture(): Captured[] {
  const calls: Captured[] = []
  server.use(http.post('*/api/v1/incidents/:action', async ({ request }) => {
    const text = await request.text()
    calls.push({
      method: request.method,
      path: new URL(request.url).pathname,
      body: text ? JSON.parse(text) : undefined,
      authorization: request.headers.get('Authorization'),
    })
    return HttpResponse.json({ id: 42, status: 'VALIDATED' })
  }))
  return calls
}

describe('llamadas de las acciones del ciclo de vida', () => {
  it('las acciones con motivo mandan reason a su ruta, con el token', async () => {
    saveSession(tokenOf(users.OPERATOR), 3600)
    const calls = capture()

    for (const action of ['validate', 'reject', 'request-info', 'resolve', 'reopen'] as const) {
      await runAction(42, action, 'Motivo de prueba')
    }

    expect(calls.map(call => call.path)).toEqual([
      '/api/v1/incidents/42:validate', '/api/v1/incidents/42:reject', '/api/v1/incidents/42:request-info',
      '/api/v1/incidents/42:resolve', '/api/v1/incidents/42:reopen',
    ])
    expect(calls.every(call => call.method === 'POST')).toBe(true)
    expect(calls.map(call => call.body)).toEqual(Array(5).fill({ reason: 'Motivo de prueba' }))
    expect(calls[0].authorization).toBe('Bearer token-2')
  })

  it(':start, :close y :confirm van sin cuerpo', async () => {
    const calls = capture()

    await runAction(42, 'start')
    await runAction(42, 'close')
    await runAction(42, 'confirm')

    expect(calls.map(call => [call.path, call.body])).toEqual([
      ['/api/v1/incidents/42:start', undefined],
      ['/api/v1/incidents/42:close', undefined],
      ['/api/v1/incidents/42:confirm', undefined],
    ])
  })

  it(':assign manda departmentId y reason', async () => {
    const calls = capture()

    await assign(42, 3, 'Corresponde al equipo de alumbrado')

    expect(calls).toMatchObject([{ path: '/api/v1/incidents/42:assign', body: { departmentId: 3, reason: 'Corresponde al equipo de alumbrado' } }])
  })

  it(':set-priority manda priority y reason', async () => {
    const calls = capture()

    await setPriority(42, 'URGENT', 'Peligro en la vía')

    expect(calls).toMatchObject([{ path: '/api/v1/incidents/42:set-priority', body: { priority: 'URGENT', reason: 'Peligro en la vía' } }])
  })

  it(':set-priority manda acceptedSuggestion solo si se indica (spec lifecycle/012, decisión 6 del plan)', async () => {
    const calls = capture()

    await setPriority(42, 'HIGH', 'Lo sugerido', true)
    await setPriority(42, 'URGENT', 'Cambiada a mano', false)
    await setPriority(42, 'LOW', 'Sin pulsar el botón')

    expect(calls.map(call => call.body)).toEqual([
      { priority: 'HIGH', reason: 'Lo sugerido', acceptedSuggestion: true },
      { priority: 'URGENT', reason: 'Cambiada a mano', acceptedSuggestion: false },
      { priority: 'LOW', reason: 'Sin pulsar el botón' },
    ])
  })

  it('pide la sugerencia de la incidencia (spec lifecycle/012, criterio 8)', async () => {
    let path: string | null = null
    server.use(http.get('*/api/v1/incidents/:id/priority-suggestion', ({ request }) => {
      path = new URL(request.url).pathname
      return HttpResponse.json({ incidentId: 42, categoryId: 3, suggestedPriority: 'HIGH' })
    }))

    const suggestion = await fetchPrioritySuggestion(42)

    expect(path).toBe('/api/v1/incidents/42/priority-suggestion')
    expect(suggestion).toEqual({ incidentId: 42, categoryId: 3, suggestedPriority: 'HIGH' })
  })

  it('pide los departamentos sin includeInactive, para tener solo los activos', async () => {
    let query: string | null = null
    server.use(http.get('*/api/v1/departments', ({ request }) => {
      query = new URL(request.url).search
      return HttpResponse.json([{ id: 3, name: 'Alumbrado público', active: true }])
    }))

    const departments = await fetchActiveDepartments()

    expect(query).toBe('')
    expect(departments).toEqual([{ id: 3, name: 'Alumbrado público', active: true }])
  })

  it('un ProblemDetail llega como ApiError con su code', async () => {
    server.use(http.post('*/api/v1/incidents/:action', () =>
      HttpResponse.json({ status: 409, code: 'ASSIGNMENT_CONFLICT', requestId: 'req-test' }, { status: 409 })))

    const error = await assign(42, 3, 'Motivo').catch((caught: unknown) => caught)

    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ status: 409, code: 'ASSIGNMENT_CONFLICT' })
  })
})

describe('departamento de la asignación activa (spec lifecycle/010, decisión P-2)', () => {
  function assignmentsRespond(items: unknown[]): { query: string | null } {
    const seen = { query: null as string | null }
    server.use(http.get('*/api/v1/incidents/42/assignments', ({ request }) => {
      seen.query = new URL(request.url).search
      return HttpResponse.json({ items })
    }))
    return seen
  }

  it('devuelve el departamento si la asignación más reciente sigue activa, y pide solo una', async () => {
    saveSession(tokenOf(users.TECHNICIAN), 3600)
    const seen = assignmentsRespond([{ id: 8, departmentId: 2, technicianId: null, endedAt: null }])

    expect(await activeDepartmentId(42)).toBe(2)
    expect(seen.query).toBe('?pageSize=1')
  })

  it('devuelve null si no hay asignaciones', async () => {
    saveSession(tokenOf(users.TECHNICIAN), 3600)
    assignmentsRespond([])

    expect(await activeDepartmentId(42)).toBeNull()
  })

  it('devuelve null si la más reciente está cerrada', async () => {
    saveSession(tokenOf(users.TECHNICIAN), 3600)
    assignmentsRespond([{ id: 8, departmentId: 2, technicianId: null, endedAt: '2026-12-01T10:00:00Z' }])

    expect(await activeDepartmentId(42)).toBeNull()
  })
})
