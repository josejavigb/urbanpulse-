import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { saveSession } from '../../../session/storage'
import { server, startApiServer, tokenOf, users } from '../../../test/server'
import * as autoCloseDeadlinesApi from './autoCloseDeadlinesApi'
import { deleteAutoCloseDeadline, listAutoCloseDeadlines, putAutoCloseDeadline } from './autoCloseDeadlinesApi'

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

const DEADLINE = { categoryId: 3, days: 15, updatedBy: 4, updatedAt: '2026-12-11T10:00:00Z' }

describe('llamadas de la pantalla de plazo de cierre (spec lifecycle/017)', () => {
  it('solo tiene las llamadas de auto-close-deadlines: las categorías las pide el cliente del catálogo de identity', () => {
    expect(Object.keys(autoCloseDeadlinesApi).sort()).toEqual(['deleteAutoCloseDeadline', 'listAutoCloseDeadlines', 'putAutoCloseDeadline'])
  })

  it('lista el plazo general y los plazos con el token', async () => {
    saveSession(tokenOf(users.ADMIN), 3600)
    const calls = capture(() => HttpResponse.json({ defaultDays: 7, deadlines: [DEADLINE] }))

    const list = await listAutoCloseDeadlines()

    expect(calls).toMatchObject([{ method: 'GET', path: '/api/v1/auto-close-deadlines', search: '', authorization: 'Bearer token-4' }])
    expect(list).toEqual({ defaultDays: 7, deadlines: [DEADLINE] })
  })

  it('fija un plazo con PUT y los días en el cuerpo', async () => {
    const calls = capture(() => HttpResponse.json(DEADLINE, { status: 201 }))

    const saved = await putAutoCloseDeadline(3, 15)

    expect(calls).toEqual([expect.objectContaining({ method: 'PUT', path: '/api/v1/auto-close-deadlines/3', body: { days: 15 } })])
    expect(saved.days).toBe(15)
  })

  it('quita un plazo con DELETE, sin cuerpo', async () => {
    const calls = capture(() => new HttpResponse(null, { status: 204 }))

    await deleteAutoCloseDeadline(3)

    expect(calls).toEqual([expect.objectContaining({ method: 'DELETE', path: '/api/v1/auto-close-deadlines/3', body: undefined })])
  })
})
