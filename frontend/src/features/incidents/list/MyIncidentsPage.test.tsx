import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import type { Role } from '../../../lib/labels'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import type { IncidentSummary } from './myIncidentsApi'

startApiServer()

const hoursAgo = (hours: number) => new Date(Date.now() - hours * 3_600_000 - 60_000).toISOString()

function incident(id: number, title: string, overrides: Partial<IncidentSummary> = {}): IncidentSummary {
  return { id, title, status: 'ASSIGNED', categoryId: 2, createdAt: hoursAgo(30), updatedAt: hoursAgo(2), ...overrides }
}

const FAROLA = incident(42, 'Farola apagada en Larios')
const PAPELERA = incident(43, 'Papelera rota', { status: 'REPORTED', categoryId: null })
const CONTENEDOR = incident(44, 'Contenedor desbordado', { categoryId: 9 })

type Reply = { items: IncidentSummary[]; nextPageToken: string | null } | ((token: string | null) => Response | Promise<Response>)

// GET /incidents: guarda los parametros de cada peticion y responde con una pagina, o con lo que decida la funcion
function incidentsRespond(reply: Reply) {
  const requests: URLSearchParams[] = []
  server.use(http.get('*/api/v1/incidents', ({ request }) => {
    const params = new URL(request.url).searchParams
    requests.push(params)
    return typeof reply === 'function' ? reply(params.get('pageToken')) : HttpResponse.json(reply)
  }))
  return { requests, tokens: () => requests.map(params => params.get('pageToken')) }
}

// GET /categories: cuenta las peticiones
function categoriesRespond(reply: () => Response = () => HttpResponse.json([{ id: 2, name: 'Alumbrado público', active: true, departmentId: 1 }])) {
  const counter = { calls: 0 }
  server.use(http.get('*/api/v1/categories', () => {
    counter.calls += 1
    return reply()
  }))
  return counter
}

const problem = (status: number, code: string) => HttpResponse.json({ status, code, requestId: 'req-test' }, { status })

const cards = () => within(screen.getByRole('list')).getAllByRole('link')
// El nombre accesible de cada tarjeta es su titulo
const cardNames = () => cards().map(card => card.getAttribute('aria-labelledby')).map(id => document.getElementById(id!)?.textContent)

describe('MyIncidentsPage (spec frontend/005)', () => {
  it('lista las incidencias en el orden de la API con su estado, su categoría y "Actualizada …", pidiendo reporter=me y pageSize=20 (criterio 1)', async () => {
    const incidents = incidentsRespond({ items: [FAROLA, PAPELERA], nextPageToken: null })
    categoriesRespond()
    renderApp('/incidents', 'CITIZEN')

    expect(await screen.findByText('Alumbrado público · Actualizada hace 2 h')).toBeInTheDocument()
    expect(cardNames()).toEqual(['Farola apagada en Larios', 'Papelera rota'])
    expect(within(cards()[0]).getByText('Asignada')).toBeInTheDocument()
    expect(within(cards()[1]).getByText('Reportada')).toBeInTheDocument()
    expect(incidents.requests).toHaveLength(1)
    expect(incidents.requests[0].get('reporter')).toBe('me')
    expect(incidents.requests[0].get('pageSize')).toBe('20')
    expect(incidents.requests[0].has('pageToken')).toBe(false)
  })

  it('al pulsar una tarjeta se abre el detalle de esa incidencia (criterio 2)', async () => {
    incidentsRespond({ items: [FAROLA], nextPageToken: null })
    categoriesRespond()
    server.use(http.get('*/api/v1/incidents/42', () => problem(404, 'INCIDENT_NOT_FOUND')))
    const router = renderApp('/incidents', 'CITIZEN')

    await userEvent.setup().click(await screen.findByRole('link', { name: 'Farola apagada en Larios' }))

    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/42'))
  })

  it('"Cargar más incidencias" añade la página siguiente sin repetir ninguna y desaparece en la última (criterio 3)', async () => {
    const a = incident(1, 'Incidencia A')
    const b = incident(2, 'Incidencia B')
    const c = incident(3, 'Incidencia C')
    const incidents = incidentsRespond(token => HttpResponse.json(token
      ? { items: [b, c], nextPageToken: null }
      : { items: [a, b], nextPageToken: 'cursor-2' }))
    categoriesRespond()
    renderApp('/incidents', 'CITIZEN')

    await userEvent.setup().click(await screen.findByRole('button', { name: 'Cargar más incidencias' }))

    await waitFor(() => expect(cardNames()).toEqual(['Incidencia A', 'Incidencia B', 'Incidencia C']))
    expect(incidents.tokens()).toEqual([null, 'cursor-2'])
    expect(screen.queryByRole('button', { name: 'Cargar más incidencias' })).not.toBeInTheDocument()
  })

  it('sin incidencias, invita a crear una con un enlace a /incidents/new (criterio 4)', async () => {
    incidentsRespond({ items: [], nextPageToken: null })
    categoriesRespond()
    renderApp('/incidents', 'CITIZEN')

    expect(await screen.findByText('Todavía no has registrado ninguna incidencia.')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Crear incidencia' })).toHaveAttribute('href', '/incidents/new')
    expect(screen.queryByText('No hay incidencias.')).not.toBeInTheDocument()
    expect(screen.queryByRole('list')).not.toBeInTheDocument()
  })

  it('si falla la primera carga, muestra la alerta y "Reintentar incidencias" vuelve a pedirla (criterio 5)', async () => {
    let calls = 0
    incidentsRespond(() => {
      calls += 1
      return calls === 1 ? problem(500, 'INTERNAL_ERROR') : HttpResponse.json({ items: [FAROLA], nextPageToken: null })
    })
    categoriesRespond()
    renderApp('/incidents', 'CITIZEN')

    expect(await screen.findByRole('alert')).toHaveTextContent('Ha fallado algo en el servidor.')
    await userEvent.setup().click(screen.getByRole('button', { name: 'Reintentar incidencias' }))

    expect(await screen.findByRole('link', { name: 'Farola apagada en Larios' })).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(calls).toBe(2)
  })

  it('si el cursor ya no vale (INVALID_PAGE_TOKEN), "Volver a cargar" pide la lista desde el principio (criterio 5)', async () => {
    const incidents = incidentsRespond(token => token
      ? problem(400, 'INVALID_PAGE_TOKEN')
      : HttpResponse.json({ items: [FAROLA], nextPageToken: 'roto' }))
    categoriesRespond()
    renderApp('/incidents', 'CITIZEN')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Cargar más incidencias' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('La lista ha cambiado.')
    await user.click(screen.getByRole('button', { name: 'Volver a cargar' }))

    expect(await screen.findByRole('button', { name: 'Cargar más incidencias' })).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(cardNames()).toEqual(['Farola apagada en Larios'])
    expect(incidents.tokens()).toEqual([null, 'roto', null])
  })

  it('pide las categorías una sola vez aunque se cargue otra página, y no inventa el nombre de una que no conoce (criterio 6)', async () => {
    incidentsRespond(token => HttpResponse.json(token
      ? { items: [CONTENEDOR], nextPageToken: null }
      : { items: [FAROLA, PAPELERA], nextPageToken: 'cursor-2' }))
    const categories = categoriesRespond()
    renderApp('/incidents', 'CITIZEN')
    const user = userEvent.setup()

    expect(await screen.findByText('Alumbrado público · Actualizada hace 2 h')).toBeInTheDocument()
    expect(screen.getByText('Sin categoría · Actualizada hace 2 h')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Cargar más incidencias' }))

    const contenedor = await screen.findByRole('link', { name: 'Contenedor desbordado' })
    expect(within(contenedor).getByText(/^Actualizada/)).toHaveTextContent(/^Actualizada hace 2 h$/)
    expect(screen.queryByText(/Categoría 9/)).not.toBeInTheDocument()
    expect(categories.calls).toBe(1)
  })

  it('si fallan las categorías, las tarjetas se muestran igualmente sin nombre de categoría (criterio 6)', async () => {
    incidentsRespond({ items: [FAROLA, PAPELERA], nextPageToken: null })
    const categories = categoriesRespond(() => problem(500, 'INTERNAL_ERROR'))
    renderApp('/incidents', 'CITIZEN')

    expect(await screen.findByRole('link', { name: 'Farola apagada en Larios' })).toBeInTheDocument()
    await waitFor(() => expect(categories.calls).toBe(1))
    expect(within(cards()[0]).getByText(/^Actualizada hace 2 h$/)).toBeInTheDocument()
    expect(screen.getByText('Sin categoría · Actualizada hace 2 h')).toBeInTheDocument()
    expect(screen.queryByText(/Alumbrado público/)).not.toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  // El ADMIN empieza en /admin (spec frontend/008): lo prueba navigation.test.tsx
  it.each<Role>(['OPERATOR', 'TECHNICIAN'])(
    'el personal (%s) acaba en /inbox y consulta la bandeja, no el listado ciudadano (criterio 7)',
    async role => {
      const incidents = incidentsRespond({ items: [FAROLA], nextPageToken: null })
      const categories = categoriesRespond()
      const inboxRequests: URLSearchParams[] = []
      server.use(
        http.get('*/api/v1/departments', () => HttpResponse.json([])),
        http.get('*/api/v1/search/districts', () => HttpResponse.json([])),
        http.get('*/api/v1/search/incidents', ({ request }) => {
          inboxRequests.push(new URL(request.url).searchParams)
          return HttpResponse.json({ items: [], nextPageToken: null })
        }),
      )
      const router = renderApp('/incidents', role)

      expect(await screen.findByRole('heading', { level: 1, name: 'Bandeja' })).toBeInTheDocument()
      expect(router.state.location.pathname).toBe('/inbox')
      expect(incidents.requests).toHaveLength(0)
      await waitFor(() => {
        expect(categories.calls).toBe(1)
        expect(inboxRequests).toHaveLength(1)
      })
    },
  )

  it('la carga y el error se anuncian en una región aria-live, y la pantalla ya no es un hueco (criterio 8)', async () => {
    let release!: () => void
    const gate = new Promise<void>(resolve => { release = resolve })
    incidentsRespond(async () => {
      await gate
      return problem(500, 'INTERNAL_ERROR')
    })
    categoriesRespond()
    renderApp('/incidents', 'CITIZEN')

    const loading = await screen.findByText('Cargando incidencias…')
    const region = loading.closest<HTMLElement>('[aria-live="polite"]')
    expect(region).not.toBeNull()
    expect(within(region!).getByRole('status')).toBe(loading)
    release()

    const alert = await screen.findByRole('alert')
    expect(alert.closest('[aria-live="polite"]')).not.toBeNull()
    expect(screen.queryByText('En construcción')).not.toBeInTheDocument()
  })
})
