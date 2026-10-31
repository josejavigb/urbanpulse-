import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { delay, http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import { incident, installDetail, problem } from './testFixtures'

vi.mock('./IncidentLocation', () => ({ IncidentLocation: () => <section aria-label="Ubicación de la incidencia">Ubicación</section> }))
vi.mock('../../urbancontext/ContextMap', () => ({ ContextMap: () => <div>Mapa de Málaga</div> }))
startApiServer()
beforeEach(() => installDetail())

describe('Detalle integrado', () => {
  it('muestra datos, categoría, historial Sistema y alta, sin pedir contexto como ciudadano', async () => {
    const context = vi.fn(() => HttpResponse.json({}))
    server.use(http.get('*/api/v1/incidents/42/urban-context', context))
    renderApp('/incidents/42', 'CITIZEN')
    expect(await screen.findByRole('heading', { name: incident.title })).toBeInTheDocument()
    expect(await screen.findByText(/Alumbrado/)).toBeInTheDocument()
    expect(await screen.findByText(/Sistema/)).toBeInTheDocument()
    expect(screen.getByText('Incidencia reportada')).toBeInTheDocument()
    expect(screen.getByLabelText('Nuevo comentario')).toBeEnabled()
    expect(screen.getByLabelText('Añadir foto o vídeo')).toBeEnabled()
    expect(context).not.toHaveBeenCalled()
  })
  it.each(['ADMIN', 'TECHNICIAN'] as const)('%s consulta sin llamar al contexto; ADMIN no contribuye', async role => {
    const context = vi.fn(() => HttpResponse.json({}))
    server.use(http.get('*/api/v1/incidents/42/urban-context', context))
    renderApp('/incidents/42', role)
    await screen.findByRole('heading', { name: incident.title })
    if (role === 'ADMIN') {
      expect(screen.queryByLabelText('Nuevo comentario')).not.toBeInTheDocument()
      expect(screen.queryByLabelText('Añadir foto o vídeo')).not.toBeInTheDocument()
    } else expect(screen.getByLabelText('Nuevo comentario')).toBeEnabled()
    expect(context).not.toHaveBeenCalled()
  })
  it.each(['CLOSED', 'REJECTED'])('estado %s no muestra contribuciones', async status => {
    server.use(http.get('*/api/v1/incidents/42', () => HttpResponse.json({ ...incident, status })))
    renderApp('/incidents/42', 'CITIZEN')
    await screen.findByRole('heading', { name: incident.title })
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
      ...['comments', 'attachments', 'status-changes'].map(section => http.get(`*/api/v1/incidents/43/${section}`, () => HttpResponse.json({ items: [] }))))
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
      return HttpResponse.json(token ? { items: [{ id: 2, fromStatus: 'REPORTED', toStatus: 'REPORTED', actorId: 1, reason: 'Más datos', createdAt: incident.createdAt }] }
        : { items: [{ id: 3, fromStatus: 'RESOLVED', toStatus: 'CLOSED', actorId: null, createdAt: incident.updatedAt }], nextPageToken: 'hist +/=' })
    }))
    renderApp('/incidents/42', 'CITIZEN')
    const button = await screen.findByRole('button', { name: 'Cargar más cambios' })
    expect(screen.queryByText('Incidencia reportada')).not.toBeInTheDocument()
    await userEvent.click(button)
    expect(await screen.findByText('Información solicitada')).toBeInTheDocument()
    expect(screen.getByText('Incidencia reportada')).toBeInTheDocument()
    expect(tokens).toEqual([null, 'hist +/='])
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
