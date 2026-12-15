import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { ApiError } from '../../../api/client'
import { saveSession } from '../../../session/storage'
import { server, startApiServer, tokenOf, users } from '../../../test/server'
import { fetchEmailPreference, fetchNotifications, fetchUnreadCount, markNotificationRead, updateEmailPreference } from './notificationsApi'

startApiServer()

describe('llamadas de la pantalla de avisos (spec frontend/003)', () => {
  it('la primera página no manda pageToken y la siguiente sí, con el token de la sesión', async () => {
    saveSession(tokenOf(users.CITIZEN), 3600)
    const seen: { search: string; authorization: string | null }[] = []
    server.use(http.get('*/api/v1/notifications', ({ request }) => {
      seen.push({ search: new URL(request.url).search, authorization: request.headers.get('Authorization') })
      return HttpResponse.json({ items: [], nextPageToken: null })
    }))

    await fetchNotifications()
    await fetchNotifications('cursor/2+')

    expect(seen).toEqual([
      { search: '', authorization: 'Bearer token-1' },
      { search: '?pageToken=cursor%2F2%2B', authorization: 'Bearer token-1' },
    ])
  })

  it('el filtro por días manda createdFrom y createdTo, solo los que tienen valor, también con el cursor (spec lifecycle/019)', async () => {
    const seen: string[] = []
    server.use(http.get('*/api/v1/notifications', ({ request }) => {
      seen.push(new URL(request.url).search)
      return HttpResponse.json({ items: [], nextPageToken: null })
    }))

    await fetchNotifications(undefined, { createdFrom: '2026-12-06', createdTo: '2026-12-07' })
    await fetchNotifications('cursor-2', { createdFrom: '', createdTo: '2026-12-07' })
    await fetchNotifications(undefined, { createdFrom: '', createdTo: '' })

    expect(seen).toEqual([
      '?createdFrom=2026-12-06&createdTo=2026-12-07',
      '?createdTo=2026-12-07&pageToken=cursor-2',
      '',
    ])
  })

  it('marcar como leído es un POST a :read de ese aviso', async () => {
    const calls: string[] = []
    server.use(http.post('*/api/v1/notifications/:id', ({ request }) => {
      calls.push(`${request.method} ${new URL(request.url).pathname}`)
      return HttpResponse.json({ id: 7, incidentId: 42, message: 'Aviso', read: true, createdAt: '2026-10-31T10:00:00Z' })
    }))

    const notification = await markNotificationRead(7)

    expect(calls).toEqual(['POST /api/v1/notifications/7:read'])
    expect(notification.read).toBe(true)
  })

  it('lee la preferencia del correo y la cambia con PUT { emailEnabled }', async () => {
    let putBody: unknown
    server.use(
      http.get('*/api/v1/notification-preferences', () => HttpResponse.json({ emailEnabled: false })),
      http.put('*/api/v1/notification-preferences', async ({ request }) => {
        putBody = await request.json()
        return HttpResponse.json({ emailEnabled: true })
      }),
    )

    expect(await fetchEmailPreference()).toEqual({ emailEnabled: false })
    expect(await updateEmailPreference(true)).toEqual({ emailEnabled: true })
    expect(putBody).toEqual({ emailEnabled: true })
  })

  it('el número de avisos sin leer es un GET a unread-count y devuelve unreadCount (spec frontend/010)', async () => {
    saveSession(tokenOf(users.CITIZEN), 3600)
    const seen: { path: string; authorization: string | null }[] = []
    server.use(http.get('*/api/v1/notifications/unread-count', ({ request }) => {
      seen.push({ path: new URL(request.url).pathname, authorization: request.headers.get('Authorization') })
      return HttpResponse.json({ unreadCount: 3 })
    }))

    expect(await fetchUnreadCount()).toBe(3)
    expect(seen).toEqual([{ path: '/api/v1/notifications/unread-count', authorization: 'Bearer token-1' }])
  })

  it('un ProblemDetail llega como ApiError con su code', async () => {
    server.use(http.get('*/api/v1/notifications', () =>
      HttpResponse.json({ status: 400, code: 'INVALID_PAGE_TOKEN', requestId: 'req-test' }, { status: 400 })))

    const error = await fetchNotifications('roto').catch((caught: unknown) => caught)

    expect(error).toBeInstanceOf(ApiError)
    expect(error).toMatchObject({ status: 400, code: 'INVALID_PAGE_TOKEN' })
  })
})
