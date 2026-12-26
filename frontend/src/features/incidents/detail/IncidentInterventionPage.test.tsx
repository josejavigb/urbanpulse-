import { render, screen, waitFor } from '@testing-library/react'
import { File as NodeFile } from 'node:buffer'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer, users } from '../../../test/server'
import { SessionContext, type Session } from '../../../session/context'
import { IncidentDetailPage } from './IncidentDetailPage'
import { incident, installDetail, problem, respondActions } from './testFixtures'

vi.mock('./IncidentLocation', () => ({ IncidentLocation: () => <section aria-label="Ubicación de la incidencia">Málaga</section> }))
startApiServer()
beforeEach(async () => {
  const form = await new Response('a=b', { headers: { 'Content-Type': 'application/x-www-form-urlencoded' } }).formData()
  vi.stubGlobal('FormData', form.constructor); vi.stubGlobal('File', NodeFile)
  installDetail()
  respondActions(['RESOLVE'])
  server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, status: 'IN_PROGRESS' })),
    http.get('*/api/v1/incidents/42/assignments', () => HttpResponse.json({ items: [{ id: 8, technicianId: 3, departmentId: 7, endedAt: null }] })),
    http.get('*/api/v1/departments/7', () => HttpResponse.json({ id: 7, name: 'Departamento de prueba' })))
})
afterEach(() => vi.unstubAllGlobals())
describe('Intervención integrada en el detalle', () => {
  it('regression: un técnico que no puede aportar no ve formularios ni ficha, y ve el resto del detalle', async () => {
    server.use(http.get('*/api/v1/incidents/42/assignments', () => HttpResponse.json({ items: [{ id: 8, technicianId: 9, departmentId: 7, endedAt: null }] })))
    respondActions([], false)
    renderApp('/incidents/42', 'TECHNICIAN')
    await screen.findByText('Los comentarios están disponibles solo para lectura.')
    expect(screen.queryByRole('heading', { name: 'Ficha de intervención' })).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Nuevo comentario')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Añadir foto o vídeo')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Registrar resolución' })).not.toBeInTheDocument()
    expect(screen.getByText('En curso', { selector: '.up-badge' })).toBeInTheDocument()
  })
  it('regression: un fallo al cargar las acciones no retira el borrador de la intervención y se reintenta', async () => {
    let fail = false
    server.use(http.get('*/api/v1/incidents/42/available-actions', () => fail ? problem(500, 'INTERNAL_ERROR')
      : HttpResponse.json({ actions: ['RESOLVE'], canContribute: true })))
    renderApp('/incidents/42', 'TECHNICIAN')
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Borrador conservado')
    fail = true
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar incidencia' }))
    await screen.findByRole('button', { name: 'Reintentar acciones' })
    expect(screen.getAllByRole('alert')).toHaveLength(1)
    expect(screen.getByLabelText('Comentario de intervención')).toHaveValue('Borrador conservado')
    expect(screen.getByRole('button', { name: 'Guardar intervención' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Registrar resolución' })).toBeDisabled()
    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar acciones' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Guardar intervención' })).toBeEnabled())
    expect(screen.getByLabelText('Comentario de intervención')).toHaveValue('Borrador conservado')
  })
  it('regression: resolver, reabrir, reasignar y empezar permite otra intervención sin salir del detalle', async () => {
    let current = { ...incident, status: 'IN_PROGRESS', updatedAt: '2026-12-04T10:00:00Z' }
    let assignmentId = 8
    // Se reasigna al departamento 2, uno de los de la técnica: solo así ve "Empezar" (spec lifecycle/010)
    let departmentId = 7
    const assignments = vi.fn(() => HttpResponse.json({ items: [{ id: assignmentId, technicianId: 3, departmentId, endedAt: null }] }))
    const comment = vi.fn(() => HttpResponse.json({ id: 99 }, { status: 201 }))
    const resolve = vi.fn(() => {
      current = { ...current, status: 'RESOLVED', updatedAt: '2026-12-04T10:01:00Z' }
      return HttpResponse.json(current)
    })
    const start = vi.fn(() => {
      current = { ...current, status: 'IN_PROGRESS', updatedAt: '2026-12-04T10:04:00Z' }
      return HttpResponse.json(current)
    })
    // Lo que respondería el servidor a esta técnica en cada estado
    const offered: Record<string, { actions: string[]; canContribute: boolean }> = {
      IN_PROGRESS: { actions: ['RESOLVE'], canContribute: true }, RESOLVED: { actions: [], canContribute: true },
      REOPENED: { actions: [], canContribute: true }, ASSIGNED: { actions: ['START'], canContribute: false },
    }
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json(current)),
      http.get('*/api/v1/incidents/42/available-actions', () => HttpResponse.json(offered[current.status])),
      http.get('*/api/v1/incidents/42/assignments', assignments),
      http.post('*/api/v1/incidents/42/comments', comment),
      http.post(/\/api\/v1\/incidents\/42:resolve$/, resolve),
      http.post(/\/api\/v1\/incidents\/42:start$/, start),
      http.get('*/api/v1/departments/2', () => HttpResponse.json({ id: 2, name: 'Alumbrado público' })))
    renderApp('/incidents/42', 'TECHNICIAN')
    await waitFor(() => expect(screen.getByRole('button', { name: 'Registrar resolución' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Registrar resolución' }))
    await userEvent.type(screen.getByLabelText('Nota de resolución'), 'Reparación realizada')
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar resolución' }))
    await screen.findByText('Incidencia resuelta.')
    await screen.findByText('Resuelta', { selector: '.up-badge' })
    for (const [status, updatedAt] of [
      ['REOPENED', '2026-12-04T10:02:00Z'],
      ['ASSIGNED', '2026-12-04T10:03:00Z'],
    ]) {
      current = { ...current, status, updatedAt }
      if (status === 'ASSIGNED') {
        assignmentId = 9
        departmentId = 2
      }
      await userEvent.click(screen.getByRole('button', { name: 'Actualizar incidencia' }))
      await waitFor(() => expect(screen.queryByText('Actualizando incidencia…')).not.toBeInTheDocument())
    }
    await userEvent.click(await screen.findByRole('button', { name: 'Empezar' }))
    expect(start).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar' }))
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    expect(start).toHaveBeenCalledTimes(1)
    expect(screen.getByText('Incidencia empezada.')).toBeInTheDocument()
    expect(screen.queryByText('Incidencia resuelta.')).not.toBeInTheDocument()
    expect(assignments.mock.calls.length).toBeGreaterThan(1)
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Nueva visita tras reapertura')
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar incidencia' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Guardar intervención' })).toBeEnabled())
    expect(screen.getByLabelText('Comentario de intervención')).toHaveValue('Nueva visita tras reapertura')
    await userEvent.click(screen.getByRole('button', { name: 'Guardar intervención' }))
    await screen.findByText('Intervención guardada. El trabajo sigue en curso.')
    expect(comment).toHaveBeenCalledTimes(1)
    await waitFor(() => expect(screen.getByRole('button', { name: 'Registrar resolución' })).toBeEnabled())
    expect(resolve).toHaveBeenCalledTimes(1)
  })
  it('sustituye los formularios y resolución genéricos conservando las listas y ubicación', async () => {
    renderApp('/incidents/42', 'TECHNICIAN')
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    expect(screen.queryByLabelText('Nuevo comentario')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Añadir foto o vídeo')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Resolver' })).not.toBeInTheDocument()
    expect(screen.getAllByRole('button', { name: 'Registrar resolución' })).toHaveLength(1)
    expect(screen.getByRole('heading', { name: 'Fotos y vídeos' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Comentarios' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Historial' })).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Ubicación de la incidencia' })).toBeInTheDocument()
  })
  it('mantiene éxito parcial y archivo al refrescar; no repite el comentario', async () => {
    let failFile = true
    const comment = vi.fn(() => HttpResponse.json({ id: 99 }, { status: 201 }))
    const upload = vi.fn(() => failFile ? problem(413, 'PAYLOAD_TOO_LARGE') : HttpResponse.json({ id: 100 }, { status: 201 }))
    server.use(http.post('*/api/v1/incidents/42/comments', comment), http.post('*/api/v1/incidents/42/attachments', upload))
    renderApp('/incidents/42', 'TECHNICIAN')
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Falta una pieza')
    await userEvent.upload(screen.getByLabelText('Evidencia de intervención'), new NodeFile(['png'], 'visita.png', { type: 'image/png' }) as unknown as File)
    await userEvent.click(screen.getByRole('button', { name: 'Guardar intervención' }))
    await screen.findByText('Comentario guardado. La evidencia sigue pendiente.')
    await waitFor(() => expect(screen.getByRole('button', { name: 'Reintentar evidencia' })).toBeEnabled())
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar incidencia' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Reintentar evidencia' })).toBeEnabled())
    failFile = false
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar evidencia' }))
    await screen.findByText('Intervención guardada. El trabajo sigue en curso.')
    expect(comment).toHaveBeenCalledTimes(1)
    expect(upload).toHaveBeenCalledTimes(2)
    expect(screen.getByText('En curso', { selector: '.up-badge' })).toBeInTheDocument()
  })
  it('fallo temporal del detalle conserva borrador y deshabilita el envío hasta validar', async () => {
    let fail = false
    server.use(http.get('*/api/v1/incidents/42', () => fail ? problem(500, 'INTERNAL_ERROR') : HttpResponse.json({ ...incident, status: 'IN_PROGRESS' })))
    renderApp('/incidents/42', 'TECHNICIAN')
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Borrador conservado')
    fail = true
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar incidencia' }))
    await screen.findByRole('button', { name: 'Reintentar incidencia' })
    expect(screen.getByLabelText('Comentario de intervención')).toHaveValue('Borrador conservado')
    expect(screen.getByRole('button', { name: 'Guardar intervención' })).toBeDisabled()
    expect(screen.queryByLabelText('Nuevo comentario')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Añadir foto o vídeo')).not.toBeInTheDocument()
    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar incidencia' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Guardar intervención' })).toBeEnabled())
    expect(screen.getByLabelText('Comentario de intervención')).toHaveValue('Borrador conservado')
  })
  it.each([403, 404])('detalle refrescado %s retira el editor sin consultar asignaciones ni acciones', async status => {
    let fail = false
    const actions = vi.fn(() => HttpResponse.json({ actions: ['RESOLVE'], canContribute: true }))
    server.use(http.get('*/api/v1/incidents/42/available-actions', actions))
    const assignments = vi.fn(() => HttpResponse.json({ items: [{ technicianId: 3, endedAt: null }] }))
    server.use(http.get('*/api/v1/incidents/42', () => fail ? problem(status, status === 403 ? 'FORBIDDEN' : 'INCIDENT_NOT_FOUND') : HttpResponse.json({ ...incident, status: 'IN_PROGRESS' })),
      http.get('*/api/v1/incidents/42/assignments', assignments))
    renderApp('/incidents/42', 'TECHNICIAN')
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    const before = assignments.mock.calls.length
    const actionsBefore = actions.mock.calls.length
    fail = true
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar incidencia' }))
    await screen.findByRole('button', { name: 'Reintentar incidencia' })
    expect(screen.queryByLabelText('Comentario de intervención')).not.toBeInTheDocument()
    expect(assignments).toHaveBeenCalledTimes(before)
    expect(actions).toHaveBeenCalledTimes(actionsBefore)
  })
  it('otra identidad no hereda el borrador ni puede editar el trabajo', async () => {
    const session = (id: number): Session => ({ status: 'authenticated', user: { ...users.TECHNICIAN, id }, notice: null, loggedOut: false,
      login: vi.fn(), register: vi.fn(), logout: vi.fn() })
    const router = createMemoryRouter([{ path: '/incidents/:id', element: <IncidentDetailPage /> }], { initialEntries: ['/incidents/42'] })
    const view = render(<SessionContext value={session(3)}><RouterProvider router={router} /></SessionContext>)
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    await userEvent.type(screen.getByLabelText('Comentario de intervención'), 'Borrador privado')
    respondActions([], false)
    view.rerender(<SessionContext value={session(4)}><RouterProvider router={router} /></SessionContext>)
    await screen.findByText('Los comentarios están disponibles solo para lectura.')
    expect(screen.queryByLabelText('Comentario de intervención')).not.toBeInTheDocument()
    expect(screen.queryByDisplayValue('Borrador privado')).not.toBeInTheDocument()
  })
})
