import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { saveSession } from '../../../session/storage'
import { server, startApiServer, tokenOf, users } from '../../../test/server'
import { deletePrioritySuggestion, listCategories, listPrioritySuggestions, putPrioritySuggestion } from './prioritySuggestionsApi'

startApiServer()

type Captured = { method: string; path: string; search: string; body: unknown; authorization: string | null }

// Anota cada llamada a la API y responde lo que se pida
function capture(respond: (method: string) => Response): Captured[] {
  const calls: Captured[] = []
  server.use(http.all('*/api/v1/*', async ({ request }) => {
    const url = new URL(request.url)
    const text = await request.text()
    calls.push({
      method: request.method,
      path: url.pathname,
      search: url.search,
      body: text ? JSON.parse(text) : undefined,
      authorization: request.headers.get('Authorization'),
    })
    return respond(request.method)
  }))
  return calls
}

describe('llamadas de la pantalla de prioridad sugerida (spec lifecycle/012)', () => {
  it('pide todas las categorías, también las inactivas, con el token', async () => {
    saveSession(tokenOf(users.ADMIN), 3600)
    const calls = capture(() => HttpResponse.json([{ id: 3, name: 'Alumbrado público', active: true, departmentId: 2 }]))

    const categories = await listCategories()

    expect(calls).toMatchObject([{ method: 'GET', path: '/api/v1/categories', search: '?includeInactive=true', authorization: 'Bearer token-4' }])
    expect(categories).toEqual([{ id: 3, name: 'Alumbrado público', active: true, departmentId: 2 }])
  })

  it('lista las sugerencias', async () => {
    const calls = capture(() => HttpResponse.json([{ categoryId: 3, priority: 'HIGH', updatedBy: 4, updatedAt: '2026-12-06T10:00:00Z' }]))

    const suggestions = await listPrioritySuggestions()

    expect(calls).toMatchObject([{ method: 'GET', path: '/api/v1/priority-suggestions', search: '' }])
    expect(suggestions).toEqual([{ categoryId: 3, priority: 'HIGH', updatedBy: 4, updatedAt: '2026-12-06T10:00:00Z' }])
  })

  it('fija una sugerencia con PUT y la prioridad en el cuerpo', async () => {
    const calls = capture(() => HttpResponse.json({ categoryId: 3, priority: 'URGENT', updatedBy: 4, updatedAt: '2026-12-06T10:00:00Z' }, { status: 201 }))

    const saved = await putPrioritySuggestion(3, 'URGENT')

    expect(calls).toEqual([expect.objectContaining({ method: 'PUT', path: '/api/v1/priority-suggestions/3', body: { priority: 'URGENT' } })])
    expect(saved.priority).toBe('URGENT')
  })

  it('quita una sugerencia con DELETE, sin cuerpo', async () => {
    const calls = capture(() => new HttpResponse(null, { status: 204 }))

    await deletePrioritySuggestion(3)

    expect(calls).toEqual([expect.objectContaining({ method: 'DELETE', path: '/api/v1/priority-suggestions/3', body: undefined })])
  })
})
