import { fireEvent, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import type { ReactNode } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { Role } from '../../../lib/labels'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import { addDays, todayInMadrid } from './panelQuery'

// Leaflet simulado, como en MapPage.test: una zona fija con tamaño y los puntos como botones
vi.mock('react-leaflet', () => {
  const map = {
    getBounds: () => ({ getSouth: () => 36.70, getNorth: () => 36.74, getWest: () => -4.44, getEast: () => -4.40 }),
    getCenter: () => ({ lat: 36.72, lng: -4.42 }),
    getZoom: () => 14,
    panTo: () => undefined,
  }
  const LayersControl = Object.assign(
    ({ children }: { children: ReactNode }) => <div>{children}</div>,
    { BaseLayer: ({ children }: { children: ReactNode }) => <div>{children}</div> },
  )
  return {
    MapContainer: ({ children }: { children: ReactNode }) => <div data-testid="map">{children}</div>,
    LayersControl,
    TileLayer: () => null,
    CircleMarker: ({ eventHandlers }: { eventHandlers: { click: () => void } }) =>
      <button type="button" data-testid="point" onClick={eventHandlers.click} />,
    useMap: () => map,
    useMapEvents: () => null,
  }
})

startApiServer()

const TODAY = todayInMadrid()
const MONTH_FROM = addDays(TODAY, -29)

const INDICATORS = {
  scope: { createdFrom: MONTH_FROM, createdTo: TODAY, statuses: [], departmentScoped: false },
  dataAsOf: new Date(Date.now() - 3 * 60_000).toISOString(),
  totals: { reports: 5, incidents: 5, open: 2, inResolution: 1, resolved: 1, closed: 1, rejected: 0 },
  byStatus: [
    { status: 'REPORTED', count: 2 }, { status: 'IN_PROGRESS', count: 1 }, { status: 'RESOLVED', count: 1 },
    { status: 'CLOSED', count: 1 },
  ],
  byCategory: [{ categoryId: 2, count: 4 }, { categoryId: null, count: 1 }],
  byPriority: [{ priority: 'HIGH', count: 3 }, { priority: null, count: 2 }],
  byDistrict: [{ districtId: 'district-7', count: 4 }, { districtId: null, count: 2 }],
  resolutionTime: { medianHours: 30, p90Hours: 72, sampleSize: 2 },
  series: [{ weekStart: '2026-12-14', created: 3, resolved: 1 }, { weekStart: '2026-12-21', created: 2, resolved: 1 }],
}

const problem = (status: number, code: string) => HttpResponse.json({ status, code, requestId: 'req-test' }, { status })

function optionsRespond() {
  const departmentRequests: string[] = []
  server.use(
    http.get('*/api/v1/categories', () => HttpResponse.json([{ id: 2, name: 'Alumbrado público', active: true, departmentId: 4 }])),
    http.get('*/api/v1/departments', ({ request }) => {
      departmentRequests.push(request.url)
      return HttpResponse.json([{ id: 4, name: 'Alumbrado', active: true }])
    }),
    http.get('*/api/v1/search/districts', () => HttpResponse.json([{ externalId: 'district-7', name: 'Centro' }])),
  )
  return departmentRequests
}

type Reply = (params: URLSearchParams) => Response | Promise<Response>

function indicatorsRespond(reply: Reply = () => HttpResponse.json(INDICATORS)) {
  const requests: URLSearchParams[] = []
  server.use(http.get('*/api/v1/search/indicators', ({ request }) => {
    const params = new URL(request.url).searchParams
    requests.push(params)
    return reply(params)
  }))
  return requests
}

const POINT = {
  id: 42, title: 'Farola apagada en Larios', status: 'ASSIGNED', priority: 'URGENT', categoryId: 2,
  latitude: 36.7201, longitude: -4.4203, normalizedAddress: 'Calle Marqués de Larios, 1', createdAt: '2026-11-01T10:00:00Z',
}

function mapRespond(reply: () => Response = () => HttpResponse.json({ items: [], truncated: false })) {
  const requests: URLSearchParams[] = []
  server.use(http.get('*/api/v1/search/map-incidents', ({ request }) => {
    requests.push(new URL(request.url).searchParams)
    return reply()
  }))
  return requests
}

beforeEach(() => {
  mapRespond()
})

const group = (title: string) => screen.getByRole('heading', { level: 2, name: title }).closest('section') as HTMLElement
const barTexts = (title: string) => within(group(title)).getAllByRole('listitem').map(item => item.textContent)

describe('PanelPage (spec frontend/021)', () => {
  it.each<Role>(['OPERATOR', 'TECHNICIAN', 'ADMIN'])(
    'el %s abre el panel con el periodo de 1 mes, lo pone en la URL y pide la serie semanal (criterio 1)',
    async role => {
      optionsRespond()
      const requests = indicatorsRespond()
      const router = renderApp('/panel', role)

      expect(await screen.findByRole('heading', { level: 1, name: 'Panel' })).toBeInTheDocument()
      await waitFor(() => expect(requests).toHaveLength(1))
      expect(requests[0].get('createdFrom')).toBe(MONTH_FROM)
      expect(requests[0].get('createdTo')).toBe(TODAY)
      expect(requests[0].get('series')).toBe('WEEK')
      expect(requests[0].has('statuses')).toBe(false)
      expect(screen.getByLabelText('Periodo')).toHaveValue('month')
      await waitFor(() => expect(router.state.location.search).toBe(`?createdFrom=${MONTH_FROM}&createdTo=${TODAY}`))
      expect(await screen.findByText('Datos actualizados hace 3 min')).toBeInTheDocument()
      expect(requests).toHaveLength(1)
    },
  )

  it('muestra los totales, los grupos con nombre, el tiempo de resolución y la serie (criterios 7 a 11)', async () => {
    optionsRespond()
    indicatorsRespond()
    renderApp('/panel', 'OPERATOR')

    const totals = await screen.findByRole('list', { name: 'Totales' })
    expect(within(totals).getAllByRole('listitem').map(item => item.textContent)).toEqual([
      '5Incidencias', '2Abiertas', '1En resolución', '1Resueltas', '1Cerradas', '0Rechazadas',
    ])
    expect(barTexts('Por estado')).toEqual(['Reportada2', 'Cerrada1', 'En curso1', 'Resuelta1'])
    expect(barTexts('Por prioridad')).toEqual(['Alta3', 'Sin prioridad2'])
    expect(await within(group('Por categoría')).findByText('Alumbrado público')).toBeInTheDocument()
    expect(barTexts('Por categoría')).toEqual(['Alumbrado público4', 'Sin categoría1'])
    expect(barTexts('Por distrito')).toEqual(['Centro4', 'Sin distrito2'])
    expect(within(group('Por distrito')).getByText(/cuenta en los dos/)).toBeInTheDocument()
    const resolution = group('Tiempo de resolución')
    expect(within(resolution).getByText('30 h')).toBeInTheDocument()
    expect(within(resolution).getByText('3 días')).toBeInTheDocument()
    expect(within(resolution).getByText('2')).toBeInTheDocument()
    const table = screen.getByRole('table', { name: 'Incidencias creadas y resueltas por semana', hidden: true })
    const rows = within(table).getAllByRole('row', { hidden: true }).map(row => row.textContent)
    expect(rows).toHaveLength(3)
    expect(rows[1]).toMatch(/^14 dic\.?31$/)
    expect(rows[2]).toMatch(/^21 dic\.?21$/)
  })

  it('sin resueltas, sin datos o sin incidencias lo dice en vez de enseñar huecos (criterios 10, 12 y 13)', async () => {
    optionsRespond()
    indicatorsRespond(() => HttpResponse.json({
      ...INDICATORS, dataAsOf: null,
      totals: { reports: 0, incidents: 0, open: 0, inResolution: 0, resolved: 0, closed: 0, rejected: 0 },
      byStatus: [], byCategory: [], byPriority: [], byDistrict: [],
      resolutionTime: { medianHours: null, p90Hours: null, sampleSize: 0 }, series: [],
    }))
    renderApp('/panel', 'OPERATOR')

    expect(await screen.findByText('No hay incidencias con estos filtros en el periodo.')).toBeInTheDocument()
    expect(screen.getByText('Todavía no hay datos de indicadores')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Por estado' })).not.toBeInTheDocument()

    server.use(http.get('*/api/v1/search/indicators', () => HttpResponse.json({
      ...INDICATORS, resolutionTime: { medianHours: null, p90Hours: null, sampleSize: 0 },
    })))
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar' }))
    expect(await screen.findByText('Ninguna incidencia del periodo se ha resuelto todavía.')).toBeInTheDocument()
  })

  it('un periodo rápido cambia las fechas, la URL y la petición (criterio 2)', async () => {
    optionsRespond()
    const requests = indicatorsRespond()
    const router = renderApp('/panel', 'OPERATOR')
    await screen.findByRole('list', { name: 'Totales' })

    await userEvent.selectOptions(screen.getByLabelText('Periodo'), '1 semana')

    await waitFor(() => expect(requests).toHaveLength(2))
    expect(requests[1].get('createdFrom')).toBe(addDays(TODAY, -6))
    expect(requests[1].get('createdTo')).toBe(TODAY)
    expect(router.state.location.search).toBe(`?createdFrom=${addDays(TODAY, -6)}&createdTo=${TODAY}`)
    expect(screen.getByLabelText('Creada desde')).toHaveValue(addDays(TODAY, -6))
  })

  it('unas fechas que no valen se avisan y no se piden (criterio 3)', async () => {
    optionsRespond()
    const requests = indicatorsRespond()
    renderApp('/panel', 'OPERATOR')
    await screen.findByRole('list', { name: 'Totales' })

    fireEvent.change(screen.getByLabelText('Creada desde'), { target: { value: addDays(TODAY, -400) } })
    expect(await screen.findByText('El periodo no puede pasar de 366 días.')).toBeInTheDocument()
    expect(screen.getByLabelText('Creada desde')).toHaveAttribute('aria-invalid', 'true')

    fireEvent.change(screen.getByLabelText('Creada desde'), { target: { value: addDays(TODAY, 1) } })
    expect(await screen.findByText('La fecha de inicio no puede ser posterior a la de fin.')).toBeInTheDocument()
    expect(requests).toHaveLength(1)

    fireEvent.change(screen.getByLabelText('Creada desde'), { target: { value: addDays(TODAY, -10) } })
    await waitFor(() => expect(requests).toHaveLength(2))
    expect(requests[1].get('createdFrom')).toBe(addDays(TODAY, -10))
    expect(screen.getByLabelText('Periodo')).toHaveValue('')
  })

  it('respeta la URL, aplica los filtros y se pueden quitar uno a uno (criterios 4 y 5)', async () => {
    optionsRespond()
    const requests = indicatorsRespond()
    const router = renderApp('/panel?createdFrom=2026-01-01&createdTo=2026-03-31&priority=HIGH&statuses=NOPE', 'OPERATOR')
    await screen.findByRole('list', { name: 'Totales' })

    expect(requests[0].get('createdFrom')).toBe('2026-01-01')
    expect(requests[0].get('priority')).toBe('HIGH')
    expect(requests[0].has('statuses')).toBe(false)

    await userEvent.click(screen.getByRole('checkbox', { name: 'Cerrada' }))
    await waitFor(() => expect(requests).toHaveLength(2))
    expect(requests[1].getAll('statuses')).toEqual(['CLOSED'])

    await userEvent.click(screen.getByRole('button', { name: 'Quitar filtro Prioridad: Alta' }))
    await waitFor(() => expect(requests).toHaveLength(3))
    expect(requests[2].has('priority')).toBe(false)
    expect(router.state.location.search).toBe('?statuses=CLOSED&createdFrom=2026-01-01&createdTo=2026-03-31')
    expect(screen.queryByRole('button', { name: /Quitar filtro Desde/ })).not.toBeInTheDocument()
  })

  it('el técnico solo elige sus departamentos y se le dice que cuentan los suyos (criterio 6)', async () => {
    const departmentRequests = optionsRespond()
    const requests = indicatorsRespond(() => HttpResponse.json({
      ...INDICATORS, scope: { ...INDICATORS.scope, departmentScoped: true },
    }))
    renderApp('/panel', 'TECHNICIAN')

    expect(await screen.findByText('Solo cuentan las incidencias asignadas ahora a tus departamentos.')).toBeInTheDocument()
    const select = screen.getByLabelText('Departamento')
    expect(within(select).getAllByRole('option').map(option => option.textContent))
      .toEqual(['Todos mis departamentos', 'Alumbrado público', 'Vía pública'])
    expect(departmentRequests).toHaveLength(0)

    await userEvent.selectOptions(select, 'Vía pública')
    await waitFor(() => expect(requests).toHaveLength(2))
    expect(requests[1].get('departmentId')).toBe('1')
  })

  it('si fallan los catálogos, enseña los identificadores y sigue funcionando (criterio 8)', async () => {
    server.use(
      http.get('*/api/v1/categories', () => problem(500, 'INTERNAL_ERROR')),
      http.get('*/api/v1/departments', () => HttpResponse.json([])),
      http.get('*/api/v1/search/districts', () => HttpResponse.json([])),
    )
    indicatorsRespond()
    renderApp('/panel', 'OPERATOR')

    expect(await screen.findByRole('button', { name: 'Reintentar filtros' })).toBeInTheDocument()
    await screen.findByRole('list', { name: 'Totales' })
    expect(barTexts('Por categoría')).toEqual(['Categoría 24', 'Sin categoría1'])
    expect(barTexts('Por distrito')).toEqual(['Distrito district-74', 'Sin distrito2'])
  })

  it.each([
    ['VALIDATION_ERROR', 422, 'Revisa el periodo y los filtros.'],
    ['FORBIDDEN', 403, 'No puedes ver esos indicadores.'],
    ['INTERNAL_ERROR', 500, 'Ha fallado algo en el servidor.'],
  ] as const)('un error %s se explica y se puede reintentar (criterio 14)', async (code, status, title) => {
    optionsRespond()
    let fail = true
    const requests = indicatorsRespond(() => fail ? problem(status, code) : HttpResponse.json(INDICATORS))
    renderApp('/panel', 'OPERATOR')

    expect(await screen.findByRole('alert')).toHaveTextContent(title)
    expect(screen.getByLabelText('Periodo')).toBeEnabled()

    fail = false
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar' }))
    expect(await screen.findByRole('list', { name: 'Totales' })).toBeInTheDocument()
    expect(requests).toHaveLength(2)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('una respuesta vieja no pisa a la nueva (criterio 15)', async () => {
    optionsRespond()
    let releaseFirst: () => void = () => {}
    const firstHeld = new Promise<void>(resolve => { releaseFirst = resolve })
    const requests = indicatorsRespond(async params => {
      if (!params.has('priority')) {
        await firstHeld
        return HttpResponse.json({ ...INDICATORS, totals: { ...INDICATORS.totals, incidents: 99 } })
      }
      return HttpResponse.json(INDICATORS)
    })
    renderApp('/panel', 'OPERATOR')
    await waitFor(() => expect(requests).toHaveLength(1))

    await userEvent.selectOptions(screen.getByLabelText('Prioridad'), 'Alta')
    const totals = await screen.findByRole('list', { name: 'Totales' })
    releaseFirst()

    await waitFor(() => expect(requests).toHaveLength(2))
    await new Promise(resolve => setTimeout(resolve, 20))
    expect(within(totals).getAllByRole('listitem')[0]).toHaveTextContent('5Incidencias')
  })

  it('los enlaces al mapa y a la bandeja llevan los filtros y todos los estados si no hay ninguno (criterio 16)', async () => {
    optionsRespond()
    indicatorsRespond()
    renderApp('/panel?createdFrom=2026-01-01&createdTo=2026-03-31&priority=HIGH', 'OPERATOR')

    const all = 'statuses=REPORTED&statuses=VALIDATED&statuses=ASSIGNED&statuses=IN_PROGRESS&statuses=RESOLVED'
      + '&statuses=REOPENED&statuses=CLOSED&statuses=REJECTED'
    const rest = 'createdFrom=2026-01-01&createdTo=2026-03-31&priority=HIGH'
    expect(await screen.findByRole('link', { name: 'Ver en el mapa' })).toHaveAttribute('href', `/map?${all}&${rest}`)
    expect(screen.getByRole('link', { name: 'Ver en la bandeja' })).toHaveAttribute('href', `/inbox?${all}&${rest}`)
  })

  it('el mapa va dentro del panel, con los mismos filtros, y falla por su cuenta (criterios 20 y 21)', async () => {
    optionsRespond()
    indicatorsRespond()
    let fail = true
    const mapRequests = mapRespond(() => fail
      ? problem(500, 'INTERNAL_ERROR')
      : HttpResponse.json({ items: [POINT], truncated: false }))
    renderApp('/panel?createdFrom=2026-01-01&createdTo=2026-03-31&priority=HIGH&statuses=CLOSED', 'OPERATOR')

    const mapPart = await screen.findByRole('tabpanel', { name: 'Mapa y lista' })
    expect(within(mapPart).getByRole('heading', { level: 2, name: 'Mapa' })).toBeInTheDocument()
    await waitFor(() => expect(mapRequests).toHaveLength(1))
    expect(mapRequests[0].get('createdFrom')).toBe('2026-01-01')
    expect(mapRequests[0].get('createdTo')).toBe('2026-03-31')
    expect(mapRequests[0].get('priority')).toBe('HIGH')
    expect(mapRequests[0].getAll('statuses')).toEqual(['CLOSED'])

    // El fallo del mapa no se lleva los indicadores, y se reintenta solo el mapa
    expect(await within(mapPart).findByRole('alert')).toHaveTextContent('Ha fallado algo en el servidor.')
    expect(await screen.findByRole('list', { name: 'Totales' })).toBeInTheDocument()
    fail = false
    await userEvent.click(within(mapPart).getByRole('button', { name: 'Reintentar' }))
    await userEvent.click(await within(mapPart).findByTestId('point'))
    expect(within(mapPart).getByRole('link', { name: 'Ver detalle' })).toHaveAttribute('href', '/incidents/42')
    expect(within(mapPart).getByRole('heading', { name: 'Lista de lo que se ve (1)' })).toBeInTheDocument()
  })

  it('con distrito o departamento, avisa de que el mapa no los aplica (criterio 20)', async () => {
    optionsRespond()
    indicatorsRespond()
    const mapRequests = mapRespond()
    renderApp(`/panel?createdFrom=${MONTH_FROM}&createdTo=${TODAY}&districtId=district-7`, 'OPERATOR')

    const mapPart = await screen.findByRole('tabpanel', { name: 'Mapa y lista' })
    expect(within(mapPart).getByText('El mapa no filtra por distrito ni por departamento.')).toBeInTheDocument()
    await waitFor(() => expect(mapRequests).toHaveLength(1))
    expect(mapRequests[0].has('districtId')).toBe(false)
  })

  it('en el móvil, las pestañas alternan los indicadores y el mapa (criterio 22)', async () => {
    optionsRespond()
    indicatorsRespond()
    renderApp('/panel', 'OPERATOR')
    await screen.findByRole('list', { name: 'Totales' })

    const indicatorsTab = screen.getByRole('tab', { name: 'Indicadores' })
    const mapTab = screen.getByRole('tab', { name: 'Mapa y lista' })
    const indicatorsPart = screen.getByRole('tabpanel', { name: 'Indicadores' })
    const mapPart = screen.getByRole('tabpanel', { name: 'Mapa y lista' })
    expect(indicatorsTab).toHaveAttribute('aria-selected', 'true')
    expect(mapPart).toHaveClass('up-panel__part--hidden')

    await userEvent.click(mapTab)
    expect(mapTab).toHaveAttribute('aria-selected', 'true')
    expect(indicatorsTab).toHaveAttribute('aria-selected', 'false')
    expect(mapPart).not.toHaveClass('up-panel__part--hidden')
    expect(indicatorsPart).toHaveClass('up-panel__part--hidden')

    await userEvent.keyboard('{ArrowRight}')
    expect(indicatorsTab).toHaveAttribute('aria-selected', 'true')
    expect(indicatorsTab).toHaveFocus()
  })
})
