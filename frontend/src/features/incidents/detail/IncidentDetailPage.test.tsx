import { act, render, screen, waitFor, within } from '@testing-library/react'
import { useState } from 'react'
import { createMemoryRouter, RouterProvider } from 'react-router'
import userEvent from '@testing-library/user-event'
import { delay, http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer, users } from '../../../test/server'
import { SessionProvider } from '../../../session/SessionProvider'
import { SessionContext, type Session, type User } from '../../../session/context'
import { saveSession } from '../../../session/storage'
import { IncidentDetailPage } from './IncidentDetailPage'
import { incident, installDetail, problem, respondActions } from './testFixtures'

vi.mock('./IncidentLocation', () => ({ IncidentLocation: () => <section aria-label="Ubicación de la incidencia">Ubicación</section> }))
vi.mock('../../urbancontext/ContextMap', () => ({ ContextMap: () => <div>Mapa de Málaga</div> }))
startApiServer()
beforeEach(() => installDetail())

/** Doble de la interfaz onChanged de P3, sin copiar sus acciones ni sus peticiones. */
function ActionConfirmation({ onChanged }: { onChanged: () => void }) {
  const [confirmed, setConfirmed] = useState(false)
  return <div><button onClick={() => { setConfirmed(true); onChanged() }}>Confirmar cambio de prueba</button>
    {confirmed && <p role="status">Incidencia reabierta.</p>}</div>
}

describe('Detalle integrado', () => {
  it.each([403, 404, 500, 200])('regression: refresco %s espera al detalle antes de consultar bloques del personal', async status => {
    let release!: () => void
    const pending = new Promise<void>(resolve => { release = resolve })
    let refreshing = false
    const detailRefresh = vi.fn()
    const assignments = vi.fn(() => HttpResponse.json({ items: [] }))
    const priority = vi.fn(() => HttpResponse.json({ items: [] }))
    server.use(http.get('*/api/v1/incidents/42', async () => {
      if (!refreshing) return HttpResponse.json(incident)
      detailRefresh(); await pending
      return status === 200 ? HttpResponse.json(incident) : problem(status,
        status === 403 ? 'FORBIDDEN' : status === 404 ? 'INCIDENT_NOT_FOUND' : 'INTERNAL_ERROR')
    }), http.get('*/api/v1/incidents/42/assignments', assignments),
    http.get('*/api/v1/incidents/42/priority-changes', priority))
    renderApp('/incidents/42', 'TECHNICIAN')
    await screen.findByText('Sin departamento asignado')
    await screen.findByText('Sin cambios de prioridad')
    expect(assignments).toHaveBeenCalledTimes(1)
    expect(priority).toHaveBeenCalledTimes(1)
    refreshing = true
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar incidencia' }))
    await waitFor(() => expect(detailRefresh).toHaveBeenCalledTimes(1))
    expect(assignments).toHaveBeenCalledTimes(1)
    expect(priority).toHaveBeenCalledTimes(1)
    await act(async () => { release(); await pending })
    if (status === 200) {
      await waitFor(() => expect(assignments).toHaveBeenCalledTimes(2))
      await waitFor(() => expect(priority).toHaveBeenCalledTimes(2))
    } else {
      await screen.findByRole('button', { name: 'Reintentar incidencia' })
      expect(assignments).toHaveBeenCalledTimes(1)
      expect(priority).toHaveBeenCalledTimes(1)
      if (status !== 500) expect(screen.queryByRole('heading', { name: incident.title })).not.toBeInTheDocument()
      else expect(screen.getByRole('heading', { name: incident.title })).toBeInTheDocument()
    }
  })
  it.each(['assignments', 'priority-changes'])('401 de %s cierra la sesión común', async section => {
    server.use(http.get(`*/api/v1/incidents/42/${section}`, () => problem(401, 'UNAUTHENTICATED')))
    const router = renderApp('/incidents/42', 'TECHNICIAN')
    expect(await screen.findByRole('heading', { name: 'Entrar' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
    expect(screen.queryByRole('heading', { name: 'Historial de prioridad' })).not.toBeInTheDocument()
  })
  it.each(['OPERATOR', 'TECHNICIAN', 'ADMIN'] as const)('%s ve departamento e historial de prioridad con token común', async role => {
    server.use(http.get('*/api/v1/incidents/42/urban-context', () => problem(404, 'URBAN_CONTEXT_NOT_FOUND')),
      http.get('*/api/v1/incidents/42/assignments', ({ request }) => {
        expect(request.headers.get('Authorization')).toBe(`Bearer token-${users[role].id}`)
        return HttpResponse.json({ items: [{ id: 8, departmentId: 7, endedAt: null }] })
      }), http.get('*/api/v1/departments/7', () => HttpResponse.json({ id: 7, name: 'Departamento del aviso', active: true })),
      http.get('*/api/v1/incidents/42/priority-changes', () => HttpResponse.json({ items: [
        { id: 2, oldPriority: 'HIGH', newPriority: 'URGENT', reason: 'Riesgo mayor', actor: { type: 'SELF' }, createdAt: incident.updatedAt },
        { id: 1, oldPriority: null, newPriority: 'HIGH', reason: 'Evaluación inicial', actor: { type: 'STAFF', name: 'Ana López' }, createdAt: incident.createdAt },
      ] })))
    renderApp('/incidents/42', role)
    expect(await screen.findByText('Departamento del aviso')).toBeInTheDocument()
    expect(await screen.findByText('Riesgo mayor')).toBeInTheDocument()
    expect(screen.getByText('Evaluación inicial')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Comentarios' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Historial' })).toBeInTheDocument()
  })
  it.each(['CITIZEN', 'denegado', 'no-encontrado'] as const)('%s no llama a historiales protegidos', async condition => {
    const assignments = vi.fn(() => HttpResponse.json({ items: [] }))
    const priority = vi.fn(() => HttpResponse.json({ items: [] }))
    server.use(http.get('*/api/v1/incidents/42/assignments', assignments),
      http.get('*/api/v1/incidents/42/priority-changes', priority))
    if (condition !== 'CITIZEN') server.use(http.get('*/api/v1/incidents/42', () =>
      condition === 'denegado' ? problem(403, 'FORBIDDEN') : problem(404, 'INCIDENT_NOT_FOUND')))
    renderApp('/incidents/42', condition === 'CITIZEN' ? 'CITIZEN' : 'TECHNICIAN')
    await screen.findByText(condition === 'CITIZEN' ? incident.title : condition === 'denegado' ? 'No tienes permiso.' : 'No se ha encontrado la incidencia.')
    expect(assignments).not.toHaveBeenCalled()
    expect(priority).not.toHaveBeenCalled()
  })
  it('un fallo de bloques no oculta reporte, comentarios, adjuntos ni contexto', async () => {
    server.use(http.get('*/api/v1/incidents/42/assignments', () => problem(500, 'INTERNAL_ERROR')),
      http.get('*/api/v1/incidents/42/priority-changes', () => problem(403, 'FORBIDDEN')),
      http.get('*/api/v1/incidents/42/urban-context', () => problem(404, 'URBAN_CONTEXT_NOT_FOUND')))
    renderApp('/incidents/42', 'OPERATOR')
    await screen.findByRole('button', { name: 'Reintentar departamento' })
    await screen.findByRole('button', { name: 'Reintentar cambios de prioridad' })
    expect(screen.getByRole('heading', { name: incident.title })).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Comentarios' })).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Contexto urbano' })).toBeInTheDocument()
    expect(await screen.findByLabelText('Añadir foto o vídeo')).toBeInTheDocument()
  })
  it('onChanged recarga asignación y reinicia páginas de prioridad', async () => {
    let updated = false
    const tokens: (string | null)[] = []
    const assignments = vi.fn(() => HttpResponse.json({ items: updated ? [{ id: 8, departmentId: 7, endedAt: null }] : [] }))
    server.use(http.get('*/api/v1/incidents/42/assignments', assignments),
      http.get('*/api/v1/departments/7', () => HttpResponse.json({ id: 7, name: 'Nuevo departamento' })),
      http.get('*/api/v1/incidents/42/priority-changes', ({ request }) => {
        const token = new URL(request.url).searchParams.get('pageToken'); tokens.push(token)
        return HttpResponse.json({ items: [{ id: token ? 1 : 2, oldPriority: 'LOW', newPriority: 'HIGH', actor: { type: 'SYSTEM' },
          reason: updated ? 'Prioridad actualizada' : token ? 'Página anterior' : 'Prioridad anterior', createdAt: incident.updatedAt }],
          nextPageToken: !updated && !token ? 'anterior' : undefined })
      }))
    saveSession('token-3', 3600)
    const router = createMemoryRouter([{ path: '/incidents/:id', element: <IncidentDetailPage renderActions={(_, reload) =>
      <button onClick={() => { updated = true; reload() }}>Acción completada</button>} /> }], { initialEntries: ['/incidents/42'] })
    render(<SessionProvider><RouterProvider router={router} /></SessionProvider>)
    await screen.findByText('Sin departamento asignado')
    await userEvent.click(await screen.findByRole('button', { name: 'Cargar más cambios de prioridad' }))
    await screen.findByText('Página anterior')
    await userEvent.click(screen.getByRole('button', { name: 'Acción completada' }))
    await screen.findByText('Nuevo departamento')
    await screen.findByText('Prioridad actualizada')
    expect(screen.queryByText('Página anterior')).not.toBeInTheDocument()
    expect(tokens).toEqual([null, 'anterior', null])
    expect(assignments).toHaveBeenCalledTimes(2)
  })
  it.each(['id', 'usuario', 'rol'] as const)('cambio de %s cancela peticiones pendientes y retira datos anteriores', async change => {
    let release!: () => void
    const pending = new Promise<void>(resolve => { release = resolve })
    const aborted = vi.fn()
    const started = vi.fn()
    let newer = false
    server.use(http.get('*/api/v1/incidents/:id', ({ params }) => HttpResponse.json({ ...incident, id: Number(params.id) })),
      ...['comments', 'attachments', 'status-changes'].map(section => http.get(`*/api/v1/incidents/:id/${section}`, () => HttpResponse.json({ items: [] }))),
      http.get('*/api/v1/incidents/:id/available-actions', () => HttpResponse.json({ actions: [], canContribute: false })),
      http.get('*/api/v1/incidents/:id/assignments', () => HttpResponse.json({ items: [] })),
      http.get('*/api/v1/incidents/:id/priority-changes', async ({ request }) => {
        if (!newer) {
          request.signal.addEventListener('abort', aborted)
          started(); await pending
          return HttpResponse.json({ items: [{ id: 1, newPriority: 'HIGH', actor: { type: 'SYSTEM' }, reason: 'Dato protegido anterior', createdAt: incident.createdAt }] })
        }
        return HttpResponse.json({ items: [] })
      }))
    const router = createMemoryRouter([{ path: '/incidents/:id', element: <IncidentDetailPage renderActions={() => null} /> }], { initialEntries: ['/incidents/42'] })
    const session = (user: User): Session => ({ status: 'authenticated', user, notice: null, loggedOut: false,
      login: vi.fn(), register: vi.fn(), logout: vi.fn() })
    const view = render(<SessionContext value={session(users.TECHNICIAN)}><RouterProvider router={router} /></SessionContext>)
    await waitFor(() => expect(started).toHaveBeenCalled())
    newer = true
    if (change === 'id') await router.navigate('/incidents/43')
    else view.rerender(<SessionContext value={session(change === 'rol' ? { ...users.TECHNICIAN, role: 'CITIZEN' } : users.ADMIN)}>
      <RouterProvider router={router} /></SessionContext>)
    await waitFor(() => expect(aborted).toHaveBeenCalled())
    await act(async () => { release(); await pending })
    expect(screen.queryByText('Dato protegido anterior')).not.toBeInTheDocument()
    if (change === 'rol') expect(screen.queryByRole('heading', { name: 'Historial de prioridad' })).not.toBeInTheDocument()
    else expect(await screen.findByText('Sin cambios de prioridad')).toBeInTheDocument()
  })
  it('muestra datos, categoría, historial Sistema y alta, sin pedir contexto como ciudadano', async () => {
    const context = vi.fn(() => HttpResponse.json({}))
    server.use(http.get('*/api/v1/incidents/42/urban-context', context))
    renderApp('/incidents/42', 'CITIZEN')
    expect(await screen.findByRole('heading', { name: incident.title })).toBeInTheDocument()
    expect(await screen.findByText(/Alumbrado/)).toBeInTheDocument()
    expect(await screen.findByText(/El sistema/)).toBeInTheDocument()
    expect(screen.getByText('Incidencia reportada')).toBeInTheDocument()
    expect(await screen.findByLabelText('Nuevo comentario')).toBeEnabled()
    expect(screen.getByLabelText('Añadir foto o vídeo')).toBeEnabled()
    expect(context).not.toHaveBeenCalled()
  })
  it.each(['ADMIN', 'TECHNICIAN'] as const)('%s consulta sin llamar al contexto; ADMIN ajeno no contribuye', async role => {
    const context = vi.fn(() => HttpResponse.json({}))
    server.use(http.get('*/api/v1/incidents/42/urban-context', context))
    if (role === 'ADMIN') respondActions([], false)
    renderApp('/incidents/42', role)
    await screen.findByRole('heading', { name: incident.title })
    if (role === 'ADMIN') {
      expect(await screen.findByText('Los comentarios están disponibles solo para lectura.')).toBeInTheDocument()
      expect(screen.queryByLabelText('Nuevo comentario')).not.toBeInTheDocument()
      expect(screen.queryByLabelText('Añadir foto o vídeo')).not.toBeInTheDocument()
    } else expect(await screen.findByLabelText('Nuevo comentario')).toBeEnabled()
    expect(context).not.toHaveBeenCalled()
  })
  it.each(['CITIZEN', 'OPERATOR', 'TECHNICIAN'] as const)('el dueño %s puede comentar y añadir archivos', async role => {
    const owner = users[role]
    const post = vi.fn(async ({ request }: { request: Request }) => {
      expect(request.headers.get('Authorization')).toBe(`Bearer token-${owner.id}`)
      expect(await request.json()).toEqual({ body: 'Comentario del dueño' })
      return HttpResponse.json({ id: 101, authorId: owner.id }, { status: 201 })
    })
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, reporterId: owner.id })),
      http.post('*/api/v1/incidents/42/comments', post),
      http.get('*/api/v1/incidents/42/urban-context', () => problem(404, 'URBAN_CONTEXT_NOT_FOUND')))
    renderApp('/incidents/42', role)
    await userEvent.type(await screen.findByLabelText('Nuevo comentario'), 'Comentario del dueño')
    expect(screen.getByLabelText('Añadir foto o vídeo')).toBeEnabled()
    await userEvent.click(screen.getByRole('button', { name: 'Enviar comentario' }))
    expect(await screen.findByText('Comentario enviado.')).toBeInTheDocument()
    expect(post).toHaveBeenCalledTimes(1)
  })
  it.each(['REPORTED', 'CLOSED', 'REJECTED'])('el administrador que fue autor tampoco contribuye en %s', async status => {
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, reporterId: users.ADMIN.id, status })))
    respondActions([], false)
    renderApp('/incidents/42', 'ADMIN')
    await screen.findByText('Los comentarios están disponibles solo para lectura.')
    expect(screen.queryByLabelText('Nuevo comentario')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Añadir foto o vídeo')).not.toBeInTheDocument()
  })
  it.each(['CLOSED', 'REJECTED'])('estado %s no muestra contribuciones', async status => {
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, status })))
    respondActions([], false)
    renderApp('/incidents/42', 'CITIZEN')
    await screen.findByText('Los comentarios están disponibles solo para lectura.')
    expect(screen.queryByLabelText('Nuevo comentario')).not.toBeInTheDocument()
    expect(screen.queryByLabelText('Añadir foto o vídeo')).not.toBeInTheDocument()
  })
  it('RESOLVED sigue permitiendo comentar y subir evidencias', async () => {
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, status: 'RESOLVED' })))
    renderApp('/incidents/42', 'CITIZEN')
    expect(await screen.findByLabelText('Nuevo comentario')).toBeEnabled()
    expect(screen.getByLabelText('Añadir foto o vídeo')).toBeEnabled()
  })
  it('regression: una incidencia real sin prioridad no rompe el detalle', async () => {
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, priority: null })))
    renderApp('/incidents/42', 'CITIZEN')
    expect(await screen.findByRole('heading', { name: incident.title })).toBeInTheDocument()
    expect(screen.getByText('Sin prioridad asignada')).toBeInTheDocument()
  })
  it('id inválido no consulta la API de incidencias', async () => {
    const find = vi.fn(() => HttpResponse.json(incident))
    server.use(http.get('*/api/v1/incidents/:id', find))
    renderApp('/incidents/no-es-id', 'CITIZEN')
    expect(await screen.findByText('Identificador de incidencia no válido.')).toBeInTheDocument()
    expect(find).not.toHaveBeenCalled()
  })
  it.each([[404, 'INCIDENT_NOT_FOUND', 'No se ha encontrado la incidencia.'], [403, 'FORBIDDEN', 'No tienes permiso.'], [500, 'OTRO', 'No se ha podido completar.']] as const)
  ('error %s por code, sin revelar mensaje servidor ni pedir secciones', async (status, code, text) => {
    const comments = vi.fn(() => HttpResponse.json({ items: [] }))
    server.use(http.get('*/api/v1/incidents/42', () => problem(status, code)), http.get('*/api/v1/incidents/42/comments', comments))
    renderApp('/incidents/42', 'CITIZEN')
    expect(await screen.findByText(text)).toBeInTheDocument()
    expect(screen.queryByText('DETALLE INTERNO')).not.toBeInTheDocument()
    expect(comments).not.toHaveBeenCalled()
  })
  it('reintenta un fallo sin perder la ruta', async () => {
    let fail = true
    server.use(http.get('*/api/v1/incidents/42', () => fail ? problem(500, 'INTERNAL_ERROR') : HttpResponse.json(incident)))
    renderApp('/incidents/42', 'CITIZEN')
    await screen.findByRole('button', { name: 'Reintentar incidencia' })
    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar incidencia' }))
    expect(await screen.findByRole('heading', { name: incident.title })).toBeInTheDocument()
  })
  it('401 del detalle cierra la sesión común y vuelve a entrar', async () => {
    server.use(http.get('*/api/v1/incidents/42', () => problem(401, 'UNAUTHENTICATED')))
    const router = renderApp('/incidents/42', 'CITIZEN')
    expect(await screen.findByRole('heading', { name: 'Entrar' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
    expect(screen.queryByRole('heading', { name: incident.title })).not.toBeInTheDocument()
  })
  it('catálogo caído no oculta el detalle ni inventa nombre', async () => {
    server.use(http.get('*/api/v1/categories', () => problem(500, 'INTERNAL_ERROR')))
    renderApp('/incidents/42', 'CITIZEN')
    expect(await screen.findByText(/No se ha podido consultar el nombre/)).toBeInTheDocument()
    expect(screen.getByText(/Categoría 7/)).toBeInTheDocument()
  })
  it('cambio de id descarta la respuesta tardía de la incidencia anterior', async () => {
    server.use(http.get('*/api/v1/incidents/42', async () => { await delay(200); return HttpResponse.json(incident) }),
      http.get('*/api/v1/incidents/43', () => HttpResponse.json({ ...incident, id: 43, title: 'Otra incidencia' })),
      ...['comments', 'attachments', 'status-changes'].map(section => http.get(`*/api/v1/incidents/43/${section}`, () => HttpResponse.json({ items: [] }))),
      http.get('*/api/v1/incidents/43/available-actions', () => HttpResponse.json({ actions: [], canContribute: false })))
    const router = renderApp('/incidents/42', 'CITIZEN')
    await screen.findByText('Cargando incidencia…')
    await router.navigate('/incidents/43')
    expect(await screen.findByRole('heading', { name: 'Otra incidencia' })).toBeInTheDocument()
    await delay(220)
    expect(screen.queryByRole('heading', { name: incident.title })).not.toBeInTheDocument()
  })
  it('historial conserva cursor, orden y creación solo al terminar páginas', async () => {
    const tokens: (string | null)[] = []
    server.use(http.get('*/api/v1/incidents/42/status-changes', ({ request }) => {
      const token = new URL(request.url).searchParams.get('pageToken'); tokens.push(token)
      return HttpResponse.json(token ? { items: [{ id: 2, fromStatus: 'REPORTED', toStatus: 'REPORTED', actor: { type: 'SELF' }, reason: 'Más datos', createdAt: incident.createdAt }] }
        : { items: [{ id: 3, fromStatus: 'RESOLVED', toStatus: 'CLOSED', actor: { type: 'SYSTEM' }, createdAt: incident.updatedAt }], nextPageToken: 'hist +/=' })
    }))
    renderApp('/incidents/42', 'CITIZEN')
    const button = await screen.findByRole('button', { name: 'Cargar más cambios' })
    expect(screen.queryByText('Incidencia reportada')).not.toBeInTheDocument()
    await userEvent.click(button)
    expect(await screen.findByText('Información solicitada')).toBeInTheDocument()
    expect(screen.getByText('Incidencia reportada')).toBeInTheDocument()
    const timeline = screen.getByRole('list', { name: 'Historial de la incidencia' })
    expect(timeline.tagName).toBe('OL')
    expect(timeline.querySelectorAll('li')).toHaveLength(3)
    expect(timeline.textContent).toMatch(/Resuelta → Cerrada.*Información solicitada.*Incidencia reportada/)
    expect(tokens).toEqual([null, 'hist +/='])
  })
  it('regression: ASSIGNED a ASSIGNED es reasignación y REPORTED a REPORTED es información', async () => {
    server.use(http.get('*/api/v1/incidents/42/status-changes', () => HttpResponse.json({ items: [
      { id: 4, fromStatus: 'ASSIGNED', toStatus: 'ASSIGNED', actor: { type: 'STAFF' }, reason: 'Otro departamento', createdAt: incident.updatedAt },
      { id: 3, fromStatus: 'REPORTED', toStatus: 'REPORTED', actor: { type: 'STAFF' }, reason: 'Más datos', createdAt: incident.createdAt },
    ] })))
    renderApp('/incidents/42', 'CITIZEN')
    expect(await screen.findByText('Reasignada')).toBeInTheDocument()
    expect(screen.getAllByText('Información solicitada')).toHaveLength(1)
  })
  it('regression: recargar conserva el montaje y confirmación de renderActions y actualiza las secciones', async () => {
    let changed = false
    let historyCalls = 0, commentCalls = 0, attachmentCalls = 0
    server.use(http.get('*/api/v1/incidents/42', async () => {
      if (changed) await delay(60)
      return HttpResponse.json({ ...incident, status: changed ? 'REOPENED' : 'RESOLVED' })
    }), http.get('*/api/v1/incidents/42/status-changes', () => {
      historyCalls++; return HttpResponse.json({ items: changed ? [{ id: 8, fromStatus: 'RESOLVED', toStatus: 'REOPENED', actor: { type: 'SELF' }, reason: 'Sigue igual', createdAt: incident.updatedAt }] : [] })
    }), http.get('*/api/v1/incidents/42/comments', () => { commentCalls++; return HttpResponse.json({ items: [] }) }),
    http.get('*/api/v1/incidents/42/attachments', () => { attachmentCalls++; return HttpResponse.json({ items: [] }) }))
    saveSession('token-1', 3600)
    const router = createMemoryRouter([{ path: '/incidents/:id', element: <IncidentDetailPage renderActions={(_data, reload) =>
      <ActionConfirmation onChanged={() => { changed = true; reload() }} />} /> }], { initialEntries: ['/incidents/42'] })
    render(<SessionProvider><RouterProvider router={router} /></SessionProvider>)
    await screen.findByRole('heading', { name: incident.title })
    await waitFor(() => expect([historyCalls, commentCalls, attachmentCalls]).toEqual([1, 1, 1]))
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar cambio de prueba' }))
    expect(await screen.findByText('Incidencia reabierta.')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: incident.title })).toBeInTheDocument()
    expect(await screen.findByText('Reabierta', { selector: '.up-badge' })).toBeInTheDocument()
    expect(await screen.findByText('Resuelta → Reabierta')).toBeInTheDocument()
    await waitFor(() => expect([historyCalls, commentCalls, attachmentCalls]).toEqual([2, 2, 2]))
    expect(screen.getByText('Incidencia reabierta.')).toBeInTheDocument()
  })
  it('el historial dice quién hizo cada cambio y a qué hora, también en el alta', async () => {
    server.use(http.get('*/api/v1/incidents/42/status-changes', () => HttpResponse.json({ items: [
      { id: 4, fromStatus: 'IN_PROGRESS', toStatus: 'RESOLVED', actor: { type: 'STAFF', name: 'Ana López', role: 'TECHNICIAN' }, createdAt: incident.updatedAt },
      { id: 3, fromStatus: 'VALIDATED', toStatus: 'ASSIGNED', actor: { type: 'STAFF', name: null, role: null }, createdAt: incident.updatedAt },
      { id: 2, fromStatus: 'REPORTED', toStatus: 'REPORTED', actor: { type: 'REPORTER' }, createdAt: incident.updatedAt },
    ] })))
    renderApp('/incidents/42', 'OPERATOR')
    await screen.findByText('En curso → Resuelta')
    const rows = within(screen.getByRole('list', { name: 'Historial de la incidencia' })).getAllByRole('listitem')
    const labels = ['Ana López · Técnico', 'El personal', 'Persona que reportó', 'Persona que reportó']
    expect(rows).toHaveLength(labels.length)
    labels.forEach((label, index) => expect(rows[index].querySelector('small')).toHaveTextContent(new RegExp(`^${label} · `)))
    expect(rows[0].querySelector('time')).toHaveTextContent('31 oct 2026, 11:00')
    expect(rows[3].querySelector('time')).toHaveTextContent('30 oct 2026, 11:00')
  })
  it('identifica al reportante para el personal sin atribuirle un rol desconocido', async () => {
    server.use(http.get('*/api/v1/incidents/42/comments', () => HttpResponse.json({ items: [
      { id: 5, authorId: 1, body: 'Comentario del reportante', fromReporter: true, createdAt: incident.createdAt },
      { id: 6, authorId: 3, body: 'Comentario de personal', fromReporter: false, createdAt: incident.updatedAt },
    ] })))
    renderApp('/incidents/42', 'TECHNICIAN')
    const comments = await screen.findByRole('region', { name: 'Comentarios' })
    expect(await within(comments).findByText('Persona que reportó')).toBeInTheDocument()
    expect(within(comments).getByText('Tú')).toBeInTheDocument()
    expect(await within(await screen.findByRole('region', { name: 'Historial' })).findByText(/Persona que reportó/)).toBeInTheDocument()
  })
  it.each([[500, 'INTERNAL_ERROR', true], [403, 'FORBIDDEN', false], [404, 'INCIDENT_NOT_FOUND', false]] as const)
  ('recarga %s conserva datos solo si el fallo es temporal', async (status, code, retainsData) => {
    let fail = false
    server.use(http.get('*/api/v1/incidents/42', () => fail ? problem(status, code) : HttpResponse.json(incident)))
    renderApp('/incidents/42', 'CITIZEN')
    await screen.findByRole('heading', { name: incident.title })
    fail = true
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar incidencia' }))
    await screen.findByRole('button', { name: 'Reintentar incidencia' })
    if (retainsData) expect(screen.getByRole('heading', { name: incident.title })).toBeInTheDocument()
    else expect(screen.queryByRole('heading', { name: incident.title })).not.toBeInTheDocument()
  })
  it('comentario vacío no envía; éxito recarga lista y conserva confirmación', async () => {
    const post = vi.fn(async ({ request }: { request: Request }) => {
      expect(await request.json()).toEqual({ body: 'Sigue apagada' })
      return HttpResponse.json({ id: 55 }, { status: 201 })
    })
    server.use(http.post('*/api/v1/incidents/42/comments', post))
    renderApp('/incidents/42', 'CITIZEN')
    await screen.findByLabelText('Nuevo comentario')
    await userEvent.click(screen.getByRole('button', { name: 'Enviar comentario' }))
    expect(post).not.toHaveBeenCalled()
    expect(screen.getByText(/Escribe un comentario/)).toBeInTheDocument()
    await userEvent.type(screen.getByLabelText('Nuevo comentario'), '  Sigue apagada  ')
    await userEvent.click(screen.getByRole('button', { name: 'Enviar comentario' }))
    expect(await screen.findByText('Comentario enviado.')).toBeInTheDocument()
    expect(screen.getByLabelText('Nuevo comentario')).toHaveValue('')
    expect(post).toHaveBeenCalledTimes(1)
  })
  it.each([[422, 'VALIDATION_ERROR', 'Revisa el comentario: no puede estar vacío ni superar 2000 caracteres.'], [409, 'INCIDENT_NOT_ACCEPTING_COMMENTS', 'Esta incidencia ya no admite comentarios.']] as const)
  ('error al comentar %s mantiene el borrador y ofrece mensaje seguro', async (status, code, text) => {
    server.use(http.post('*/api/v1/incidents/42/comments', () => problem(status, code)))
    renderApp('/incidents/42', 'CITIZEN')
    await userEvent.type(await screen.findByLabelText('Nuevo comentario'), 'Borrador')
    await userEvent.click(screen.getByRole('button', { name: 'Enviar comentario' }))
    expect(await screen.findByText(text)).toBeInTheDocument()
    expect(screen.getByLabelText('Nuevo comentario')).toHaveValue('Borrador')
    expect(screen.queryByText('DETALLE INTERNO')).not.toBeInTheDocument()
  })
  it('cursor de comentarios inválido permite reiniciar, sin bucle de reintentos', async () => {
    let pages = 0
    server.use(http.get('*/api/v1/incidents/42/comments', ({ request }) => {
      pages++
      if (new URL(request.url).searchParams.has('pageToken')) return problem(400, 'INVALID_PAGE_TOKEN')
      return HttpResponse.json({ items: [{ id: 1, authorId: 1, body: 'Primero', createdAt: incident.createdAt }], nextPageToken: 'caducado' })
    }))
    renderApp('/incidents/42', 'CITIZEN')
    await userEvent.click(await screen.findByRole('button', { name: 'Cargar más comentarios' }))
    await userEvent.click(await screen.findByRole('button', { name: 'Volver a cargar' }))
    await waitFor(() => expect(pages).toBe(3))
    expect(screen.getAllByText('Primero')).toHaveLength(1)
  })
  it('operador usa token común y contexto pendiente se puede actualizar', async () => {
    const context = vi.fn(({ request }: { request: Request }) => {
      expect(request.headers.get('Authorization')).toBe('Bearer token-2')
      return problem(404, 'URBAN_CONTEXT_NOT_FOUND')
    })
    server.use(http.get('*/api/v1/incidents/42/urban-context', context))
    renderApp('/incidents/42', 'OPERATOR')
    const region = await screen.findByRole('region', { name: 'Contexto urbano' })
    await userEvent.click(await within(region).findByRole('button', { name: 'Actualizar contexto' }))
    await waitFor(() => expect(context).toHaveBeenCalledTimes(2))
    expect(screen.getByRole('heading', { name: incident.title })).toBeInTheDocument()
  })
})
