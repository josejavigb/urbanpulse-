import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { delay, http, HttpResponse } from 'msw'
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
  const comment = (id: number, authorId: number, body: string, fromReporter = true) => ({ id, authorId, body, fromReporter, createdAt: '2026-10-31T10:00:00Z' })
  const authorOf = async (body: string) => (await screen.findByText(body)).closest('li')!
  beforeEach(() => server.use(http.get('*/api/v1/incidents/42/comments', () => HttpResponse.json({ items: [
    comment(1, ANA, 'Soy Ana'), comment(2, LUIS, 'Soy Luis'), comment(3, 3, 'Vamos mañana', false), comment(4, 2, 'Lo reviso yo', false),
  ] }))))

  it('los dos reportantes salen como «Persona que reportó» y el personal, como «Personal»', async () => {
    renderApp('/incidents/42', 'OPERATOR')
    expect(await authorOf('Soy Luis')).toHaveTextContent(/^Persona que reportó/)
    expect(await authorOf('Soy Ana')).toHaveTextContent(/^Persona que reportó/)
    expect(await authorOf('Vamos mañana')).toHaveTextContent(/^Personal ·/)
    expect(await authorOf('Lo reviso yo')).toHaveTextContent(/^Tú ·/)
  })

  it('regression: tras separar el reporte original, el ciudadano que queda sigue siendo «Persona que reportó» (D-F7)', async () => {
    // La incidencia conserva el reporterId de Ana, pero solo queda el reporte de Luis
    respondIncident({ reportCount: 1 })
    renderApp('/incidents/42', 'OPERATOR')
    expect(await screen.findByText(/· 1 reporte$/)).toBeInTheDocument()
    expect(await authorOf('Soy Luis')).toHaveTextContent(/^Persona que reportó/)
    expect(await authorOf('Vamos mañana')).toHaveTextContent(/^Personal ·/)
    expect(reportsRequested).not.toHaveBeenCalled()
  })

  it('el ciudadano sale como «Tú» en los suyos', async () => {
    respondIncident({ reporterId: 1, reportCount: null })
    server.use(http.get('*/api/v1/incidents/42/comments', () => HttpResponse.json({ items: [comment(1, 1, 'Soy yo'), comment(2, 3, 'Vamos mañana', false)] })))
    renderApp('/incidents/42', 'CITIZEN')
    expect(await authorOf('Soy yo')).toHaveTextContent(/^Tú ·/)
    expect(await authorOf('Vamos mañana')).toHaveTextContent(/^Personal ·/)
  })

  it('no depende de la lista de reportes: si falla, salen igual', async () => {
    server.use(http.get('*/api/v1/incidents/42/reports', () => problem(500, 'INTERNAL_ERROR')))
    renderApp('/incidents/42', 'OPERATOR')
    await within(await card()).findByRole('alert')
    expect(await authorOf('Soy Luis')).toHaveTextContent(/^Persona que reportó/)
  })

})

describe('Separar un reporte (spec frontend/023)', () => {
  type Sent = { body: unknown; key: string | null }
  let sent: Sent[]
  beforeEach(() => { sent = [] })

  /** Responde a :split con cada respuesta en orden; la última se repite. */
  function respondSplit(...responses: (() => Response)[]) {
    server.use(http.post('*/api/v1/incidents/42\\:split', async ({ request }) => {
      sent.push({ body: await request.json(), key: request.headers.get('Idempotency-Key') })
      return responses[Math.min(sent.length, responses.length) - 1]()
    }))
  }
  const splitDone = () => HttpResponse.json({ originId: 42, newIncidentId: 103, originReportCount: 1 })
  const openForm = async (reportId = 102) => userEvent.click(await screen.findByRole('button', { name: `Separar reporte ${reportId}` }))
  const reason = () => screen.getByLabelText('Motivo')
  const submit = () => userEvent.click(screen.getByRole('button', { name: 'Separar' }))

  it('criterio 7: abre el formulario con el reporte, el motivo y el aviso, y le da el foco', async () => {
    renderApp('/incidents/42', 'OPERATOR')
    await openForm()
    const title = screen.getByRole('heading', { name: 'Separar el reporte 102' })
    expect(reason()).toHaveAccessibleDescription('Por qué es otra avería 0 / 500')
    expect(screen.getByText(/^Se creará una incidencia nueva, reportada y sin asignar/)).toBeInTheDocument()
    expect(document.activeElement).not.toBe(document.body)
    expect(document.activeElement).toContainElement(title)
    // Con uno abierto no se abre otro: se perdería lo escrito
    expect(screen.getByRole('button', { name: 'Separar reporte 101' })).toBeDisabled()
  })

  it('criterio 8: sin motivo lo pide y no llama a la API', async () => {
    respondSplit(splitDone)
    renderApp('/incidents/42', 'OPERATOR')
    await openForm()
    await userEvent.type(reason(), '   ')
    await submit()
    expect(reason()).toHaveAccessibleDescription(expect.stringContaining('Escribe el motivo.'))
    expect(sent).toEqual([])
  })

  it('criterio 9: separa, lo dice con un enlace a la nueva y actualiza el detalle, aunque quede un solo reporte', async () => {
    respondSplit(() => {
      respondIncident({ reportCount: 1 })
      server.use(http.get('*/api/v1/incidents/42/reports', () => HttpResponse.json({ items: [fromAna] })))
      return splitDone()
    })
    renderApp('/incidents/42', 'OPERATOR')
    await openForm()
    await userEvent.type(reason(), '  Es otra farola ')
    await submit()

    const result = await screen.findByText('Reporte 102 separado.')
    expect(await screen.findByText(/· 1 reporte$/)).toBeInTheDocument()
    expect(sent).toEqual([{ body: { reportId: 102, reason: 'Es otra farola' }, key: expect.stringMatching(/^[0-9a-f-]{36}$/) }])
    expect(result.closest('[aria-live]')).toBeInTheDocument()
    expect(document.activeElement).not.toBe(document.body)
    expect(document.activeElement).toContainElement(result)
    expect(screen.getByRole('link', { name: 'Abrir la incidencia 103' })).toHaveAttribute('href', '/incidents/103')
    expect(screen.queryByLabelText('Motivo')).not.toBeInTheDocument()
    const region = await card()
    expect(within(region).getByRole('heading', { name: 'Reportes (1)' })).toBeInTheDocument()
    await waitFor(() => expect(within(region).getAllByRole('listitem')).toHaveLength(1))
    expect(within(region).getByRole('listitem')).toHaveTextContent('Reporte 101')
    expect(screen.queryByRole('button', { name: /^Separar/ })).not.toBeInTheDocument()
  })

  it.each([
    [409, 'INCIDENT_NOT_SPLITTABLE', 'La incidencia está cerrada o rechazada, o solo le queda un reporte.', true],
    [409, 'INCIDENT_LOCKED', 'Otra persona ha cambiado la incidencia mientras tanto.', true],
    [409, 'IDEMPOTENCY_KEY_REUSED', 'Ya se había hecho.', true],
    [409, 'IDEMPOTENCY_KEY_IN_PROGRESS', 'El envío anterior sigue en curso.', false],
    [404, 'REPORT_NOT_FOUND', 'Ese reporte ya no está en esta incidencia.', true],
    [404, 'INCIDENT_NOT_FOUND', 'Puede que se haya unido a otra.', false],
    [0, 'NETWORK_ERROR', 'No hay conexión con el servidor.', false],
  ] as const)('criterio 10: con %s %s lo explica y conserva el motivo', async (status, code, text, refreshes) => {
    respondSplit(() => status === 0 ? HttpResponse.error() : problem(status, code))
    renderApp('/incidents/42', 'OPERATOR')
    await openForm()
    await userEvent.type(reason(), 'Es otra farola')
    await submit()
    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent(text)
    expect(alert).not.toHaveTextContent('DETALLE INTERNO')
    expect(within(alert).queryAllByRole('button', { name: 'Actualizar incidencia' })).toHaveLength(refreshes ? 1 : 0)
    expect(reason()).toHaveValue('Es otra farola')
  })

  it('criterio 10: «Actualizar incidencia» recarga y conserva el motivo, aunque ya no se pueda separar', async () => {
    respondSplit(() => problem(409, 'INCIDENT_NOT_SPLITTABLE'))
    renderApp('/incidents/42', 'OPERATOR')
    await openForm()
    await userEvent.type(reason(), 'Es otra farola')
    await submit()
    const alert = await screen.findByRole('alert')
    respondIncident({ reportCount: 1, status: 'CLOSED' })
    await userEvent.click(within(alert).getByRole('button', { name: 'Actualizar incidencia' }))

    expect(await screen.findByText(/· 1 reporte$/)).toBeInTheDocument()
    await waitFor(() => expect(reportsRequested).toHaveBeenCalledTimes(2))
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(reason()).toHaveValue('Es otra farola')
    // El botón pulsado ya no está: el foco sigue en el formulario, no al principio de la página
    expect(document.activeElement).toContainElement(reason())
    expect(document.activeElement).not.toBe(document.body)
  })

  it('criterio 15: al cancelar, el foco se queda en la tarjeta', async () => {
    renderApp('/incidents/42', 'OPERATOR')
    await openForm()
    await userEvent.click(screen.getByRole('button', { name: 'Cancelar' }))
    expect(screen.queryByLabelText('Motivo')).not.toBeInTheDocument()
    expect(await card()).toContainElement(document.activeElement as HTMLElement)
  })

  it('criterio 10: el botón general «Actualizar incidencia» tampoco borra el motivo', async () => {
    renderApp('/incidents/42', 'OPERATOR')
    await openForm()
    await userEvent.type(reason(), 'Es otra farola')
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar incidencia' }))
    await waitFor(() => expect(reportsRequested).toHaveBeenCalledTimes(2))
    await waitFor(() => expect(screen.queryByText('Actualizando incidencia…')).not.toBeInTheDocument())
    expect(reason()).toHaveValue('Es otra farola')
  })

  it('criterio 11: reintentar usa la misma clave, aunque cambie el motivo; cerrar y abrir usa otra', async () => {
    respondSplit(() => HttpResponse.error(), () => problem(409, 'INCIDENT_LOCKED'))
    renderApp('/incidents/42', 'OPERATOR')
    await openForm()
    await userEvent.type(reason(), 'Es otra')
    await submit()
    await screen.findByText('No hay conexión con el servidor.')
    await userEvent.type(reason(), ' farola')
    await submit()
    await userEvent.click(within(await screen.findByRole('alert')).getByRole('button', { name: 'Actualizar incidencia' }))
    await submit()
    await waitFor(() => expect(sent).toHaveLength(3))
    await screen.findByRole('alert')
    await userEvent.click(screen.getByRole('button', { name: 'Cancelar' }))
    await openForm()
    expect(reason()).toHaveValue('')
    await userEvent.type(reason(), 'Es otra farola')
    await submit()
    await waitFor(() => expect(sent).toHaveLength(4))

    const keys = sent.map(({ key }) => key)
    expect(new Set(keys.slice(0, 3)).size).toBe(1)
    expect(keys[3]).not.toBe(keys[0])
    expect(keys[3]).toMatch(/^[0-9a-f-]{36}$/)
  })

  it.each([
    ['TECHNICIAN', 'VALIDATED', false], ['ADMIN', 'VALIDATED', false],
    ['OPERATOR', 'CLOSED', false], ['OPERATOR', 'REJECTED', false], ['OPERATOR', 'RESOLVED', true],
  ] as const)('criterio 12: %s con la incidencia %s, ¿puede separar? %s', async (role, status, allowed) => {
    respondIncident({ status })
    renderApp('/incidents/42', role)
    expect(await within(await card()).findAllByRole('listitem')).toHaveLength(2)
    expect(screen.queryAllByRole('button', { name: /^Separar reporte/ })).toHaveLength(allowed ? 2 : 0)
  })

  it('criterio 13: mientras se envía no se puede enviar otra vez ni cancelar', async () => {
    let release!: () => void
    const pending = new Promise<void>(resolve => { release = resolve })
    server.use(http.post('*/api/v1/incidents/42\\:split', async () => { await pending; await delay(0); return splitDone() }))
    renderApp('/incidents/42', 'OPERATOR')
    await openForm()
    await userEvent.type(reason(), 'Es otra farola')
    await submit()
    expect(screen.getByRole('button', { name: 'Enviando…' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Cancelar' })).toBeDisabled()
    release()
    expect(await screen.findByText('Reporte 102 separado.')).toBeInTheDocument()
  })
})
