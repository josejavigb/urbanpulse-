import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'

startApiServer()

const NOTIFICATION = {
  id: 7, incidentId: 42, message: 'Tu incidencia «Farola apagada en Larios» está asignada.', read: false,
  createdAt: new Date(Date.now() - 8 * 60_000).toISOString(),
}

// Mis avisos (un solo aviso), la preferencia del correo y :read con la respuesta que pida cada test; devuelve los ids
// marcados
function apiResponds(readStatus = 200): number[] {
  const marked: number[] = []
  server.use(
    http.get('*/api/v1/notifications', () => HttpResponse.json({ items: [NOTIFICATION], nextPageToken: null })),
    http.get('*/api/v1/notification-preferences', () => HttpResponse.json({ emailEnabled: false })),
    http.post('*/api/v1/notifications/:id', ({ params }) => {
      marked.push(Number(String(params.id).replace(':read', '')))
      return readStatus === 200
        ? HttpResponse.json({ ...NOTIFICATION, read: true })
        : HttpResponse.json({ status: readStatus, code: readStatus === 404 ? 'NOTIFICATION_NOT_FOUND' : 'INTERNAL_ERROR' }, { status: readStatus })
    }),
  )
  return marked
}

describe('NotificationsPage en /notifications (spec frontend/003)', () => {
  it('al tocar un aviso lo marca como leído y va al detalle de su incidencia (criterio 2)', async () => {
    const marked = apiResponds()
    const router = renderApp('/notifications', 'CITIZEN')

    await userEvent.setup().click(await screen.findByRole('link', { name: /Farola apagada en Larios/ }))

    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/42'))
    await waitFor(() => expect(marked).toEqual([7]))
  })

  it.each([404, 500])('si :read responde %i, navega igualmente (criterio 2)', async status => {
    const marked = apiResponds(status)
    const router = renderApp('/notifications', 'CITIZEN')

    await userEvent.setup().click(await screen.findByRole('link', { name: /Farola apagada en Larios/ }))

    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/42'))
    await waitFor(() => expect(marked).toEqual([7]))
  })

  it.each(['CITIZEN', 'OPERATOR'] as const)('%s ve la pantalla "Avisos" con sus avisos', async role => {
    apiResponds()
    renderApp('/notifications', role)

    expect(await screen.findByRole('heading', { level: 1, name: 'Avisos' })).toBeInTheDocument()
    expect(await screen.findByText(NOTIFICATION.message)).toBeInTheDocument()
    expect(screen.queryByText('En construcción')).not.toBeInTheDocument()
  })

  it('el conmutador del correo va al final, después de la lista (criterio 6)', async () => {
    apiResponds()
    renderApp('/notifications', 'CITIZEN')

    const list = await screen.findByRole('list')
    const toggle = await screen.findByRole('switch', { name: 'Recibir también por correo' })

    expect(list.compareDocumentPosition(toggle) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
  })

  it('la campana de la barra inferior lleva el número de no leídos (criterio 5, sustituido por la spec frontend/010)', async () => {
    apiResponds()
    server.use(http.get('*/api/v1/notifications/unread-count', () => HttpResponse.json({ unreadCount: 1 })))
    renderApp('/notifications', 'CITIZEN')
    await screen.findByText(NOTIFICATION.message)

    const nav = screen.getByRole('navigation', { name: 'Navegación principal' })
    expect(await within(nav).findByRole('link', { name: 'Avisos, 1 sin leer' })).toHaveTextContent(/^Avisos1$/)
  })
})
