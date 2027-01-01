import { act, cleanup, fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { PASSWORD, server, startApiServer, users } from '../../../test/server'
import type { AuditEntry } from './adminApi'

startApiServer()

const entry = (id: number, fields: Partial<AuditEntry>): AuditEntry => ({
  id, occurredAt: '2026-11-05T10:00:00Z', action: 'CATEGORY_CREATED', resourceType: 'CATEGORY', resourceId: 3, ...fields,
})
const CREATED = entry(1, { actorId: 7, actorName: 'Ana Admin', detail: 'Nombre: Baches' })
const VALIDATED = entry(2, { action: 'INCIDENT_VALIDATED', resourceType: 'INCIDENT', resourceId: 120, actorId: users.ADMIN.id, actorName: 'Administrador de ejemplo' })
const CLOSED = entry(3, { action: 'INCIDENT_CLOSED', resourceType: 'INCIDENT', resourceId: 121, actorId: undefined })
const UNKNOWN = entry(4, { action: 'SOMETHING_NEW', resourceType: 'OTHER', resourceId: 5, actorId: 99 })

// Responde con la página que diga `pages` según los parámetros, y guarda cada consulta
function auditRespond(pages: (params: URLSearchParams) => { items: AuditEntry[]; nextPageToken?: string | null }) {
  const requests: URLSearchParams[] = []
  server.use(http.get('*/api/v1/audit-logs', ({ request }) => {
    const params = new URL(request.url).searchParams
    requests.push(params)
    return HttpResponse.json(pages(params))
  }))
  return requests
}

const entries = () => within(screen.getByRole('list', { name: 'Entradas de la auditoría' })).getAllByRole('listitem')

async function open(path = '/admin/audit-logs', role: 'ADMIN' | 'AUDITOR' = 'ADMIN') {
  const router = renderApp(path, role)
  await screen.findByRole('list', { name: 'Entradas de la auditoría' })
  return router
}

describe('Auditoría (spec frontend/008)', () => {
  it('muestra Incidencia creada para el alta auditada', async () => {
    auditRespond(() => ({ items: [entry(8, {
      action: 'INCIDENT_CREATED', resourceType: 'INCIDENT', resourceId: 120,
      detail: 'locationSource=MAP, sin categoría',
    })] }))
    await open('/audit-logs', 'AUDITOR')
    expect(entries()[0]).toHaveTextContent('Incidencia creada')
    expect(entries()[0]).toHaveTextContent('locationSource=MAP, sin categoría')
  })

  it('muestra cada entrada con su acción, recurso, quién y detalle (criterio 10)', async () => {
    const requests = auditRespond(() => ({ items: [CREATED, VALIDATED, CLOSED, UNKNOWN] }))
    await open()

    expect(requests[0].toString()).toBe('pageSize=20')
    const [created, validated, closed, unknown] = entries()
    expect(created).toHaveTextContent('Categoría creada')
    expect(created).toHaveTextContent('Categoría 3 · Ana Admin')
    expect(created).toHaveTextContent('Nombre: Baches')
    expect(validated).toHaveTextContent('Incidencia validada')
    expect(validated).toHaveTextContent('Incidencia 120 · Tú')
    expect(within(validated).getByRole('link', { name: 'Incidencia 120' })).toHaveAttribute('href', '/incidents/120')
    expect(closed).toHaveTextContent('Incidencia 121 · Sistema')
    expect(unknown).toHaveTextContent('SOMETHING_NEW')
    expect(unknown).toHaveTextContent('OTHER 5 · Usuario 99')
    expect(within(created).getByText(/5 nov 2026/)).toBeInTheDocument()
  })

  it('muestra los dos estados en español, y el texto como se guardó (spec lifecycle/027, criterios 21 y 22)', async () => {
    const incident = (id: number, fields: Partial<AuditEntry>) => entry(id, { resourceType: 'INCIDENT', resourceId: 120, ...fields })
    auditRespond(() => ({ items: [
      incident(20, { action: 'INCIDENT_CLOSED', fromStatus: 'RESOLVED', toStatus: 'CLOSED', detail: 'Motivo: Comprobado' }),
      incident(21, { action: 'INCIDENT_CLOSED', fromStatus: 'RESOLVED', toStatus: 'CLOSED', detail: 'RESOLVED → CLOSED. Motivo: Antiguo' }),
      incident(22, { action: 'INCIDENT_CLOSED', detail: 'RESOLVED → CLOSED. Motivo: Más antiguo' }),
      incident(25, { action: 'INCIDENT_RETURNED', fromStatus: 'IN_PROGRESS', toStatus: 'ASSIGNED', detail: 'Motivo: Falta una pieza' }),
      incident(23, { action: 'INCIDENT_INFO_REQUESTED', detail: 'Motivo: Falta una foto' }),
      incident(24, { action: 'INCIDENT_VALIDATED', fromStatus: 'REPORTED', toStatus: 'SOMETHING_NEW' }),
    ] }))
    await open()

    const [current, withFields, withoutFields, returned, sameStatus, unknown] = entries()
    expect(within(current).getByText('Resuelta → Cerrada')).toBeInTheDocument()
    expect(within(current).getByText('Motivo: Comprobado')).toBeInTheDocument()
    expect(within(withFields).getByText('Resuelta → Cerrada')).toBeInTheDocument()
    expect(within(withFields).getByText('RESOLVED → CLOSED. Motivo: Antiguo')).toBeInTheDocument()
    expect(within(withoutFields).getByText('RESOLVED → CLOSED. Motivo: Más antiguo')).toBeInTheDocument()
    expect(withoutFields).not.toHaveTextContent('Resuelta')
    expect(returned).toHaveTextContent('Incidencia devuelta')
    expect(within(returned).getByText('En curso → Asignada')).toBeInTheDocument()
    expect(sameStatus).not.toHaveTextContent('→')
    expect(within(unknown).getByText('Reportada → SOMETHING_NEW')).toBeInTheDocument()
  })

  it('muestra en texto el reenvío de un evento fallido (spec shared/004, criterio 15)', async () => {
    const resent = entry(9, { action: 'FAILED_EVENT_RESENT', resourceType: 'FAILED_EVENT', resourceId: undefined, actorId: 7, actorName: 'Ana Admin', detail: 'destino=audit, resultado=entregado (201)' })
    auditRespond(() => ({ items: [resent] }))
    await open('/audit-logs')

    const [first] = entries()
    expect(first).toHaveTextContent('Evento fallido reenviado')
    expect(first).toHaveTextContent('destino=audit, resultado=entregado (201)')
    expect(screen.queryByText('FAILED_EVENT_RESENT')).not.toBeInTheDocument()
  })

  it('muestra en texto las acciones de unir y separar (spec incidents/018)', async () => {
    const merged = entry(12, { action: 'INCIDENT_MERGED', resourceType: 'INCIDENT', resourceId: 120, actorId: 8, actorName: 'Olga Operadora', detail: 'absorbedUuid=0f8fad5b-d9cb-469f-a165-70867728950e' })
    const split = entry(13, { action: 'INCIDENT_SPLIT', resourceType: 'INCIDENT', resourceId: 120, actorId: 8, actorName: 'Olga Operadora', detail: 'newUuid=7c9e6679-7425-40de-944b-e07fc1f90ae7' })
    auditRespond(() => ({ items: [split, merged] }))
    await open('/audit-logs')

    const [first, second] = entries()
    expect(first).toHaveTextContent('Reporte separado')
    expect(first).toHaveTextContent('newUuid=7c9e6679-7425-40de-944b-e07fc1f90ae7')
    expect(second).toHaveTextContent('Incidencias unidas')
    expect(second).toHaveTextContent('Incidencia 120 · Olga Operadora')
    expect(screen.queryByText('INCIDENT_MERGED')).not.toBeInTheDocument()
    expect(screen.queryByText('INCIDENT_SPLIT')).not.toBeInTheDocument()
  })

  it.each([
    ['INCIDENT_MERGED', 'Incidencia absorbida'],
    ['INCIDENT_SPLIT', 'Incidencia nueva'],
  ])('en %s dice cuál es la otra incidencia y enlaza a su historia (spec lifecycle/030, criterio 10)', async (action, label) => {
    const other = '0f8fad5b-d9cb-469f-a165-70867728950e'
    auditRespond(() => ({ items: [
      entry(12, { action, resourceType: 'INCIDENT', resourceId: 120, incidentUuid: '3f6c2b9e-8a41-4d0e-9c57-1f2a6b7d8e90', relatedIncidentUuid: other }),
      VALIDATED,
    ] }))
    await open('/audit-logs')

    const [first, second] = entries()
    expect(within(first).getByText(`${label}: ${other}`)).toBeInTheDocument()
    expect(within(first).getByRole('link', { name: 'Ver la otra incidencia' })).toHaveAttribute('href', `/audit-panel?incidentUuid=${other}`)
    expect(within(second).queryByRole('link', { name: 'Ver la otra incidencia' })).not.toBeInTheDocument()
  })

  it('muestra en texto las acciones del plazo de cierre en /audit-logs (spec lifecycle/017, criterio 30)', async () => {
    const set = entry(7, { action: 'AUTO_CLOSE_DEADLINE_SET', actorId: 7, actorName: 'Ana Admin', detail: 'plazo general → 15 días' })
    const removed = entry(8, { action: 'AUTO_CLOSE_DEADLINE_REMOVED', actorId: 7, actorName: 'Ana Admin', detail: '15 días → plazo general' })
    auditRespond(() => ({ items: [set, removed] }))
    await open('/audit-logs')

    const [first, second] = entries()
    expect(first).toHaveTextContent('Plazo de cierre fijado')
    expect(first).toHaveTextContent('Categoría 3 · Ana Admin')
    expect(first).toHaveTextContent('plazo general → 15 días')
    expect(second).toHaveTextContent('Plazo de cierre quitado')
    expect(screen.queryByText('AUTO_CLOSE_DEADLINE_SET')).not.toBeInTheDocument()
    expect(screen.queryByText('AUTO_CLOSE_DEADLINE_REMOVED')).not.toBeInTheDocument()
  })

  it('muestra en texto las acciones de la prioridad sugerida (spec lifecycle/012, criterio 29)', async () => {
    const set = entry(5, { action: 'PRIORITY_SUGGESTION_SET', actorId: 7, actorName: 'Ana Admin', detail: 'sin sugerencia → HIGH' })
    const removed = entry(6, { action: 'PRIORITY_SUGGESTION_REMOVED', actorId: 7, actorName: 'Ana Admin', detail: 'HIGH → sin sugerencia' })
    auditRespond(() => ({ items: [set, removed] }))
    await open()

    const [first, second] = entries()
    expect(first).toHaveTextContent('Prioridad sugerida fijada')
    expect(first).toHaveTextContent('Categoría 3 · Ana Admin')
    expect(second).toHaveTextContent('Prioridad sugerida quitada')
    expect(screen.queryByText('PRIORITY_SUGGESTION_SET')).not.toBeInTheDocument()
    expect(screen.queryByText('PRIORITY_SUGGESTION_REMOVED')).not.toBeInTheDocument()
  })

  it('muestra en texto las acciones y el recurso de los equipos (spec frontend/020, criterio 14)', async () => {
    const actions = ['TEAM_CREATED', 'TEAM_UPDATED', 'TEAM_DEACTIVATED', 'TEAM_ACTIVATED', 'TEAM_MEMBERS_CHANGED']
    auditRespond(() => ({ items: actions.map((action, index) => entry(10 + index, { action, resourceType: 'TEAM', resourceId: 40, actorId: 7, actorName: 'Ana Admin' })) }))
    await open()

    const texts = ['Equipo creado', 'Equipo renombrado', 'Equipo dado de baja', 'Equipo reactivado', 'Miembros del equipo cambiados']
    entries().forEach((item, index) => {
      expect(item).toHaveTextContent(texts[index])
      expect(item).toHaveTextContent('Equipo 40 · Ana Admin')
    })
    for (const action of actions) expect(screen.queryByText(action)).not.toBeInTheDocument()
  })

  it.each(['ADMIN', 'AUDITOR'] as const)('%s filtra por "Equipo" y se envía resourceType=TEAM (spec frontend/020, criterio 14)', async role => {
    const requests = auditRespond(() => ({ items: [VALIDATED] }))
    await open(role === 'ADMIN' ? '/admin/audit-logs' : '/audit-logs', role)
    const user = userEvent.setup()

    await user.selectOptions(screen.getByLabelText('Tipo de recurso'), 'Equipo')
    await user.type(screen.getByLabelText('Id del recurso'), '40')
    await user.click(screen.getByRole('button', { name: 'Aplicar filtros' }))

    await waitFor(() => expect(requests).toHaveLength(2))
    expect(Object.fromEntries(requests[1])).toEqual({ pageSize: '20', resourceType: 'TEAM', resourceId: '40' })
  })

  it('"Cargar más" pide la página siguiente y desaparece al final (criterio 10)', async () => {
    const requests = auditRespond(params => params.get('pageToken')
      ? { items: [CLOSED], nextPageToken: null }
      : { items: [CREATED], nextPageToken: 'cursor-1' })
    await open()

    await userEvent.setup().click(screen.getByRole('button', { name: 'Cargar más' }))

    await waitFor(() => expect(entries()).toHaveLength(2))
    expect(requests[1].get('pageToken')).toBe('cursor-1')
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument()
  })

  it('"Ver solo sus acciones" filtra por esa persona y "Quitar" vuelve a todas (criterio 11)', async () => {
    const requests = auditRespond(() => ({ items: [CREATED, CLOSED] }))
    await open()
    const user = userEvent.setup()

    expect(within(entries()[1]).queryByRole('button', { name: /Ver solo/ })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Ver solo las acciones de Ana Admin' }))

    expect(await screen.findByText('Acciones de Ana Admin')).toBeInTheDocument()
    await waitFor(() => expect(requests.at(-1)?.get('actorId')).toBe('7'))
    await user.click(screen.getByRole('button', { name: 'Quitar' }))
    await waitFor(() => expect(requests.at(-1)?.has('actorId')).toBe(false))
  })

  it('aplica los filtros con las fechas en la hora de España (criterio 12)', async () => {
    const requests = auditRespond(() => ({ items: [VALIDATED] }))
    await open()
    const user = userEvent.setup()

    expect(screen.getByLabelText('Id del recurso')).toBeDisabled()
    await user.selectOptions(screen.getByLabelText('Tipo de recurso'), 'Incidencia')
    await user.type(screen.getByLabelText('Id del recurso'), '120')
    fireEvent.change(screen.getByLabelText('Desde'), { target: { value: '2026-11-01' } })
    fireEvent.change(screen.getByLabelText('Hasta'), { target: { value: '2026-11-05' } })
    await user.click(screen.getByRole('button', { name: 'Aplicar filtros' }))

    await waitFor(() => expect(requests).toHaveLength(2))
    expect(Object.fromEntries(requests[1])).toEqual({
      pageSize: '20', resourceType: 'INCIDENT', resourceId: '120',
      from: '2026-10-31T23:00:00.000Z', to: '2026-11-05T23:00:00.000Z',
    })
  })

  it('avisa si "desde" es posterior a "hasta" sin llamar a la API (criterio 12)', async () => {
    const requests = auditRespond(() => ({ items: [CREATED] }))
    await open()

    fireEvent.change(screen.getByLabelText('Desde'), { target: { value: '2026-11-05' } })
    fireEvent.change(screen.getByLabelText('Hasta'), { target: { value: '2026-11-01' } })
    await userEvent.setup().click(screen.getByRole('button', { name: 'Aplicar filtros' }))

    expect(await screen.findByText('La fecha "desde" no puede ser posterior a "hasta".')).toBeInTheDocument()
    expect(requests).toHaveLength(1)
  })

  it('sin resultados lo dice (criterio 12)', async () => {
    auditRespond(() => ({ items: [] }))
    renderApp('/admin/audit-logs', 'ADMIN')

    expect(await screen.findByText('No hay entradas con estos filtros.')).toBeInTheDocument()
  })

  it('si no carga, lo dice y deja reintentar (criterio 15)', async () => {
    let calls = 0
    server.use(http.get('*/api/v1/audit-logs', () => {
      calls++
      return calls === 1 ? HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR' }, { status: 500 }) : HttpResponse.json({ items: [CREATED] })
    }))
    renderApp('/admin/audit-logs', 'ADMIN')

    expect(await screen.findByRole('alert')).toHaveTextContent('Ha fallado algo en el servidor.')
    await userEvent.setup().click(screen.getByRole('button', { name: 'Reintentar' }))
    expect(await screen.findByRole('list', { name: 'Entradas de la auditoría' })).toBeInTheDocument()
  })
})

describe('Auditoría compartida con el auditor (spec frontend/019)', () => {
  it('el auditor la abre como su área de solo lectura, sin enlaces a las incidencias ni botón atrás (criterios 1 y 3)', async () => {
    auditRespond(() => ({ items: [CREATED, VALIDATED] }))
    await open('/audit-logs', 'AUDITOR')

    expect(screen.getByRole('heading', { level: 1, name: 'Auditoría' })).toBeInTheDocument()
    expect(screen.getByText('Solo lectura')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Volver' })).not.toBeInTheDocument()
    const validated = entries()[1]
    expect(validated).toHaveTextContent('Incidencia 120')
    expect(within(validated).queryByRole('link')).not.toBeInTheDocument()
  })

  it('el ADMIN conserva el enlace a la incidencia y el botón atrás, sin la etiqueta (criterio 3)', async () => {
    auditRespond(() => ({ items: [VALIDATED] }))
    await open('/audit-logs')

    expect(within(entries()[0]).getByRole('link', { name: 'Incidencia 120' })).toHaveAttribute('href', '/incidents/120')
    expect(screen.getByRole('button', { name: 'Volver' })).toBeInTheDocument()
    expect(screen.queryByText('Solo lectura')).not.toBeInTheDocument()
  })

  it('el ADMIN entra desde Administración y "Volver" le devuelve allí (criterio 4)', async () => {
    auditRespond(() => ({ items: [VALIDATED] }))
    const router = renderApp('/admin', 'ADMIN')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('link', { name: /^Auditoría/ }))
    await screen.findByRole('list', { name: 'Entradas de la auditoría' })
    expect(router.state.location.pathname).toBe('/audit-logs')
    await user.click(screen.getByRole('button', { name: 'Volver' }))

    expect(await screen.findByRole('heading', { level: 1, name: 'Administración' })).toBeInTheDocument()
  })

  it('/admin/audit-logs lleva a /audit-logs conservando la consulta (criterio 4)', async () => {
    const requests = auditRespond(() => ({ items: [VALIDATED] }))
    const router = await open('/admin/audit-logs?resourceType=INCIDENT&resourceId=120')

    expect(router.state.location.pathname).toBe('/audit-logs')
    expect(router.state.location.search).toBe('?resourceType=INCIDENT&resourceId=120')
    expect(requests[0].get('resourceId')).toBe('120')
  })

  it('los filtros aplicados van en la URL, sin añadir entradas al historial, y la misma URL da la misma consulta (criterio 5)', async () => {
    const requests = auditRespond(() => ({ items: [VALIDATED] }))
    const router = await open('/audit-logs', 'AUDITOR')
    const user = userEvent.setup()

    await user.selectOptions(screen.getByLabelText('Tipo de recurso'), 'Incidencia')
    await user.type(screen.getByLabelText('Id del recurso'), '120')
    fireEvent.change(screen.getByLabelText('Desde'), { target: { value: '2026-11-01' } })
    fireEvent.change(screen.getByLabelText('Hasta'), { target: { value: '2026-11-05' } })
    await user.click(screen.getByRole('button', { name: 'Aplicar filtros' }))

    await waitFor(() => expect(requests).toHaveLength(2))
    expect(router.state.location.search).toBe('?resourceType=INCIDENT&resourceId=120&from=2026-11-01&to=2026-11-05')
    expect(router.state.historyAction).toBe('REPLACE')
    const applied = Object.fromEntries(requests[1])
    cleanup()

    // and: otra pestaña con la misma dirección
    const again = auditRespond(() => ({ items: [VALIDATED] }))
    await open('/audit-logs?resourceType=INCIDENT&resourceId=120&from=2026-11-01&to=2026-11-05', 'AUDITOR')
    expect(Object.fromEntries(again[0])).toEqual(applied)
    expect(screen.getByLabelText('Tipo de recurso')).toHaveValue('INCIDENT')
    expect(screen.getByLabelText('Id del recurso')).toHaveValue('120')
    expect(screen.getByLabelText('Desde')).toHaveValue('2026-11-01')
  })

  it('"Ver solo sus acciones" también va en la URL y se recupera con el nombre de la persona (criterio 5)', async () => {
    const requests = auditRespond(() => ({ items: [CREATED] }))
    const router = await open('/audit-logs', 'AUDITOR')

    await userEvent.setup().click(screen.getByRole('button', { name: 'Ver solo las acciones de Ana Admin' }))
    await waitFor(() => expect(router.state.location.search).toBe('?actorId=7'))
    cleanup()

    const again = auditRespond(() => ({ items: [CREATED] }))
    await open('/audit-logs?actorId=7', 'AUDITOR')
    expect(requests.at(-1)?.get('actorId')).toBe('7')
    expect(again[0].get('actorId')).toBe('7')
    expect(await screen.findByText('Acciones de Ana Admin')).toBeInTheDocument()
  })

  it('con la sesión caducada a mitad de consulta, al volver a entrar regresa a la misma consulta (criterio 6)', async () => {
    let expired = false
    const requests = auditRespond(params => params.get('pageToken')
      ? { items: [CLOSED], nextPageToken: null }
      : { items: [VALIDATED], nextPageToken: 'cursor-1' })
    server.use(http.get('*/api/v1/audit-logs', () => expired
      ? HttpResponse.json({ status: 401, code: 'UNAUTHENTICATED' }, { status: 401 })
      : undefined))
    const router = await open('/audit-logs?resourceType=INCIDENT&resourceId=120', 'AUDITOR')
    const user = userEvent.setup()

    // when: la siguiente página responde 401
    expired = true
    await user.click(screen.getByRole('button', { name: 'Cargar más' }))
    expect(await screen.findByRole('status')).toHaveTextContent('Tu sesión ha caducado. Vuelve a entrar.')
    expect(router.state.location.pathname).toBe('/login')

    // and: vuelve a entrar
    expired = false
    await user.type(screen.getByLabelText('Correo electrónico'), users.AUDITOR.email)
    await user.type(screen.getByLabelText('Contraseña'), PASSWORD)
    await user.click(screen.getByRole('button', { name: 'Entrar' }))

    // then: la misma ruta, con los mismos filtros y la misma consulta a la API
    await screen.findByRole('list', { name: 'Entradas de la auditoría' })
    expect(router.state.location.pathname).toBe('/audit-logs')
    expect(router.state.location.search).toBe('?resourceType=INCIDENT&resourceId=120')
    expect(Object.fromEntries(requests.at(-1)!)).toEqual(Object.fromEntries(requests[0]))
    expect(screen.getByLabelText('Id del recurso')).toHaveValue('120')
  })

  it('ignora en la URL las fechas y los ids mal formados, sin romper la pantalla (criterio 5)', async () => {
    const requests = auditRespond(() => ({ items: [VALIDATED] }))
    await open('/audit-logs?resourceType=INCIDENT&resourceId=12a&from=2026-13-45&to=abc&actorId=-3', 'AUDITOR')

    expect(Object.fromEntries(requests[0])).toEqual({ pageSize: '20', resourceType: 'INCIDENT' })
    expect(screen.getByLabelText('Desde')).toHaveValue('')
  })

  it('"Aplicar filtros" sin cambios vuelve a pedir la lista (criterio 5)', async () => {
    const requests = auditRespond(() => ({ items: [VALIDATED] }))
    await open('/audit-logs?resourceType=INCIDENT', 'AUDITOR')

    await userEvent.setup().click(screen.getByRole('button', { name: 'Aplicar filtros' }))

    await waitFor(() => expect(requests).toHaveLength(2))
    expect(Object.fromEntries(requests[1])).toEqual(Object.fromEntries(requests[0]))
  })

  it('"Ver solo sus acciones" no borra lo escrito sin aplicar en el formulario (criterio 5)', async () => {
    auditRespond(() => ({ items: [CREATED] }))
    await open('/audit-logs', 'AUDITOR')

    fireEvent.change(screen.getByLabelText('Desde'), { target: { value: '2026-11-01' } })
    await userEvent.setup().click(screen.getByRole('button', { name: 'Ver solo las acciones de Ana Admin' }))

    expect(await screen.findByText('Acciones de Ana Admin')).toBeInTheDocument()
    expect(screen.getByLabelText('Desde')).toHaveValue('2026-11-01')
  })

  it('/admin/audit-logs conserva también el hash (criterio 4)', async () => {
    auditRespond(() => ({ items: [VALIDATED] }))
    const router = await open('/admin/audit-logs?resourceType=INCIDENT#lista')

    expect(router.state.location.hash).toBe('#lista')
  })
})

describe('de una entrada a su historia (spec frontend/022, criterios 33 y 34)', () => {
  const UUID = '3f6c2b9e-8a41-4d0e-9c57-1f2a6b7d8e90'
  const WITH_UUID = entry(10, { action: 'INCIDENT_VALIDATED', resourceType: 'INCIDENT', resourceId: 120, incidentUuid: UUID })

  it.each(['ADMIN', 'AUDITOR'] as const)('%s ve "Ver su historia" solo en las entradas con UUID', async role => {
    auditRespond(() => ({ items: [WITH_UUID, CREATED, CLOSED] }))
    await open('/audit-logs', role)

    const [withUuid, category, closed] = entries()
    const link = within(withUuid).getByRole('link', { name: 'Ver su historia: Incidencia 120' })
    expect(link).toHaveTextContent('Ver su historia')
    expect(link).toHaveAttribute('href', `/audit-panel?incidentUuid=${UUID}`)
    for (const item of [category, closed]) {
      expect(within(item).queryByRole('link', { name: /^Ver su historia/ })).not.toBeInTheDocument()
    }
  })

  it.each(['ADMIN', 'AUDITOR'] as const)('%s filtra por el número, abre la historia y vuelve a sus filtros, sin escribir el UUID en la consola', async role => {
    const written = (['log', 'info', 'warn', 'error', 'debug'] as const)
      .map(method => vi.spyOn(console, method).mockImplementation(() => {}))
    const requests = auditRespond(() => ({ items: [WITH_UUID] }))
    const panelRequests: URLSearchParams[] = []
    server.use(http.get('*/audit/api/v1/audit-events', ({ request }) => {
      panelRequests.push(new URL(request.url).searchParams)
      return HttpResponse.json({ items: [] })
    }))
    const router = await open('/audit-logs', role)
    const user = userEvent.setup()

    await user.selectOptions(screen.getByLabelText('Tipo de recurso'), 'Incidencia')
    await user.type(screen.getByLabelText('Id del recurso'), '120')
    await user.click(screen.getByRole('button', { name: 'Aplicar filtros' }))
    await waitFor(() => expect(requests).toHaveLength(2))
    await user.click(await screen.findByRole('link', { name: 'Ver su historia: Incidencia 120' }))

    expect(await screen.findByRole('heading', { name: `Historia de la incidencia ${UUID}` })).toBeInTheDocument()
    expect(await screen.findByText('No hay eventos con estos filtros.')).toBeInTheDocument()
    expect(panelRequests.map(params => Object.fromEntries(params))).toEqual([{ incidentUuid: UUID }])

    await act(() => router.navigate(-1))

    await screen.findByRole('list', { name: 'Entradas de la auditoría' })
    expect(router.state.location.pathname).toBe('/audit-logs')
    expect(router.state.location.search).toBe('?resourceType=INCIDENT&resourceId=120')
    expect(screen.getByLabelText('Id del recurso')).toHaveValue('120')
    expect(written.flatMap(spy => spy.mock.calls).join(' ')).not.toContain(UUID)
    for (const spy of written) spy.mockRestore()
  })
})
