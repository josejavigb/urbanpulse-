import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'
import { relativeTime } from '../../../lib/format'
import { renderApp } from '../../../test/renderApp'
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

describe('la campana después de leer un aviso (spec frontend/010, criterio 4)', () => {
  // Una respuesta que no llega hasta que el test la suelta
  function held() {
    let release: () => void = () => undefined
    const state = { delivered: false }
    const gate = new Promise<void>(resolve => { release = resolve })
    return { release, state, wait: async () => { await gate; state.delivered = true } }
  }

  // La API con su estado: 3 avisos sin leer (uno en otra página); :read es idempotente y unread-count lo cuenta. Las
  // peticiones a unread-count que se indiquen se retienen hasta soltarlas
  function apiWithState({ readStatus = 200, readGate, heldCounts = {} }: {
    readStatus?: number; readGate?: ReturnType<typeof held>; heldCounts?: Record<number, ReturnType<typeof held>>
  } = {}) {
    const unread = new Set([3, 2, 99])
    const calls = { unreadCount: 0, readAnswered: 0 }
    server.use(
      http.get('*/api/v1/notifications', () =>
        HttpResponse.json({ items: FIRST_PAGE.map(item => ({ ...item, read: !unread.has(item.id) })), nextPageToken: null })),
      http.get('*/api/v1/notification-preferences', () => HttpResponse.json({ emailEnabled: false })),
      http.get('*/api/v1/incidents/:id', () => HttpResponse.json({ code: 'INCIDENT_NOT_FOUND' }, { status: 404 })),
      http.post('*/api/v1/notifications/:id', async ({ params }) => {
        await readGate?.wait()
        calls.readAnswered += 1
        if (readStatus !== 200) return HttpResponse.json({ status: readStatus, code: 'INTERNAL_ERROR' }, { status: readStatus })
        const id = Number(String(params.id).replace(':read', ''))
        unread.delete(id)
        return HttpResponse.json({ ...FIRST_PAGE.find(item => item.id === id), read: true })
      }),
      http.get('*/api/v1/notifications/unread-count', async () => {
        calls.unreadCount += 1
        const unreadCount = unread.size
        await heldCounts[calls.unreadCount]?.wait()
        return HttpResponse.json({ unreadCount })
      }),
    )
    return calls
  }

  const bell = async (name: string) =>
    within(await screen.findByRole('navigation', { name: 'Navegación principal' })).findByRole('link', { name })
  const openFarola = async () =>
    userEvent.setup().click(await screen.findByRole('link', { name: /Farola apagada en Larios/ }))
  const settle = () => act(() => new Promise(resolve => setTimeout(resolve, 50)))

  it('abrir un aviso deja la campana en 2, abrir el mismo otra vez la deja en 2 y al recargar sigue en 2', async () => {
    apiWithState()
    const router = renderApp('/notifications', 'CITIZEN')
    expect(await bell('Avisos, 3 sin leer')).toBeInTheDocument()

    await openFarola()
    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/42'))
    expect(await bell('Avisos, 2 sin leer')).toBeInTheDocument()

    await act(() => router.navigate('/notifications'))
    await openFarola()
    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/42'))
    await settle()
    expect(await bell('Avisos, 2 sin leer')).toBeInTheDocument()

    cleanup()
    renderApp('/notifications', 'CITIZEN')
    expect(await bell('Avisos, 2 sin leer')).toBeInTheDocument()
  })

  it('si la petición del cambio de ruta responde después de la de :read, la campana sigue en 2', async () => {
    const readGate = held()
    const routeChange = held()
    const calls = apiWithState({ readGate, heldCounts: { 2: routeChange } })
    const router = renderApp('/notifications', 'CITIZEN')
    expect(await bell('Avisos, 3 sin leer')).toBeInTheDocument()

    await openFarola()
    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/42'))
    await waitFor(() => expect(calls.unreadCount).toBe(2))
    readGate.release()
    expect(await bell('Avisos, 2 sin leer')).toBeInTheDocument()
    routeChange.release()
    await waitFor(() => expect(routeChange.state.delivered).toBe(true))
    await settle()

    expect(await bell('Avisos, 2 sin leer')).toBeInTheDocument()
  })

  it('si :read falla, no vuelve a pedir el número', async () => {
    const calls = apiWithState({ readStatus: 500 })
    const router = renderApp('/notifications', 'CITIZEN')
    expect(await bell('Avisos, 3 sin leer')).toBeInTheDocument()

    await openFarola()
    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/42'))
    await waitFor(() => expect(calls.readAnswered).toBe(1))
    await settle()

    expect(calls.unreadCount).toBe(2)
    expect(await bell('Avisos, 3 sin leer')).toBeInTheDocument()
  })
})

describe('NotificationList: filtro por días (spec lifecycle/019)', () => {
  const DAY_6 = [{ id: 7, incidentId: 42, message: 'Tu incidencia «Farola apagada en Larios» está validada.', read: false, createdAt: minutesAgo(30) }]

  // GET /notifications que anota la consulta de cada petición y responde según el filtro y el cursor
  function filteredRespond(respond: (params: URLSearchParams) => Response | { items: unknown[]; nextPageToken: string | null }): string[] {
    const queries: string[] = []
    server.use(http.get('*/api/v1/notifications', ({ request }) => {
      const params = new URL(request.url).searchParams
      queries.push(params.toString())
      const answer = respond(params)
      return answer instanceof Response ? answer : HttpResponse.json(answer)
    }))
    return queries
  }

  const from = () => screen.getByLabelText('Desde')
  const to = () => screen.getByLabelText('Hasta')
  const setDate = (field: HTMLElement, value: string) => fireEvent.change(field, { target: { value } })

  it('muestra "Desde" y "Hasta" vacíos y con su etiqueta, y la lista sin filtro como hoy (criterio 14)', async () => {
    const queries = filteredRespond(() => ({ items: FIRST_PAGE, nextPageToken: null }))
    renderList()

    expect(await screen.findByText(FIRST_PAGE[0].message)).toBeInTheDocument()
    expect(from()).toHaveAttribute('type', 'date')
    expect(from()).toHaveValue('')
    expect(to()).toHaveAttribute('type', 'date')
    expect(to()).toHaveValue('')
    expect(screen.queryByRole('button', { name: 'Quitar filtro' })).not.toBeInTheDocument()
    expect(queries).toEqual([''])
  })

  it('al poner una fecha pide la primera página con ese filtro y sustituye la lista; "Cargar más" manda el mismo filtro (criterio 15)', async () => {
    const queries = filteredRespond(params => {
      if (!params.has('createdFrom') && !params.has('createdTo')) return { items: FIRST_PAGE, nextPageToken: 'cursor-sin-filtro' }
      return params.get('pageToken') === 'cursor-2'
        ? { items: [FIRST_PAGE[2]], nextPageToken: null }
        : { items: DAY_6, nextPageToken: 'cursor-2' }
    })
    renderList()
    await screen.findByText(FIRST_PAGE[0].message)

    setDate(from(), '2026-12-06')
    expect(await screen.findByText(DAY_6[0].message)).toBeInTheDocument()
    expect(screen.queryByText(FIRST_PAGE[0].message)).not.toBeInTheDocument()
    setDate(to(), '2026-12-06')
    await waitFor(() => expect(queries).toHaveLength(3))
    await userEvent.setup().click(await screen.findByRole('button', { name: 'Cargar más' }))
    expect(await screen.findByText(FIRST_PAGE[2].message)).toBeInTheDocument()

    expect(queries).toEqual([
      '',
      'createdFrom=2026-12-06',
      'createdFrom=2026-12-06&createdTo=2026-12-06',
      'createdFrom=2026-12-06&createdTo=2026-12-06&pageToken=cursor-2',
    ])
  })

  it('con "Desde" posterior a "Hasta" no pide nada y explica el error junto a los campos (criterio 16)', async () => {
    const queries = filteredRespond(() => ({ items: FIRST_PAGE, nextPageToken: null }))
    renderList()
    await screen.findByText(FIRST_PAGE[0].message)

    setDate(to(), '2026-12-06')
    await waitFor(() => expect(queries).toHaveLength(2))
    setDate(from(), '2026-12-07')

    const error = await screen.findByText('La fecha de inicio no puede ser posterior a la de fin')
    expect(from()).toHaveAttribute('aria-invalid', 'true')
    expect(from().getAttribute('aria-describedby')).toContain(error.id)
    await act(() => new Promise(resolve => setTimeout(resolve, 50)))
    expect(queries).toHaveLength(2)
  })

  it('un filtro sin resultados dice "No tienes avisos en esas fechas" y ofrece "Quitar filtro" (criterio 17)', async () => {
    filteredRespond(params => params.has('createdFrom') ? { items: [], nextPageToken: null } : { items: FIRST_PAGE, nextPageToken: null })
    renderList()
    await screen.findByText(FIRST_PAGE[0].message)

    setDate(from(), '2026-11-01')

    expect(await screen.findByText('No tienes avisos en esas fechas')).toBeInTheDocument()
    expect(screen.queryByText('No tienes avisos')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Quitar filtro' })).toBeInTheDocument()
  })

  it('"Quitar filtro" vacía los campos, pide la primera página sin filtro y devuelve el foco a "Desde" (criterio 18)', async () => {
    const queries = filteredRespond(params => params.has('createdFrom') ? { items: DAY_6, nextPageToken: null } : { items: FIRST_PAGE, nextPageToken: null })
    renderList()
    await screen.findByText(FIRST_PAGE[0].message)
    setDate(from(), '2026-12-06')
    setDate(to(), '2026-12-07')
    await screen.findByText(DAY_6[0].message)

    await userEvent.setup().click(screen.getByRole('button', { name: 'Quitar filtro' }))

    expect(await screen.findByText(FIRST_PAGE[0].message)).toBeInTheDocument()
    expect(from()).toHaveValue('')
    expect(to()).toHaveValue('')
    expect(from()).toHaveFocus()
    expect(queries.at(-1)).toBe('')
  })

  it('un error al filtrar se muestra como los demás, con "Reintentar", que repite el mismo filtro (criterio 19)', async () => {
    let fail = true
    const queries = filteredRespond(params => {
      if (!params.has('createdFrom')) return { items: FIRST_PAGE, nextPageToken: null }
      return fail
        ? HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR', requestId: 'req-test' }, { status: 500 })
        : { items: DAY_6, nextPageToken: null }
    })
    renderList()
    await screen.findByText(FIRST_PAGE[0].message)

    setDate(from(), '2026-12-06')
    expect(await screen.findByRole('alert')).toBeInTheDocument()
    fail = false
    await userEvent.setup().click(screen.getByRole('button', { name: 'Reintentar' }))

    expect(await screen.findByText(DAY_6[0].message)).toBeInTheDocument()
    expect(from()).toHaveValue('2026-12-06')
    expect(queries.at(-1)).toBe('createdFrom=2026-12-06')
  })

  it('si cambia el filtro mientras "Cargar más" espera, la página vieja no se mezcla con la nueva (revisión de la PR #332)', async () => {
    let releaseOld: () => void = () => undefined
    const oldPageHeld = new Promise<void>(resolve => { releaseOld = resolve })
    const old = { id: 50, incidentId: 46, message: 'Aviso de otro día que no debe aparecer.', read: true, createdAt: minutesAgo(5000) }
    filteredRespond(params => {
      if (params.has('createdFrom')) return { items: DAY_6, nextPageToken: 'cursor-filtrado' }
      return { items: FIRST_PAGE, nextPageToken: 'cursor-sin-filtro' }
    })
    server.use(http.get('*/api/v1/notifications', async ({ request }) => {
      if (new URL(request.url).searchParams.get('pageToken') !== 'cursor-sin-filtro') return undefined
      await oldPageHeld
      return HttpResponse.json({ items: [old], nextPageToken: 'cursor-viejo' })
    }))
    renderList()
    await screen.findByText(FIRST_PAGE[0].message)

    await userEvent.setup().click(screen.getByRole('button', { name: 'Cargar más' }))
    setDate(from(), '2026-12-06')
    expect(await screen.findByText(DAY_6[0].message)).toBeInTheDocument()
    releaseOld()
    await act(() => new Promise(resolve => setTimeout(resolve, 50)))

    expect(screen.queryByText(old.message)).not.toBeInTheDocument()
    expect(rows()).toHaveLength(1)
    expect(screen.getByRole('button', { name: 'Cargar más' })).toBeEnabled()
  })

  it('con un filtro activo, abrir un aviso lo marca como leído y la campana baja con el total (criterio 20)', async () => {
    const unread = new Set([7, 3, 2])
    server.use(
      http.get('*/api/v1/notifications', () => HttpResponse.json({ items: DAY_6.map(item => ({ ...item, read: !unread.has(item.id) })), nextPageToken: null })),
      http.get('*/api/v1/notification-preferences', () => HttpResponse.json({ emailEnabled: false })),
      http.get('*/api/v1/incidents/:id', () => HttpResponse.json({ code: 'INCIDENT_NOT_FOUND' }, { status: 404 })),
      http.post('*/api/v1/notifications/:id', ({ params }) => {
        const id = Number(String(params.id).replace(':read', ''))
        unread.delete(id)
        return HttpResponse.json({ ...DAY_6[0], read: true })
      }),
      http.get('*/api/v1/notifications/unread-count', () => HttpResponse.json({ unreadCount: unread.size })),
    )
    const router = renderApp('/notifications', 'CITIZEN')
    const bell = async (name: string) =>
      within(await screen.findByRole('navigation', { name: 'Navegación principal' })).findByRole('link', { name })
    expect(await bell('Avisos, 3 sin leer')).toBeInTheDocument()

    setDate(await screen.findByLabelText('Desde'), '2026-12-06')
    await userEvent.setup().click(await screen.findByRole('link', { name: /Farola apagada en Larios/ }))

    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/42'))
    expect(await bell('Avisos, 2 sin leer')).toBeInTheDocument()
  })
})
