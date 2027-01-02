import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import type { AuditEvent } from './auditApi'

startApiServer()

const UUID = '3f6c2b9e-8a41-4d0e-9c57-1f2a6b7d8e90'

const RELATED = '0f8fad5b-d9cb-469f-a165-70867728950e'

const event = (id: number, fields: Partial<AuditEvent> = {}): AuditEvent => ({
  eventId: `00000000-0000-0000-0000-00000000000${id}`, occurredAt: '2026-12-01T10:00:00Z', type: 'CATEGORY_CREATED',
  resourceType: 'CATEGORY', resourceId: 3, incidentUuid: null, relatedIncidentUuid: null, actor: null, fromStatus: null, toStatus: null, detail: null,
  ...fields,
})
const ANA = { id: 7, name: 'Ana Ruiz', role: 'OPERATOR' }
const STARTED = event(1, {
  type: 'INCIDENT_STARTED', resourceType: 'INCIDENT', resourceId: 120, incidentUuid: UUID, actor: ANA,
  fromStatus: 'ASSIGNED', toStatus: 'IN_PROGRESS',
})

// Responde con lo que diga answer según los parámetros, y guarda cada consulta
function respond(answer: (params: URLSearchParams) => Response = () => HttpResponse.json({ items: [STARTED] })) {
  const requests: URLSearchParams[] = []
  server.use(http.get('*/audit/api/v1/audit-events', ({ request }) => {
    const params = new URL(request.url).searchParams
    requests.push(params)
    return answer(params)
  }))
  return requests
}

const list = (...items: AuditEvent[]) => () => HttpResponse.json({ items })
const rows = () => within(screen.getByRole('list', { name: 'Eventos' })).getAllByRole('listitem')
const paramsOf = (params: URLSearchParams) => Object.fromEntries(params)
const button = (name: string) => screen.getByRole('button', { name })

async function open(path = '/audit-panel', role: 'ADMIN' | 'AUDITOR' = 'AUDITOR') {
  const router = renderApp(path, role)
  await screen.findByRole('list', { name: 'Eventos' })
  return router
}

describe('Panel de auditoría (spec frontend/022)', () => {
  it.each(['ADMIN', 'AUDITOR'] as const)('%s ve qué cubre el panel, con un enlace a "Auditoría" (criterio 4)', async role => {
    respond()
    await open('/audit-panel', role)

    const notice = screen.getByText(/Solo cuenta lo que ha recibido el servicio de auditoría/)
    expect(notice).toHaveTextContent('puede ir unos segundos por detrás')
    expect(notice).toHaveTextContent('Lo anterior está en Auditoría')
    expect(within(notice).getByRole('link', { name: 'Auditoría' })).toHaveAttribute('href', '/audit-logs')
    // No cambia, así que no se anuncia como una región viva
    expect(notice).not.toHaveAttribute('role')
    expect(screen.queryByText('Solo lectura') !== null).toBe(role === 'AUDITOR')
  })

  it('muestra los eventos en el orden del servicio, con la acción, la hora de Madrid y el recurso (criterio 5)', async () => {
    const requests = respond(list(STARTED, event(2), event(3, { type: 'SOMETHING_NEW', resourceType: null, resourceId: null })))
    await open()

    expect(requests[0].toString()).toBe('')
    const [first, second, third] = rows()
    expect(first).toHaveTextContent('Incidencia empezada')
    expect(first).toHaveTextContent(/1 dic 2026, 11:00/)
    expect(first).toHaveTextContent('Incidencia · Ana Ruiz')
    expect(first).not.toHaveTextContent('120')
    expect(second).toHaveTextContent('Categoría 3')
    expect(third).toHaveTextContent('SOMETHING_NEW')
    expect(third).toHaveTextContent('Sistema')
  })

  it.each([
    ['con nombre', ANA, 'Ana Ruiz · Operador'],
    ['sin nombre', { id: 42, name: null, role: 'CITIZEN' }, 'Ciudadano 42'],
    ['con un rol desconocido', { id: 42, name: null, role: 'OTHER' }, 'Usuario 42'],
    ['nulo', null, 'Sistema'],
  ])('con un actor %s dice quién lo hizo (criterio 6)', async (_case, actor, text) => {
    respond(list(event(1, { actor })))
    await open()

    expect(rows()[0]).toHaveTextContent(`Categoría 3 · ${text}`)
  })

  it('muestra los dos estados de un cambio, o nada (criterio 7)', async () => {
    respond(list(STARTED, event(2, { fromStatus: 'NUEVO', toStatus: 'CLOSED' }), event(3)))
    await open()

    const [both, unknown, none] = rows()
    expect(both).toHaveTextContent('Asignada → En curso')
    expect(unknown).toHaveTextContent('NUEVO → Cerrada')
    expect(none).not.toHaveTextContent('→')
  })

  it.each([
    ['INCIDENT_MERGED', null, null, ['Incidencias unidas']],
    ['INCIDENT_SPLIT', null, null, ['Reporte separado']],
    ['INCIDENT_RETURNED', 'IN_PROGRESS', 'ASSIGNED', ['Incidencia devuelta', 'En curso → Asignada']],
    ['INCIDENT_REJECTED', 'ASSIGNED', 'REJECTED', ['Incidencia rechazada', 'Asignada → Rechazada']],
  ])('muestra %s en español (criterio 5)', async (type, fromStatus, toStatus, texts) => {
    respond(list({ ...STARTED, type, fromStatus, toStatus }))
    await open()

    for (const text of texts) expect(rows()[0]).toHaveTextContent(text)
    expect(rows()[0]).not.toHaveTextContent(type)
  })

  it.each([
    ['INCIDENT_MERGED', '', `Incidencia absorbida: ${RELATED}`, RELATED],
    ['INCIDENT_MERGED', UUID, `Incidencia absorbida: ${RELATED}`, RELATED],
    ['INCIDENT_MERGED', RELATED.toUpperCase(), `Unida a: ${UUID}`, UUID],
    ['INCIDENT_SPLIT', '', `Incidencia nueva: ${RELATED}`, RELATED],
    ['INCIDENT_SPLIT', UUID, `Incidencia nueva: ${RELATED}`, RELATED],
    ['INCIDENT_SPLIT', RELATED, `Separada de: ${UUID}`, UUID],
  ])('en %s, mirando "%s", dice cuál es la otra incidencia y la enlaza (spec lifecycle/030, criterio 9)', async (type, viewed, text, other) => {
    respond(list({ ...STARTED, type, fromStatus: null, toStatus: null, relatedIncidentUuid: RELATED }))
    await open(viewed ? `/audit-panel?incidentUuid=${viewed}` : '/audit-panel')

    const [row] = rows()
    expect(within(row).getByText(text)).toBeInTheDocument()
    expect(within(row).getByRole('link', { name: 'Ver la otra incidencia' })).toHaveAttribute('href', `/audit-panel?incidentUuid=${other}`)
  })

  it('una unión anterior, con el UUID en el texto, lo sigue mostrando y no enlaza a otra (spec lifecycle/030)', async () => {
    respond(list({ ...STARTED, type: 'INCIDENT_MERGED', fromStatus: null, toStatus: null, detail: { text: `absorbedUuid=${RELATED}`, deleted: false } }))
    await open()

    expect(rows()[0]).toHaveTextContent(`absorbedUuid=${RELATED}`)
    expect(screen.queryByRole('link', { name: 'Ver la otra incidencia' })).not.toBeInTheDocument()
  })

  it('muestra el texto del evento o "Texto eliminado" (criterio 8)', async () => {
    respond(list(
      event(1, { detail: { text: 'Falta la foto', deleted: false } }),
      event(2, { detail: { text: null, deleted: true } }),
      event(3),
    ))
    await open()

    const [written, deleted, none] = rows()
    expect(written).toHaveTextContent('Falta la foto')
    expect(deleted).toHaveTextContent('Texto eliminado')
    expect(none).not.toHaveTextContent('Texto eliminado')
  })

  it('"Ver su historia" pide solo los eventos de esa incidencia, y "Atrás" recupera la lista y sus filtros (criterio 9)', async () => {
    const requests = respond(list(STARTED, event(2)))
    const router = await open('/audit-panel?type=INCIDENT_STARTED&actorId=7')
    const user = userEvent.setup()

    const [withIncident, without] = rows()
    expect(within(without).queryByRole('link', { name: 'Ver su historia' })).not.toBeInTheDocument()
    await user.click(within(withIncident).getByRole('link', { name: 'Ver su historia' }))

    await waitFor(() => expect(requests).toHaveLength(2))
    expect(paramsOf(requests[1])).toEqual({ incidentUuid: UUID })
    expect(router.state.location.search).toBe(`?incidentUuid=${UUID}`)
    expect(screen.getByRole('heading', { name: `Historia de la incidencia ${UUID}` })).toBeInTheDocument()
    expect(screen.getByLabelText('UUID de la incidencia')).toHaveValue(UUID)
    expect(screen.getByLabelText('Acción')).toHaveValue('')
    await screen.findByRole('list', { name: 'Eventos' })
    expect(screen.queryByRole('link', { name: 'Ver su historia' })).not.toBeInTheDocument()

    await act(() => router.navigate(-1))

    await waitFor(() => expect(requests).toHaveLength(3))
    expect(paramsOf(requests[2])).toEqual({ type: 'INCIDENT_STARTED', actorId: '7' })
    expect(screen.getByLabelText('Acción')).toHaveValue('INCIDENT_STARTED')
    expect(screen.getByLabelText('UUID de la incidencia')).toHaveValue('')
    expect(screen.queryByRole('heading', { name: /Historia de la incidencia/ })).not.toBeInTheDocument()
  })

  it('aplica todos los filtros con los días de Madrid, sin añadir historial, y "Limpiar" los quita (criterio 10)', async () => {
    const requests = respond()
    const router = await open()
    const user = userEvent.setup()

    await user.type(screen.getByLabelText('UUID de la incidencia'), ` ${UUID} `)
    await user.selectOptions(screen.getByLabelText('Tipo de recurso'), 'Incidencia')
    await user.selectOptions(screen.getByLabelText('Acción'), 'Incidencia empezada')
    await user.type(screen.getByLabelText('Desde'), '2026-12-01')
    await user.type(screen.getByLabelText('Hasta'), '2026-12-02')
    await user.click(button('Aplicar filtros'))

    await waitFor(() => expect(requests).toHaveLength(2))
    expect(paramsOf(requests[1])).toEqual({
      incidentUuid: UUID, resourceType: 'INCIDENT', type: 'INCIDENT_STARTED',
      from: '2026-11-30T23:00:00.000Z', to: '2026-12-02T23:00:00.000Z',
    })
    expect(router.state.location.search).toBe(`?incidentUuid=${UUID}&resourceType=INCIDENT&type=INCIDENT_STARTED&from=2026-12-01&to=2026-12-02`)
    expect(router.state.historyAction).toBe('REPLACE')

    await user.click(button('Limpiar'))

    await waitFor(() => expect(requests).toHaveLength(3))
    expect(requests[2].toString()).toBe('')
    expect(router.state.location.search).toBe('')
    expect(screen.getByLabelText('UUID de la incidencia')).toHaveValue('')
    expect(screen.getByLabelText('Desde')).toHaveValue('')
  })

  it('aplicar los mismos filtros vuelve a pedir la lista', async () => {
    const requests = respond()
    await open('/audit-panel?type=INCIDENT_STARTED')

    await userEvent.click(button('Aplicar filtros'))

    await waitFor(() => expect(requests).toHaveLength(2))
    expect(paramsOf(requests[1])).toEqual({ type: 'INCIDENT_STARTED' })
  })

  it('ignora un día que no existe en la dirección', async () => {
    const requests = respond()
    await open('/audit-panel?from=2026-02-30&to=ayer')

    expect(requests[0].toString()).toBe('')
  })

  it('"Ver solo sus acciones" añade la persona a los filtros, y se puede quitar (criterio 11)', async () => {
    const requests = respond(list(STARTED, event(2)))
    await open('/audit-panel?type=INCIDENT_STARTED')
    const user = userEvent.setup()

    expect(within(rows()[1]).queryByRole('button')).not.toBeInTheDocument()
    await user.click(button('Ver solo las acciones de Ana Ruiz · Operador'))

    await waitFor(() => expect(requests).toHaveLength(2))
    expect(paramsOf(requests[1])).toEqual({ type: 'INCIDENT_STARTED', actorId: '7' })
    expect(await screen.findByText('Acciones de Ana Ruiz')).toBeInTheDocument()
    await screen.findByRole('list', { name: 'Eventos' })
    expect(screen.queryByRole('button', { name: /Ver solo las acciones/ })).not.toBeInTheDocument()

    await user.click(button('Quitar'))

    await waitFor(() => expect(requests).toHaveLength(3))
    expect(paramsOf(requests[2])).toEqual({ type: 'INCIDENT_STARTED' })
    expect(screen.queryByText(/Acciones de/)).not.toBeInTheDocument()
  })

  it('sin eventos de la persona, la nombra por su id', async () => {
    respond(list())
    renderApp('/audit-panel?actorId=42', 'AUDITOR')

    expect(await screen.findByText('No hay eventos con estos filtros.')).toBeInTheDocument()
    expect(screen.getByText('Acciones de Usuario 42')).toBeInTheDocument()
  })

  it('"Cargar más" añade la página siguiente y, si falla, conserva lo cargado (criterio 12)', async () => {
    let fail = true
    respond(params => {
      if (!params.has('pageToken')) return HttpResponse.json({ items: [STARTED], nextPageToken: 't1' })
      if (!fail) return HttpResponse.json({ items: [event(2)] })
      fail = false
      return new HttpResponse(null, { status: 502 })
    })
    await open()
    const user = userEvent.setup()

    await user.click(button('Cargar más'))
    expect(await screen.findByRole('alert')).toHaveTextContent('El servicio de auditoría no responde.')
    expect(rows()).toHaveLength(1)
    await user.click(button('Cargar más'))

    await waitFor(() => expect(rows()).toHaveLength(2))
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument()
  })

  it('con las fechas al revés explica el 422 del servicio (criterio 14)', async () => {
    respond(() => HttpResponse.json({ code: 'VALIDATION_ERROR' }, { status: 422 }))
    renderApp('/audit-panel?from=2026-12-10&to=2026-12-01', 'AUDITOR')

    expect(await screen.findByRole('alert')).toHaveTextContent('Revisa las fechas. "Desde" no puede ser posterior a "Hasta".')
  })

  it('con un UUID mal escrito explica el error y deja corregirlo (criterios 14 y 35)', async () => {
    const requests = respond(params => params.get('incidentUuid') === 'abc'
      ? HttpResponse.json({ code: 'MALFORMED_REQUEST' }, { status: 400 })
      : HttpResponse.json({ items: [STARTED] }))
    renderApp('/audit-panel?incidentUuid=abc', 'AUDITOR')
    const user = userEvent.setup()

    expect(await screen.findByRole('alert')).toHaveTextContent('No se ha podido leer la búsqueda. Revisa el UUID.')
    expect(requests[0].get('incidentUuid')).toBe('abc')
    const field = screen.getByLabelText('UUID de la incidencia')
    expect(field).toHaveValue('abc')

    await user.clear(field)
    await user.type(field, UUID)
    await user.click(button('Aplicar filtros'))

    await screen.findByRole('list', { name: 'Eventos' })
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('con un 403 dice que no hay permiso, sin cerrar la sesión (criterio 3)', async () => {
    respond(() => HttpResponse.json({ code: 'FORBIDDEN' }, { status: 403 }))
    const router = renderApp('/audit-panel', 'ADMIN')

    expect(await screen.findByRole('alert')).toHaveTextContent('No tienes permiso.')
    expect(router.state.location.pathname).toBe('/audit-panel')
    expect(screen.getByRole('navigation', { name: 'Navegación principal' })).toBeInTheDocument()
  })
})
