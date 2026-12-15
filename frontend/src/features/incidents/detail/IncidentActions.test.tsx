import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { delay, http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import { incident, installDetail, problem } from './testFixtures'

vi.mock('./IncidentLocation', () => ({ IncidentLocation: () => <div>Ubicación</div> }))
vi.mock('../../urbancontext/ContextMap', () => ({ ContextMap: () => <div>Mapa de Málaga</div> }))
startApiServer()
beforeEach(() => {
  installDetail()
  server.use(http.get('*/api/v1/incidents/42/urban-context', () => problem(404, 'URBAN_CONTEXT_NOT_FOUND')))
})

describe('Montaje de los componentes reales de P3 en P5', () => {
  it.each([
    ['OPERATOR', 'REPORTED', 'Validar', 'validate', 'VALIDATED', 'Validada', 'Incidencia validada.'],
    ['TECHNICIAN', 'IN_PROGRESS', 'Registrar resolución', 'resolve', 'RESOLVED', 'Resuelta', 'Incidencia resuelta.'],
  ] as const)('%s actualiza detalle e historial y conserva la confirmación', async (role, initial, button, action, next, badge, confirmation) => {
    let changed = false
    let queries = 0
    server.use(http.get('*/api/v1/incidents/42/assignments', () => HttpResponse.json({ items: [{ id: 8, technicianId: 3, departmentId: 7, endedAt: null }] })),
      http.get('*/api/v1/departments/7', () => HttpResponse.json({ id: 7, name: 'Departamento de prueba' })),
      http.get('*/api/v1/incidents/42', async () => {
      queries++; if (changed) await delay(50)
      return HttpResponse.json({ ...incident, status: changed ? next : initial, priority: null })
    }), http.get('*/api/v1/incidents/42/status-changes', () => HttpResponse.json({ items: changed ? [
      { id: 19, fromStatus: initial, toStatus: next, actorId: role === 'OPERATOR' ? 2 : 3, reason: 'Motivo de integración', createdAt: incident.updatedAt },
    ] : [] })), http.post('*/api/v1/incidents/:action', async ({ request }) => {
      expect(new URL(request.url).pathname).toBe(`/api/v1/incidents/42:${action}`)
      expect(request.headers.get('Authorization')).toBe(role === 'OPERATOR' ? 'Bearer token-2' : 'Bearer token-3')
      expect(await request.json()).toEqual({ reason: 'Motivo de integración' })
      changed = true
      return HttpResponse.json({ ...incident, status: next })
    }))
    renderApp('/incidents/42', role)
    const actionButton = await screen.findByRole('button', { name: button })
    await waitFor(() => expect(actionButton).toBeEnabled())
    await userEvent.click(actionButton)
    await userEvent.type(screen.getByLabelText(action === 'resolve' ? 'Nota de resolución' : 'Motivo'), 'Motivo de integración')
    await userEvent.click(screen.getByRole('button', { name: action === 'resolve' ? 'Confirmar resolución' : 'Confirmar' }))
    expect(await screen.findByText(confirmation)).toBeInTheDocument()
    expect(await screen.findByText(badge, { selector: '.up-badge' })).toBeInTheDocument()
    expect(await screen.findByText('Motivo de integración', { selector: '.id-prose' })).toBeInTheDocument()
    expect(screen.getByText(confirmation)).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: button })).not.toBeInTheDocument()
    expect(queries).toBe(2)
  })
  it('reabrir como ciudadano conserva ReopenAction tras RESOLVED → REOPENED y otra recarga', async () => {
    let changed = false
    let queries = 0
    const post = vi.fn(async ({ request }: { request: Request }) => {
      expect(await request.json()).toEqual({ reason: 'Sigue sin funcionar' })
      changed = true
      return HttpResponse.json({ ...incident, status: 'REOPENED' })
    })
    server.use(http.get('*/api/v1/incidents/42', async () => {
      queries++; if (changed) await delay(50)
      return HttpResponse.json({ ...incident, status: changed ? 'REOPENED' : 'RESOLVED' })
    }), http.post('*/api/v1/incidents/42\\:reopen', post))
    renderApp('/incidents/42', 'CITIZEN')
    await userEvent.click(await screen.findByRole('button', { name: 'Reabrir incidencia' }))
    await userEvent.type(screen.getByLabelText('Motivo'), 'Sigue sin funcionar')
    await userEvent.click(screen.getByRole('button', { name: 'Reabrir incidencia' }))
    expect(await screen.findByText('Reabierta', { selector: '.up-badge' })).toBeInTheDocument()
    expect(screen.getAllByText('Incidencia reabierta.')).toHaveLength(1)
    expect(screen.queryByRole('button', { name: 'Reabrir incidencia' })).not.toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar incidencia' }))
    await waitFor(() => expect(queries).toBe(3))
    expect(screen.getByText('Incidencia reabierta.')).toBeInTheDocument()
    expect(post).toHaveBeenCalledTimes(1)
  })
  it('ADMIN consulta sin acciones del personal ni reapertura', async () => {
    renderApp('/incidents/42', 'ADMIN')
    await screen.findByRole('heading', { name: incident.title })
    expect(screen.queryByRole('heading', { name: 'Acciones del personal' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Reabrir incidencia' })).not.toBeInTheDocument()
  })
  it('el ciudadano no ve reapertura fuera de RESOLVED', async () => {
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, status: 'REPORTED' })))
    renderApp('/incidents/42', 'CITIZEN')
    await screen.findByRole('heading', { name: incident.title })
    expect(screen.queryByRole('button', { name: 'Reabrir incidencia' })).not.toBeInTheDocument()
  })
  it('el ciudadano dueño de una RESOLVED ve "Sí, está resuelta" junto a "Reabrir incidencia" (spec lifecycle/016)', async () => {
    renderApp('/incidents/42', 'CITIZEN')
    expect(await screen.findByRole('button', { name: 'Sí, está resuelta' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reabrir incidencia' })).toBeInTheDocument()
  })
  it.each([
    ['CITIZEN', 'IN_PROGRESS', 1],
    ['CITIZEN', 'CLOSED', 1],
    ['CITIZEN', 'RESOLVED', 99],
    ['OPERATOR', 'RESOLVED', 1],
    ['ADMIN', 'RESOLVED', 1],
  ] as const)('%s no ve confirmar en una %s del usuario %i (spec lifecycle/016, criterio 15)', async (role, status, reporterId) => {
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, status, reporterId })))
    renderApp('/incidents/42', role)
    await screen.findByRole('heading', { name: incident.title })
    expect(screen.queryByRole('button', { name: 'Sí, está resuelta' })).not.toBeInTheDocument()
  })
})
