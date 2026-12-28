import { act, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { server, startApiServer } from '../../../test/server'
import { IncidentDepartment } from './IncidentDepartment'
import { problem } from './testFixtures'

startApiServer()
const assignment = { id: 8, incidentId: 42, departmentId: 7, startedAt: '2026-12-01T10:00:00Z', endedAt: null }

describe('Departamento del detalle', () => {
  it.each([true, false])('muestra el nombre por ID aunque active=%s y pide solo una asignación', async active => {
    const queries: URLSearchParams[] = []
    server.use(http.get('*/api/v1/incidents/42/assignments', ({ request }) => {
      queries.push(new URL(request.url).searchParams)
      return HttpResponse.json({ items: [assignment], nextPageToken: 'no-recorrer' })
    }), http.get('*/api/v1/departments/7', () => HttpResponse.json({ id: 7, name: 'Alumbrado', active })))
    render(<IncidentDepartment incidentId={42} />)
    expect(await screen.findByText('Alumbrado')).toBeInTheDocument()
    expect(queries).toHaveLength(1)
    expect(queries[0].get('pageSize')).toBe('1')
    expect(queries[0].has('pageToken')).toBe(false)
  })
  it.each([{ items: [] }, { items: [{ ...assignment, endedAt: '2026-12-02T10:00:00Z' }] }])('sin fila activa no consulta el catálogo (%j)', async ({ items }) => {
    const catalog = vi.fn(() => HttpResponse.json({ id: 7, name: 'No mostrar' }))
    server.use(http.get('*/api/v1/incidents/42/assignments', () => HttpResponse.json({ items })),
      http.get('*/api/v1/departments/7', catalog))
    render(<IncidentDepartment incidentId={42} />)
    expect(await screen.findByText('Sin departamento asignado')).toBeInTheDocument()
    expect(screen.queryByText(/Encargada a/)).not.toBeInTheDocument()
    expect(catalog).not.toHaveBeenCalled()
  })
  it.each([
    [{ designatedTechnicianName: 'Luis Gómez' }, 'Encargada a: Luis Gómez'],
    [{ designatedTeamName: 'Brigada Norte' }, 'Encargada a: Brigada Norte'],
    [{ designatedTechnicianName: null, designatedTeamName: null }, 'Encargada a: Cualquiera del departamento'],
    [{}, 'Encargada a: Cualquiera del departamento'],
  ])('dice a quién está encargada (%j)', async (designee, text) => {
    server.use(http.get('*/api/v1/incidents/42/assignments', () => HttpResponse.json({ items: [{ ...assignment, ...designee }] })),
      http.get('*/api/v1/departments/7', () => HttpResponse.json({ id: 7, name: 'Alumbrado' })))
    render(<IncidentDepartment incidentId={42} />)
    expect(screen.getByRole('heading', { name: 'Asignación' })).toBeInTheDocument()
    expect(await screen.findByText(text)).toBeInTheDocument()
    expect(screen.queryByText(/La empezó/)).not.toBeInTheDocument()
  })
  it('dice quién la empezó', async () => {
    server.use(http.get('*/api/v1/incidents/42/assignments', () => HttpResponse.json({ items: [
      { ...assignment, designatedTeamName: 'Brigada Norte', acceptedByName: 'Luis Gómez' },
    ] })), http.get('*/api/v1/departments/7', () => HttpResponse.json({ id: 7, name: 'Alumbrado' })))
    render(<IncidentDepartment incidentId={42} />)
    expect(await screen.findByText('La empezó: Luis Gómez')).toBeInTheDocument()
    expect(screen.getByText('Encargada a: Brigada Norte')).toBeInTheDocument()
  })
  it('error del nombre conserva el ID y reintenta solo el nombre', async () => {
    const assignments = vi.fn(() => HttpResponse.json({ items: [assignment] }))
    let fail = true
    server.use(http.get('*/api/v1/incidents/42/assignments', assignments),
      http.get('*/api/v1/departments/7', () => fail ? problem(500, 'INTERNAL_ERROR') : HttpResponse.json({ id: 7, name: 'Alumbrado' })))
    render(<IncidentDepartment incidentId={42} />)
    await screen.findByRole('button', { name: 'Reintentar nombre del departamento' })
    expect(screen.getByText('Departamento 7')).toBeInTheDocument()
    expect(screen.queryByText('Sin departamento asignado')).not.toBeInTheDocument()
    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar nombre del departamento' }))
    expect(await screen.findByText('Alumbrado')).toBeInTheDocument()
    expect(assignments).toHaveBeenCalledTimes(1)
  })
  it.each([[500, 'INTERNAL_ERROR'], [403, 'FORBIDDEN'], [404, 'INCIDENT_NOT_FOUND']])('error del historial %s no es un vacío y permite reintentar', async (status, code) => {
    let fail = true
    server.use(http.get('*/api/v1/incidents/42/assignments', () => fail ? problem(status as number, code as string) : HttpResponse.json({ items: [] })))
    render(<IncidentDepartment incidentId={42} />)
    await screen.findByRole('button', { name: 'Reintentar departamento' })
    expect(screen.queryByText('Sin departamento asignado')).not.toBeInTheDocument()
    expect(screen.queryByText('DETALLE INTERNO')).not.toBeInTheDocument()
    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar departamento' }))
    expect(await screen.findByText('Sin departamento asignado')).toBeInTheDocument()
  })
  it.each(['assignments', 'department'])('cancela una respuesta tardía de %s al desmontar', async stage => {
    let release!: () => void
    const pending = new Promise<void>(resolve => { release = resolve })
    const catalog = vi.fn(async () => {
      if (stage === 'department') await pending
      return HttpResponse.json({ id: 7, name: 'Nombre anterior' })
    })
    const started = vi.fn()
    server.use(http.get('*/api/v1/incidents/42/assignments', async () => {
      started()
      if (stage === 'assignments') await pending
      return HttpResponse.json({ items: [assignment] })
    }), http.get('*/api/v1/departments/7', catalog))
    const view = render(<IncidentDepartment incidentId={42} />)
    await waitFor(() => expect(stage === 'department' ? catalog : started).toHaveBeenCalled())
    view.unmount()
    await act(async () => { release(); await pending })
    if (stage === 'assignments') expect(catalog).not.toHaveBeenCalled()
    expect(screen.queryByText('Nombre anterior')).not.toBeInTheDocument()
  })
})
