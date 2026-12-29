import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { delay, http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import { incident, installDetail, problem, respondActions } from './testFixtures'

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
    server.use(http.get('*/api/v1/incidents/42/available-actions', () => HttpResponse.json(
      { actions: changed ? [] : [action === 'resolve' ? 'RESOLVE' : 'VALIDATE'], canContribute: true })),
    http.get('*/api/v1/incidents/42/assignments', () => HttpResponse.json({ items: [{ id: 8, departmentId: 7, endedAt: null }] })),
      http.get('*/api/v1/departments/7', () => HttpResponse.json({ id: 7, name: 'Departamento de prueba' })),
      http.get('*/api/v1/incidents/42', async () => {
      queries++; if (changed) await delay(50)
      return HttpResponse.json({ ...incident, status: changed ? next : initial, priority: null })
    }), http.get('*/api/v1/incidents/42/status-changes', () => HttpResponse.json({ items: changed ? [
      { id: 19, fromStatus: initial, toStatus: next, actor: { type: 'SELF' }, reason: 'Motivo de integración', createdAt: incident.updatedAt },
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
    await waitFor(() => expect(screen.queryByRole('button', { name: button })).not.toBeInTheDocument())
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
    }), http.get('*/api/v1/incidents/42/available-actions', () => HttpResponse.json(
      { actions: changed ? [] : ['REOPEN', 'CONFIRM'], canContribute: true })),
    http.post('*/api/v1/incidents/42\\:reopen', post))
    renderApp('/incidents/42', 'CITIZEN')
    await userEvent.click(await screen.findByRole('button', { name: 'No, reabrir' }))
    await userEvent.type(screen.getByLabelText('Motivo'), 'Sigue sin funcionar')
    await userEvent.click(screen.getByRole('button', { name: 'Reabrir incidencia' }))
    expect(await screen.findByText('Reabierta', { selector: '.up-badge' })).toBeInTheDocument()
    expect(screen.getAllByText('Incidencia reabierta.')).toHaveLength(1)
    await waitFor(() => expect(screen.queryByRole('button', { name: 'No, reabrir' })).not.toBeInTheDocument())
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar incidencia' }))
    await waitFor(() => expect(queries).toBe(3))
    expect(screen.getByText('Incidencia reabierta.')).toBeInTheDocument()
    expect(post).toHaveBeenCalledTimes(1)
  })
  it('ADMIN consulta sin acciones del personal, reapertura ni formularios', async () => {
    respondActions([], false)
    renderApp('/incidents/42', 'ADMIN')
    await screen.findByText('Los comentarios están disponibles solo para lectura.')
    expect(screen.queryByLabelText('Nuevo comentario')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Añadir foto o vídeo')).not.toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Acciones del personal' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'No, reabrir' })).not.toBeInTheDocument()
  })
  it('el ciudadano no ve reapertura fuera de RESOLVED', async () => {
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, status: 'REPORTED' })))
    respondActions([])
    renderApp('/incidents/42', 'CITIZEN')
    await screen.findByLabelText('Nuevo comentario')
    expect(screen.queryByRole('button', { name: 'No, reabrir' })).not.toBeInTheDocument()
  })
  it('el ciudadano dueño de una RESOLVED ve "Sí, está arreglada" junto a "No, reabrir" (spec lifecycle/016)', async () => {
    renderApp('/incidents/42', 'CITIZEN')
    expect(await screen.findByRole('button', { name: 'Sí, está arreglada' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'No, reabrir' })).toBeInTheDocument()
  })
  it.each([
    ['CITIZEN', 'IN_PROGRESS', 1, []],
    ['CITIZEN', 'CLOSED', 1, []],
    ['CITIZEN', 'RESOLVED', 99, []],
    ['OPERATOR', 'RESOLVED', 1, ['CLOSE', 'REOPEN', 'SET_PRIORITY']],
    ['ADMIN', 'RESOLVED', 1, []],
  ] as const)('%s no ve confirmar en una %s del usuario %i (spec lifecycle/016, criterio 15)', async (role, status, reporterId, actions) => {
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, status, reporterId })))
    respondActions([...actions])
    renderApp('/incidents/42', role)
    await screen.findByLabelText('Nuevo comentario')
    expect(screen.queryByRole('button', { name: 'Sí, está arreglada' })).not.toBeInTheDocument()
  })

  it.each([
    ['CITIZEN', ['CONFIRM'], ['Sí, está arreglada'], ['No, reabrir']],
    ['CITIZEN', ['REOPEN'], ['No, reabrir'], ['Sí, está arreglada']],
    // Combinaciones que la web no habría ofrecido en una RESOLVED: no decide ella
    ['OPERATOR', ['VALIDATE', 'START'], ['Validar', 'Empezar'], ['Cerrar', 'Reabrir', 'Cambiar prioridad']],
    ['TECHNICIAN', ['CLOSE'], ['Cerrar'], ['Empezar', 'Registrar resolución']],
  ] as const)('%s con %j pinta esos botones y ninguno más (spec lifecycle/023, criterio 20)', async (role, actions, shown, hidden) => {
    respondActions([...actions])
    renderApp('/incidents/42', role)
    for (const name of shown) expect(await screen.findByRole('button', { name })).toBeEnabled()
    for (const name of hidden) expect(screen.queryByRole('button', { name })).not.toBeInTheDocument()
  })
  it('un técnico que no puede aportar no ve formularios de comentario ni de archivo (spec lifecycle/023, criterio 21)', async () => {
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, status: 'ASSIGNED' })))
    respondActions(['START'], false)
    renderApp('/incidents/42', 'TECHNICIAN')
    expect(await screen.findByRole('button', { name: 'Empezar' })).toBeInTheDocument()
    expect(screen.getByText('Los comentarios están disponibles solo para lectura.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Nuevo comentario')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Añadir foto o vídeo')).not.toBeInTheDocument()
  })
  it.each(['CITIZEN', 'OPERATOR', 'TECHNICIAN', 'ADMIN'] as const)
  ('%s: si fallan las acciones se avisa, se reintenta y el resto del detalle se ve (spec lifecycle/023, criterio 24)', async role => {
    let fail = true
    server.use(http.get('*/api/v1/incidents/42/available-actions', () => fail ? problem(500, 'INTERNAL_ERROR')
      : HttpResponse.json({ actions: [], canContribute: true })))
    renderApp('/incidents/42', role)
    expect(await screen.findByText('No se han podido cargar las acciones.')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: incident.title })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Historial' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Nuevo comentario')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Añadir foto o vídeo')).not.toBeInTheDocument()
    expect(screen.queryByText('Los comentarios están disponibles solo para lectura.')).not.toBeInTheDocument()
    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar acciones' }))
    expect(await screen.findByLabelText('Nuevo comentario')).toBeEnabled()
    expect(screen.queryByText('No se han podido cargar las acciones.')).not.toBeInTheDocument()
  })
  it('regression: al actualizar tras un 409, el ciudadano que se queda sin acciones no ve la tarjeta vacía (spec lifecycle/023, criterio 26)', async () => {
    let changed = false
    server.use(http.get('*/api/v1/incidents/42/available-actions', () => HttpResponse.json(
      { actions: changed ? [] : ['REOPEN', 'CONFIRM'], canContribute: true })),
    http.post('*/api/v1/incidents/42\\:reopen', () => { changed = true; return problem(409, 'INVALID_STATUS_TRANSITION') }))
    renderApp('/incidents/42', 'CITIZEN')
    await userEvent.click(await screen.findByRole('button', { name: 'No, reabrir' }))
    await userEvent.type(screen.getByLabelText('Motivo'), 'Sigue igual')
    await userEvent.click(screen.getByRole('button', { name: 'Reabrir incidencia' }))

    await userEvent.click(within(await screen.findByRole('alert')).getByRole('button', { name: 'Actualizar incidencia' }))

    await waitFor(() => expect(screen.queryByRole('heading', { name: '¿Se ha arreglado?' })).not.toBeInTheDocument())
    expect(screen.queryByLabelText('Motivo')).not.toBeInTheDocument()
  })
  it.each(['REJECTED', 'CLOSED'] as const)('en una %s el ciudadano lee que puede crear otro aviso (spec lifecycle/027, criterio 29)', async status => {
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, status })))
    respondActions([], false)
    renderApp('/incidents/42', 'CITIZEN')
    const link = await screen.findByRole('link', { name: 'puedes crear otro aviso' })
    expect(link).toHaveAttribute('href', '/incidents/new')
    expect(link.parentElement).toHaveTextContent('Si el problema sigue, puedes crear otro aviso.')
  })
  it.each([
    ['CITIZEN', 'RESOLVED'], ['OPERATOR', 'REJECTED'], ['TECHNICIAN', 'CLOSED'], ['ADMIN', 'CLOSED'],
  ] as const)('%s en %s no lee que puede crear otro aviso (spec lifecycle/027, criterio 29)', async (role, status) => {
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, status })))
    respondActions([], false)
    renderApp('/incidents/42', role)
    await screen.findByText('Los comentarios están disponibles solo para lectura.')
    expect(screen.queryByRole('link', { name: 'puedes crear otro aviso' })).not.toBeInTheDocument()
  })
  it.each([
    ['CITIZEN', 'Lo verá el personal'], ['OPERATOR', 'Lo verán todas las personas que la hayan reportado'],
  ] as const)('%s lee debajo del comentario "%s" (spec lifecycle/027, criterio 30)', async (role, text) => {
    renderApp('/incidents/42', role)
    expect(await screen.findByLabelText('Nuevo comentario')).toHaveAccessibleDescription(expect.stringContaining(text))
  })
  it('al empezar conserva el mensaje y aparece la ficha de intervención', async () => {
    let status = 'ASSIGNED'
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, status })),
      http.get('*/api/v1/incidents/42/available-actions', () => HttpResponse.json(
        status === 'ASSIGNED' ? { actions: ['START'], canContribute: false } : { actions: ['RESOLVE'], canContribute: true })),
      http.post('*/api/v1/incidents/42\\:start', () => { status = 'IN_PROGRESS'; return HttpResponse.json({ ...incident, status }) }))
    renderApp('/incidents/42', 'TECHNICIAN')
    await userEvent.click(await screen.findByRole('button', { name: 'Empezar' }))
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar' }))
    await waitFor(() => expect(screen.getByLabelText('Comentario de intervención')).toBeEnabled())
    expect(screen.getByText('Incidencia empezada.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Empezar' })).not.toBeInTheDocument()
    expect(screen.queryByText('No tienes acciones en esta incidencia.')).not.toBeInTheDocument()
  })
})
