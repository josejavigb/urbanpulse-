import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'
import { relativeTime } from '../../../lib/format'
import { server, startApiServer } from '../../../test/server'
import { NotificationList } from './NotificationList'

startApiServer()

const minutesAgo = (minutes: number) => new Date(Date.now() - minutes * 60_000).toISOString()

const FIRST_PAGE = [
  { id: 3, incidentId: 42, message: 'Tu incidencia «Farola apagada en Larios» está asignada.', read: false, createdAt: minutesAgo(8) },
  { id: 2, incidentId: 43, message: 'Te piden más información sobre tu incidencia «Papelera rota».', read: false, createdAt: minutesAgo(60) },
  { id: 1, incidentId: 44, message: 'Tu incidencia «Contenedor desbordado» está resuelta.', read: true, createdAt: minutesAgo(26 * 60) },
]

// GET /notifications: cada pageToken da su página; las que no están, un 400 INVALID_PAGE_TOKEN
function notificationsRespond(pages: Record<string, { items: unknown[]; nextPageToken: string | null }>): string[] {
  const tokens: string[] = []
  server.use(http.get('*/api/v1/notifications', ({ request }) => {
    const token = new URL(request.url).searchParams.get('pageToken') ?? ''
    tokens.push(token)
    const page = pages[token]
    return page
      ? HttpResponse.json(page)
      : HttpResponse.json({ status: 400, code: 'INVALID_PAGE_TOKEN', requestId: 'req-test' }, { status: 400 })
  }))
  return tokens
}

function renderList() {
  render(<MemoryRouter><NotificationList /></MemoryRouter>)
}

const rows = () => within(screen.getByRole('list')).getAllByRole('listitem')

describe('NotificationList (spec frontend/003)', () => {
  it('lista los avisos en el orden de la API, con su texto, su fecha relativa y "Sin leer" en los no leídos (criterio 1)', async () => {
    notificationsRespond({ '': { items: FIRST_PAGE, nextPageToken: null } })
    renderList()

    expect(await screen.findByText(FIRST_PAGE[0].message)).toBeInTheDocument()
    expect(rows().map(row => row.textContent)).toEqual([
      `${FIRST_PAGE[0].message}Sin leer · ${relativeTime(FIRST_PAGE[0].createdAt)}`,
      `${FIRST_PAGE[1].message}Sin leer · ${relativeTime(FIRST_PAGE[1].createdAt)}`,
      `${FIRST_PAGE[2].message}${relativeTime(FIRST_PAGE[2].createdAt)}`,
    ])
    expect(screen.getAllByText('Sin leer')).toHaveLength(2)
  })

  it('"Cargar más" pide la página siguiente con el cursor, la añade al final y desaparece en la última (criterio 3)', async () => {
    const extra = { id: 0, incidentId: 45, message: 'Tu incidencia «Bache» está cerrada.', read: true, createdAt: minutesAgo(3 * 24 * 60) }
    const tokens = notificationsRespond({
      '': { items: FIRST_PAGE, nextPageToken: 'cursor-2' },
      'cursor-2': { items: [extra], nextPageToken: null },
    })
    renderList()
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Cargar más' }))

    expect(await screen.findByText(extra.message)).toBeInTheDocument()
    expect(rows()).toHaveLength(4)
    expect(rows()[3]).toHaveTextContent(extra.message)
    expect(tokens).toEqual(['', 'cursor-2'])
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument()
  })

  it('mientras carga dice "Cargando avisos…"', async () => {
    notificationsRespond({ '': { items: FIRST_PAGE, nextPageToken: null } })
    renderList()

    expect(screen.getByText('Cargando avisos…')).toBeInTheDocument()
    expect(await screen.findByText(FIRST_PAGE[0].message)).toBeInTheDocument()
    expect(screen.queryByText('Cargando avisos…')).not.toBeInTheDocument()
  })

  it('sin avisos dice "No tienes avisos" (criterio 4)', async () => {
    notificationsRespond({ '': { items: [], nextPageToken: null } })
    renderList()

    const empty = await screen.findByText('No tienes avisos')
    expect(empty).toBeInTheDocument()
    expect(empty.closest('[aria-live]')).not.toBeNull()
    expect(screen.queryByRole('list')).not.toBeInTheDocument()
  })

  it('si falla la primera carga, muestra el error por su code y "Reintentar" vuelve a pedir (criterio 4)', async () => {
    let calls = 0
    server.use(http.get('*/api/v1/notifications', () => {
      calls += 1
      return calls === 1
        ? HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR', detail: 'texto del servidor' }, { status: 500 })
        : HttpResponse.json({ items: FIRST_PAGE, nextPageToken: null })
    }))
    renderList()

    expect(await screen.findByRole('alert')).toHaveTextContent('Ha fallado algo en el servidor.')
    expect(screen.queryByText('texto del servidor')).not.toBeInTheDocument()
    await userEvent.setup().click(screen.getByRole('button', { name: 'Reintentar' }))

    expect(await screen.findByText(FIRST_PAGE[0].message)).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('si el cursor ya no vale (INVALID_PAGE_TOKEN), conserva la lista y ofrece volver a cargar desde el principio', async () => {
    const tokens = notificationsRespond({ '': { items: FIRST_PAGE, nextPageToken: 'cursor-roto' } })
    renderList()
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Cargar más' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('No se han podido cargar más avisos.')
    expect(rows()).toHaveLength(3)
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Volver a cargar' }))

    expect(await screen.findByText(FIRST_PAGE[0].message)).toBeInTheDocument()
    expect(tokens).toEqual(['', 'cursor-roto', ''])
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('si "Cargar más" falla por otra causa, conserva la lista y deja volver a intentarlo', async () => {
    let calls = 0
    server.use(http.get('*/api/v1/notifications', ({ request }) => {
      calls += 1
      return new URL(request.url).searchParams.get('pageToken')
        ? HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR' }, { status: 500 })
        : HttpResponse.json({ items: FIRST_PAGE, nextPageToken: 'cursor-2' })
    }))
    renderList()

    await userEvent.setup().click(await screen.findByRole('button', { name: 'Cargar más' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Ha fallado algo en el servidor.')
    expect(rows()).toHaveLength(3)
    expect(screen.getByRole('button', { name: 'Cargar más' })).toBeEnabled()
    expect(calls).toBe(2)
  })

  it('cada aviso enlaza a su incidencia, y uno sin incidencia no es un enlace', async () => {
    notificationsRespond({ '': { items: [...FIRST_PAGE, { id: 9, message: 'Aviso sin incidencia', read: true, createdAt: minutesAgo(5) }], nextPageToken: null } })
    renderList()

    await screen.findByText('Aviso sin incidencia')

    expect(screen.getAllByRole('link').map(link => link.getAttribute('href'))).toEqual(['/incidents/42', '/incidents/43', '/incidents/44'])
  })

  it('un code desconocido da el texto genérico', async () => {
    server.use(http.get('*/api/v1/notifications', () => HttpResponse.json({ status: 418, code: 'ALGO_RARO' }, { status: 418 })))
    renderList()

    expect(await screen.findByRole('alert')).toHaveTextContent('No se ha podido completar.')
  })
})
