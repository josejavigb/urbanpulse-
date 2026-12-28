import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'

startApiServer()

// Las 00:30 del 28 de diciembre en Madrid, cuando en UTC aún es el día 27
beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'] })
  vi.setSystemTime(new Date('2026-12-27T23:30:00Z'))
})
afterEach(() => vi.useRealTimers())

const PERIOD = { from: '2026-11-29', to: '2026-12-28' }
const PANEL = '/audit-panel?view=indicators'
const NAMES = ['activity', 'state-durations', 'staff-activity', 'reopened-rejected'] as const
type Name = (typeof NAMES)[number]

const DATA: Record<Name, object> = {
  activity: { items: [
    { periodStart: '2026-12-07', type: 'INCIDENT_STARTED', count: 4 },
    { periodStart: '2026-12-07', type: 'INCIDENT_CLOSED', count: 9 },
    { periodStart: '2026-12-14', type: 'INCIDENT_STARTED', count: 2 },
  ] },
  'state-durations': { items: [
    { status: 'ASSIGNED', medianHours: 12.345, p90Hours: 40, sampleSize: 17 },
    { status: 'NUEVO', medianHours: 0, p90Hours: 0.5, sampleSize: 1 },
  ] },
  'staff-activity': { items: [
    { actorId: 7, name: 'Ana Ruiz', role: 'OPERATOR', count: 31 },
    { actorId: 8, name: null, role: 'TECHNICIAN', count: 3 },
  ] },
  'reopened-rejected': { items: [{ periodStart: '2026-12-07', reopened: 5, rejected: 1 }] },
}

type Answer = (params: URLSearchParams) => Response | undefined

// Responde a las cuatro estadísticas y guarda cada consulta; answers cambia las que el test diga
function respond(answers: Partial<Record<Name, Answer>> = {}) {
  const requests = Object.fromEntries(NAMES.map(name => [name, []])) as unknown as Record<Name, Record<string, string>[]>
  server.use(...NAMES.map(name => http.get(`*/audit/api/v1/audit-stats/${name}`, ({ request }) => {
    const params = new URL(request.url).searchParams
    requests[name].push(Object.fromEntries(params))
    return answers[name]?.(params) ?? HttpResponse.json(DATA[name])
  })))
  return requests
}

const failure = (status: number, code: string) => () => HttpResponse.json({ code }, { status })
const card = (name: string) => screen.getByRole('region', { name })
const rowsOf = (name: string) => within(card(name)).getAllByRole('row').slice(1)
  .map(row => [...row.querySelectorAll('th, td')].map(cell => cell.textContent))
const button = (name: string) => screen.getByRole('button', { name })

async function open(path = PANEL) {
  const router = renderApp(path, 'AUDITOR')
  await waitFor(() => expect(screen.getAllByRole('table')).toHaveLength(4))
  return router
}

describe('Indicadores (spec frontend/022)', () => {
  it('sin periodo en la URL pide los últimos 30 días de Madrid por semana, y groupBy solo donde se admite (criterios 15 y 16)', async () => {
    const requests = respond()
    await open()

    expect(requests).toEqual({
      activity: [{ ...PERIOD, groupBy: 'WEEK' }],
      'state-durations': [PERIOD],
      'staff-activity': [PERIOD],
      'reopened-rejected': [{ ...PERIOD, groupBy: 'WEEK' }],
    })
    expect(screen.getByLabelText('Desde')).toHaveValue(PERIOD.from)
    expect(screen.getByLabelText('Hasta')).toHaveValue(PERIOD.to)
    expect(screen.getByLabelText('Agrupar por')).toHaveValue('WEEK')
  })

  it('al aplicar otro periodo vuelve a pedir los cuatro, sin añadir historial (criterio 16)', async () => {
    const requests = respond()
    const router = await open()
    const user = userEvent.setup()

    await user.clear(screen.getByLabelText('Desde'))
    await user.type(screen.getByLabelText('Desde'), '2026-12-01')
    await user.selectOptions(screen.getByLabelText('Agrupar por'), 'Día')
    await user.click(button('Aplicar'))

    await waitFor(() => expect(requests['reopened-rejected']).toHaveLength(2))
    const period = { from: '2026-12-01', to: PERIOD.to }
    expect(requests.activity[1]).toEqual({ ...period, groupBy: 'DAY' })
    expect(requests['state-durations'][1]).toEqual(period)
    expect(requests['staff-activity'][1]).toEqual(period)
    expect(requests['reopened-rejected'][1]).toEqual({ ...period, groupBy: 'DAY' })
    expect(router.state.location.search).toBe('?view=indicators&from=2026-12-01&to=2026-12-28&groupBy=DAY')
    expect(router.state.historyAction).toBe('REPLACE')
    await waitFor(() => expect(rowsOf('Reabiertas y rechazadas')).toEqual([['7 dic 2026', '5', '1']]))
    expect(within(card('Actividad')).queryByText(/primera y la última semana/)).not.toBeInTheDocument()
  })

  it('aplicar el mismo periodo repite las cuatro peticiones', async () => {
    const requests = respond()
    await open()

    await userEvent.click(button('Aplicar'))

    await waitFor(() => expect(NAMES.map(name => requests[name].length)).toEqual([2, 2, 2, 2]))
  })

  it('la actividad se ve acción por acción, con las cifras del servicio (criterio 17)', async () => {
    respond()
    await open()

    const action = within(card('Actividad')).getByLabelText('Acción')
    expect(within(action).getAllByRole('option').map(option => option.textContent))
      .toEqual(['Incidencia empezada', 'Incidencia cerrada'])
    expect(rowsOf('Actividad')).toEqual([['Semana del 7 dic 2026', '4'], ['Semana del 14 dic 2026', '2']])
    expect(card('Actividad')).toHaveTextContent('Las semanas sin acciones no aparecen.')
    expect(card('Actividad')).toHaveTextContent('La primera y la última semana solo cuentan los días pedidos.')

    await userEvent.selectOptions(action, 'Incidencia cerrada')

    expect(rowsOf('Actividad')).toEqual([['Semana del 7 dic 2026', '9']])
  })

  it('el tiempo en cada estado muestra mediana, p90 y periodos, y explica qué significan (criterio 18)', async () => {
    respond()
    await open()

    expect(rowsOf('Tiempo en cada estado')).toEqual([['Asignada', '12,35 h', '40 h', '17'], ['NUEVO', '0 h', '0,5 h', '1']])
    expect(card('Tiempo en cada estado'))
      .toHaveTextContent('Nueve de cada diez periodos duran el p90 o menos. Solo cuentan los periodos terminados.')
  })

  it('la actividad por persona tiene una fila por persona y "Cargar más" (criterio 19)', async () => {
    const requests = respond({ 'staff-activity': params => HttpResponse.json(params.has('pageToken')
      ? { items: [{ actorId: 9, name: 'Eva Gil', role: 'ADMIN', count: 1 }] }
      : { ...DATA['staff-activity'], nextPageToken: 't1' }) })
    await open()

    expect(rowsOf('Actividad por persona')).toEqual([['Ana Ruiz · Operador', '31'], ['Usuario 8 · Técnico', '3']])

    await userEvent.click(button('Cargar más'))

    await waitFor(() => expect(rowsOf('Actividad por persona')).toHaveLength(3))
    expect(requests['staff-activity'][1]).toEqual({ ...PERIOD, pageToken: 't1' })
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument()
  })

  it('si falla la página siguiente de personas, conserva las cargadas', async () => {
    respond({ 'staff-activity': params => params.has('pageToken')
      ? new HttpResponse(null, { status: 502 })
      : HttpResponse.json({ ...DATA['staff-activity'], nextPageToken: 't1' }) })
    await open()

    await userEvent.click(button('Cargar más'))

    expect(await within(card('Actividad por persona')).findByRole('alert')).toHaveTextContent('El servicio de auditoría no responde.')
    expect(rowsOf('Actividad por persona')).toHaveLength(2)
  })

  it('reabiertas y rechazadas muestra las dos cifras y dice qué cuenta (criterio 20)', async () => {
    respond()
    await open()

    expect(rowsOf('Reabiertas y rechazadas')).toEqual([['Semana del 7 dic 2026', '5', '1']])
    expect(card('Reabiertas y rechazadas')).toHaveTextContent('Cuenta acciones, no incidencias distintas.')
  })

  it('solo las tablas por periodo limitan su altura, y avisan de que hay más filas (criterio 37)', async () => {
    // jsdom no mide: todas las tablas dicen tener más contenido del que se ve
    const heights = [
      vi.spyOn(Element.prototype, 'scrollHeight', 'get').mockReturnValue(800),
      vi.spyOn(Element.prototype, 'clientHeight', 'get').mockReturnValue(360),
    ]
    respond()
    await open()

    const hints = (name: string) => within(card(name)).queryAllByText('Más filas ↓')
    for (const name of ['Actividad', 'Reabiertas y rechazadas']) expect(hints(name)).toHaveLength(1)
    for (const name of ['Actividad por persona', 'Tiempo en cada estado']) {
      expect(hints(name)).toHaveLength(0)
      expect(within(card(name)).getByRole('region')).not.toHaveClass('up-bars--limited')
    }
    heights.forEach(spy => spy.mockRestore())
  })

  it('con un 422 explica el periodo una sola vez, sin tarjetas (criterio 22)', async () => {
    const invalid: Answer = params => (params.get('from') ? undefined : failure(422, 'VALIDATION_ERROR')())
    const requests = respond(Object.fromEntries(NAMES.map(name => [name, invalid])))
    await open()
    const user = userEvent.setup()

    await user.clear(screen.getByLabelText('Desde'))
    await user.click(button('Aplicar'))

    expect(await screen.findByRole('alert'))
      .toHaveTextContent('Revisa el periodo. Hacen falta las dos fechas, en orden y con 366 días como mucho.')
    await waitFor(() => expect(NAMES.map(name => requests[name].length)).toEqual([2, 2, 2, 2]))
    expect(requests.activity[1]).toEqual({ to: PERIOD.to, groupBy: 'WEEK' })
    expect(screen.getAllByRole('alert')).toHaveLength(1)
    expect(screen.queryByRole('table')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Reintentar' })).not.toBeInTheDocument()
    expect(screen.getByLabelText('Desde')).toHaveValue('')
  })

  it('mientras carga lo dice, y sin datos no es un error (criterios 23 y 24)', async () => {
    respond(Object.fromEntries(NAMES.map(name => [name, () => HttpResponse.json({ items: [] })])))
    renderApp(PANEL, 'AUDITOR')

    await waitFor(() => expect(screen.getAllByText('Cargando…')).not.toHaveLength(0))
    await waitFor(() => expect(screen.getAllByText('No hay datos en este periodo.')).toHaveLength(4))
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('un indicador que falla no tumba los demás, y "Reintentar" repite solo ese (criterios 25 y 27)', async () => {
    let failed = false
    const requests = respond({ 'state-durations': () => {
      if (failed) return undefined
      failed = true
      return failure(500, 'INTERNAL_ERROR')()
    } })
    renderApp(PANEL, 'AUDITOR')

    await waitFor(() => expect(screen.getAllByRole('table')).toHaveLength(3))
    expect(await within(card('Tiempo en cada estado')).findByRole('alert')).toHaveTextContent('Ha fallado algo en el servidor.')

    await userEvent.click(button('Reintentar'))

    await waitFor(() => expect(screen.getAllByRole('table')).toHaveLength(4))
    expect(NAMES.map(name => requests[name].length)).toEqual([1, 2, 1, 1])
  })

  it('una fecha que no se puede leer no habla del UUID', async () => {
    respond(Object.fromEntries(NAMES.map(name => [name, failure(400, 'MALFORMED_REQUEST')])))
    renderApp(`${PANEL}&from=ayer`, 'AUDITOR')

    await waitFor(() => expect(screen.getAllByRole('alert')).toHaveLength(4))
    for (const alert of screen.getAllByRole('alert')) {
      expect(alert).toHaveTextContent('No se ha podido leer la búsqueda. Revisa las fechas.')
    }
  })
})

describe('Partes del panel (criterio 15)', () => {
  const parts = () => within(screen.getByRole('navigation', { name: 'Partes del panel' }))

  it('solo pide la parte abierta, la marca y no arrastra los filtros de la otra', async () => {
    const requests = respond()
    let events = 0
    server.use(http.get('*/audit/api/v1/audit-events', () => {
      events++
      return HttpResponse.json({ items: [] })
    }))
    const router = renderApp('/audit-panel?type=INCIDENT_STARTED', 'AUDITOR')
    const user = userEvent.setup()
    await screen.findByText('No hay eventos con estos filtros.')

    expect(parts().getByRole('link', { name: 'Historia' })).toHaveAttribute('aria-current', 'page')
    expect(parts().getByRole('link', { name: 'Indicadores' })).not.toHaveAttribute('aria-current')
    expect(NAMES.flatMap(name => requests[name])).toEqual([])

    await user.click(parts().getByRole('link', { name: 'Indicadores' }))

    await waitFor(() => expect(screen.getAllByRole('table')).toHaveLength(4))
    expect(router.state.location.search).toBe('?view=indicators')
    expect(parts().getByRole('link', { name: 'Indicadores' })).toHaveAttribute('aria-current', 'page')
    expect(events).toBe(1)

    await user.click(parts().getByRole('link', { name: 'Historia' }))

    await screen.findByText('No hay eventos con estos filtros.')
    expect(router.state.location.search).toBe('')
    expect(NAMES.map(name => requests[name].length)).toEqual([1, 1, 1, 1])
  })
})
