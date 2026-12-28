import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import { incident, installDetail, problem, respondActions } from './testFixtures'

vi.mock('./IncidentLocation', () => ({ IncidentLocation: () => <section aria-label="Ubicación de la incidencia">Ubicación</section> }))
vi.mock('../../urbancontext/ContextMap', () => ({ ContextMap: () => <div>Mapa de Málaga</div> }))

// Ana reportó la 101 y Luis, la 102; sus ids de usuario no deben verse en ningún sitio
const ANA = 7001
const LUIS = 7002
const fromLuis = { id: 102, reporterId: LUIS, title: 'No funciona la farola', description: 'Está junto al portal 4.', categoryId: 7,
  latitude: 36.7213, longitude: -4.4214, locationSource: 'MANUAL', accuracyMeters: null, normalizedAddress: null, createdAt: '2026-10-31T09:00:00Z' }
const fromAna = { ...fromLuis, id: 101, reporterId: ANA, title: 'Farola apagada en Larios', description: 'Lleva dos noches así.',
  normalizedAddress: 'Calle Larios, 4', createdAt: '2026-10-30T10:00:00Z' }

const respondIncident = (changes: Record<string, unknown> = {}) => server.use(http.get('*/api/v1/incidents/42', () =>
  HttpResponse.json({ ...incident, reporterId: ANA, status: 'VALIDATED', reportCount: 2, ...changes })))
const reportsRequested = vi.fn()

const card = () => screen.findByRole('region', { name: /^Reportes/ })

startApiServer()
beforeEach(() => {
  reportsRequested.mockClear()
  installDetail()
  respondActions([])
  respondIncident()
  server.use(http.get('*/api/v1/incidents/42/urban-context', () => problem(404, 'URBAN_CONTEXT_NOT_FOUND')),
    http.get('*/api/v1/incidents/42/reports', ({ request }) => {
      reportsRequested(new URL(request.url).search)
      return HttpResponse.json({ items: [fromLuis, fromAna] })
    }))
})

describe('Ver los reportes (spec frontend/023)', () => {
  it.each(['OPERATOR', 'TECHNICIAN', 'ADMIN'] as const)('criterio 1: %s ve el número y los dos reportes, sin saber de quién son', async role => {
    renderApp('/incidents/42', role)
    const region = await card()
    expect(within(region).getByRole('heading', { name: 'Reportes (2)' })).toBeInTheDocument()
    expect(screen.getByText(/· 2 reportes$/)).toBeInTheDocument()

    const [first, second] = await within(region).findAllByRole('listitem')
    expect(first).toHaveTextContent('Reporte 102')
    expect(first).toHaveTextContent('No funciona la farola')
    expect(first).toHaveTextContent('Está junto al portal 4.')
    expect(first).toHaveTextContent('36.72130, -4.42140')
    expect(second).toHaveTextContent('Reporte 101')
    expect(second).toHaveTextContent('Calle Larios, 4')
    expect(second).not.toHaveTextContent('36.72130')
    expect(first.querySelector('time')).toHaveAttribute('dateTime', fromLuis.createdAt)
    expect(document.body.textContent).not.toMatch(/7001|7002/)
    expect(reportsRequested).toHaveBeenCalledExactlyOnceWith('?pageSize=100')
  })

  it('criterio 2: con un solo reporte dice el número y no pide la lista', async () => {
    respondIncident({ reportCount: 1 })
    renderApp('/incidents/42', 'OPERATOR')
    expect(await screen.findByText(/· 1 reporte$/)).toBeInTheDocument()
    expect(await screen.findByText('Sin cambios de prioridad')).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: /^Reportes/ })).not.toBeInTheDocument()
    expect(reportsRequested).not.toHaveBeenCalled()
  })

  it('criterio 3: el ciudadano no ve ni el número ni la lista, y no se pide', async () => {
    respondIncident({ reporterId: 1, reportCount: null })
    renderApp('/incidents/42', 'CITIZEN')
    expect(await screen.findByText('No hay comentarios.')).toBeInTheDocument()
    expect(screen.queryByText(/\d reportes?/)).not.toBeInTheDocument()
    expect(screen.queryByRole('region', { name: /^Reportes/ })).not.toBeInTheDocument()
    expect(reportsRequested).not.toHaveBeenCalled()
  })

  it('criterio 4: «Cargar más reportes» añade los siguientes', async () => {
    server.use(http.get('*/api/v1/incidents/42/reports', ({ request }) =>
      HttpResponse.json(new URL(request.url).searchParams.get('pageToken') === 'siguiente'
        ? { items: [fromAna] } : { items: [fromLuis], nextPageToken: 'siguiente' })))
    renderApp('/incidents/42', 'OPERATOR')
    await userEvent.click(await screen.findByRole('button', { name: 'Cargar más reportes' }))
    const region = await card()
    await waitFor(() => expect(within(region).getAllByRole('listitem')).toHaveLength(2))
    expect(screen.queryByRole('button', { name: 'Cargar más reportes' })).not.toBeInTheDocument()
  })

  it('criterio 5: si la lista falla, lo explica, se puede reintentar y el resto del detalle sigue', async () => {
    server.use(http.get('*/api/v1/incidents/42/reports', () => problem(500, 'INTERNAL_ERROR'), { once: true }))
    renderApp('/incidents/42', 'OPERATOR')
    const region = await card()
    expect(await within(region).findByRole('alert')).toHaveTextContent('Ha fallado algo en el servidor.')
    expect(screen.getByRole('heading', { name: incident.title })).toBeInTheDocument()
    expect(await screen.findByText('No hay comentarios.')).toBeInTheDocument()

    await userEvent.click(within(region).getByRole('button', { name: 'Reintentar reportes' }))
    expect(await within(region).findAllByRole('listitem')).toHaveLength(2)
    expect(within(region).queryByRole('alert')).not.toBeInTheDocument()
  })
})

describe('Quién escribió cada comentario (spec frontend/023, criterio 6)', () => {
  const comment = (id: number, authorId: number, body: string) => ({ id, authorId, body, createdAt: '2026-10-31T10:00:00Z' })
  const authorOf = async (body: string) => (await screen.findByText(body)).closest('li')!
  beforeEach(() => server.use(http.get('*/api/v1/incidents/42/comments', () => HttpResponse.json({ items: [
    comment(1, ANA, 'Soy Ana'), comment(2, LUIS, 'Soy Luis'), comment(3, 3, 'Vamos mañana'),
  ] }))))

  it('los dos reportantes salen como «Persona que reportó» y el personal, como «Personal»', async () => {
    renderApp('/incidents/42', 'OPERATOR')
    await within(await card()).findAllByRole('listitem')
    await waitFor(async () => expect(await authorOf('Soy Luis')).toHaveTextContent(/^Persona que reportó/))
    expect(await authorOf('Soy Ana')).toHaveTextContent(/^Persona que reportó/)
    expect(await authorOf('Vamos mañana')).toHaveTextContent(/^Personal ·/)
  })

  it('si la lista falla, un autor que no se conoce no sale como «Personal»', async () => {
    server.use(http.get('*/api/v1/incidents/42/reports', () => problem(500, 'INTERNAL_ERROR')))
    renderApp('/incidents/42', 'OPERATOR')
    await within(await card()).findByRole('alert')
    expect(await authorOf('Soy Luis')).toHaveTextContent(/^Personal o persona que reportó/)
    expect(await authorOf('Soy Ana')).toHaveTextContent(/^Persona que reportó/)
  })

  it('si faltan páginas, tampoco, hasta que se cargan', async () => {
    server.use(http.get('*/api/v1/incidents/42/reports', ({ request }) =>
      HttpResponse.json(new URL(request.url).searchParams.get('pageToken') ? { items: [fromLuis] } : { items: [fromAna], nextPageToken: 'siguiente' })))
    renderApp('/incidents/42', 'OPERATOR')
    const more = await screen.findByRole('button', { name: 'Cargar más reportes' })
    expect(await authorOf('Soy Luis')).toHaveTextContent(/^Personal o persona que reportó/)
    await userEvent.click(more)
    await waitFor(async () => expect(await authorOf('Soy Luis')).toHaveTextContent(/^Persona que reportó/))
  })
})
