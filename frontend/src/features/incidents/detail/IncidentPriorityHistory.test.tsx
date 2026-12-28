import { act, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { server, startApiServer } from '../../../test/server'
import { IncidentPriorityHistory } from './IncidentPriorityHistory'
import { incident, problem } from './testFixtures'

startApiServer()
const change = { id: 2, incidentId: 42, oldPriority: 'LOW', newPriority: 'HIGH', actor: { type: 'SELF' }, assisted: false,
  reason: 'Mayor riesgo', createdAt: '2026-12-01T10:00:00Z' }
const detail = { ...incident, uuid: '3f2b8c1e-5a4d-4e7b-9c1a-2d6e8f0a1b34', status: 'RESOLVED' as const, priority: 'MEDIUM' as const,
  locationSource: 'MANUAL' as const, accuracyMeters: 0, normalizedAddress: 'Calle de prueba' }
const mount = () => render(<IncidentPriorityHistory incident={detail} />)

describe('Prioridad del detalle', () => {
  it('muestra prioridades, motivo seguro, actor y fecha en el orden del servidor', async () => {
    server.use(http.get('*/api/v1/incidents/42/priority-changes', () => HttpResponse.json({ items: [
      change, { ...change, id: 1, oldPriority: null, actor: { type: 'SYSTEM' }, reason: '<img src=x onerror=alert(1)>', createdAt: incident.createdAt },
    ] })))
    mount()
    await screen.findByText('Mayor riesgo')
    const rows = within(screen.getByRole('list', { name: 'Cambios de prioridad' })).getAllByRole('listitem')
    expect(within(rows[0]).getByText('Baja')).toBeInTheDocument()
    expect(within(rows[0]).getByText('Alta')).toBeInTheDocument()
    expect(within(rows[0]).getByText(/Tú/)).toBeInTheDocument()
    expect(rows[0].querySelector('time')).toHaveAttribute('dateTime', change.createdAt)
    expect(within(rows[1]).getByText('Sin prioridad asignada')).toBeInTheDocument()
    expect(within(rows[1]).getByText(/El sistema/)).toBeInTheDocument()
    expect(within(rows[1]).getByText('<img src=x onerror=alert(1)>')).toBeInTheDocument()
    expect(rows[1].querySelector('img')).toBeNull()
  })
  it.each([
    [{ type: 'STAFF', name: 'Ana López', role: 'OPERATOR' }, 'Ana López · Operador'],
    [{ type: 'STAFF', name: null, role: null }, 'El personal'],
    [{ type: 'STAFF' }, 'El personal'],
  ])('dice quién la cambió (%j) con la hora exacta', async (actor, label) => {
    server.use(http.get('*/api/v1/incidents/42/priority-changes', () => HttpResponse.json({ items: [{ ...change, actor }] })))
    mount()
    await screen.findByText('Mayor riesgo')
    const time = screen.getByRole('list', { name: 'Cambios de prioridad' }).querySelector('time')!
    expect(time).toHaveTextContent('1 dic 2026, 11:00')
    expect(time.closest('small')).toHaveTextContent(`${label} · `)
  })
  it('marca como "Sugerida" solo la prioridad que lo fue', async () => {
    server.use(http.get('*/api/v1/incidents/42/priority-changes', () => HttpResponse.json({ items: [
      { ...change, assisted: true }, { ...change, id: 1, reason: 'Inicial' },
    ] })))
    mount()
    await screen.findByText('Mayor riesgo')
    const rows = within(screen.getByRole('list', { name: 'Cambios de prioridad' })).getAllByRole('listitem')
    expect(within(rows[0]).getByText('Sugerida')).toBeInTheDocument()
    expect(within(rows[1]).queryByText('Sugerida')).not.toBeInTheDocument()
  })
  it('pide seis filas, preserva cursor opaco, elimina repetidas y termina la paginación', async () => {
    const queries: URLSearchParams[] = []
    server.use(http.get('*/api/v1/incidents/42/priority-changes', ({ request }) => {
      const query = new URL(request.url).searchParams; queries.push(query)
      return HttpResponse.json(query.has('pageToken') ? { items: [change, { ...change, id: 1, reason: 'Inicial' }] }
        : { items: [change], nextPageToken: 'opaque +/=' })
    }))
    mount()
    await userEvent.click(await screen.findByRole('button', { name: 'Cargar más cambios de prioridad' }))
    await screen.findByText('Inicial')
    expect(queries.map(query => query.get('pageSize'))).toEqual(['6', '6'])
    expect(queries.map(query => query.get('pageToken'))).toEqual([null, 'opaque +/='])
    expect(screen.getAllByText('Mayor riesgo')).toHaveLength(1)
    expect(screen.queryByRole('button', { name: 'Cargar más cambios de prioridad' })).not.toBeInTheDocument()
  })
  it('vacío confirmado tiene su mensaje propio', async () => {
    server.use(http.get('*/api/v1/incidents/42/priority-changes', () => HttpResponse.json({ items: [] })))
    mount()
    expect(await screen.findByText('Sin cambios de prioridad')).toBeInTheDocument()
  })
  it('fallo inicial no es un vacío y reintenta con teclado', async () => {
    let fail = true
    server.use(http.get('*/api/v1/incidents/42/priority-changes', () => fail ? problem(500, 'INTERNAL_ERROR') : HttpResponse.json({ items: [change] })))
    mount()
    const button = await screen.findByRole('button', { name: 'Reintentar cambios de prioridad' })
    expect(screen.queryByText('Sin cambios de prioridad')).not.toBeInTheDocument()
    fail = false
    button.focus()
    await userEvent.keyboard('{Enter}')
    expect(await screen.findByText('Mayor riesgo')).toBeInTheDocument()
  })
  it.each([401, 403, 404])('retira filas protegidas si una página posterior responde %s', async status => {
    server.use(http.get('*/api/v1/incidents/42/priority-changes', ({ request }) => {
      return new URL(request.url).searchParams.has('pageToken') ? problem(status, status === 401 ? 'UNAUTHENTICATED' : status === 404 ? 'INCIDENT_NOT_FOUND' : 'FORBIDDEN')
        : HttpResponse.json({ items: [change], nextPageToken: 'next' })
    }))
    mount()
    await screen.findByText('Mayor riesgo')
    await userEvent.click(await screen.findByRole('button', { name: 'Cargar más cambios de prioridad' }))
    await screen.findByRole('button', { name: 'Reintentar cambios de prioridad' })
    expect(screen.queryByText('Mayor riesgo')).not.toBeInTheDocument()
    expect(screen.queryByText('Sin cambios de prioridad')).not.toBeInTheDocument()
  })
  it('fallo temporal de una página conserva filas y reintenta el mismo cursor', async () => {
    let fail = true
    const tokens: (string | null)[] = []
    server.use(http.get('*/api/v1/incidents/42/priority-changes', ({ request }) => {
      const token = new URL(request.url).searchParams.get('pageToken'); tokens.push(token)
      return !token ? HttpResponse.json({ items: [change], nextPageToken: 'next' })
        : fail ? problem(500, 'INTERNAL_ERROR') : HttpResponse.json({ items: [{ ...change, id: 1, reason: 'Anterior' }] })
    }))
    mount()
    await userEvent.click(await screen.findByRole('button', { name: 'Cargar más cambios de prioridad' }))
    await screen.findByRole('button', { name: 'Reintentar cambios de prioridad' })
    expect(screen.getByText('Mayor riesgo')).toBeInTheDocument()
    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar cambios de prioridad' }))
    await screen.findByText('Anterior')
    expect(tokens).toEqual([null, 'next', 'next'])
  })
  it('tras denegación reintenta desde cero sin reaparecer filas anteriores durante la carga', async () => {
    let release!: () => void
    const pending = new Promise<void>(resolve => { release = resolve })
    const tokens: (string | null)[] = []
    server.use(http.get('*/api/v1/incidents/42/priority-changes', async ({ request }) => {
      const token = new URL(request.url).searchParams.get('pageToken'); tokens.push(token)
      if (token) return problem(403, 'FORBIDDEN')
      if (tokens.length > 1) { await pending; return HttpResponse.json({ items: [] }) }
      return HttpResponse.json({ items: [change], nextPageToken: 'next' })
    }))
    mount()
    await userEvent.click(await screen.findByRole('button', { name: 'Cargar más cambios de prioridad' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Reintentar cambios de prioridad' }))
    await waitFor(() => expect(tokens).toEqual([null, 'next', null]))
    expect(screen.queryByText('Mayor riesgo')).not.toBeInTheDocument()
    await act(async () => { release(); await pending })
    expect(await screen.findByText('Sin cambios de prioridad')).toBeInTheDocument()
  })
  it('cursor inválido reinicia sin mezclar páginas', async () => {
    const tokens: (string | null)[] = []
    server.use(http.get('*/api/v1/incidents/42/priority-changes', ({ request }) => {
      const token = new URL(request.url).searchParams.get('pageToken'); tokens.push(token)
      return token ? problem(400, 'INVALID_PAGE_TOKEN')
        : HttpResponse.json({ items: [{ ...change, reason: tokens.length === 1 ? 'Antiguo' : 'Actual' }], nextPageToken: 'caducado' })
    }))
    mount()
    await userEvent.click(await screen.findByRole('button', { name: 'Cargar más cambios de prioridad' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Volver a cargar' }))
    await screen.findByText('Actual')
    expect(screen.queryByText('Antiguo')).not.toBeInTheDocument()
    expect(tokens).toEqual([null, 'caducado', null])
  })
  it('descarta una página pendiente tras desmontar', async () => {
    let release!: () => void
    const pending = new Promise<void>(resolve => { release = resolve })
    const started = vi.fn()
    server.use(http.get('*/api/v1/incidents/42/priority-changes', async () => {
      started(); await pending
      return HttpResponse.json({ items: [change] })
    }))
    const view = mount()
    await waitFor(() => expect(started).toHaveBeenCalled())
    view.unmount()
    await act(async () => { release(); await pending })
    expect(screen.queryByText('Mayor riesgo')).not.toBeInTheDocument()
  })
})
