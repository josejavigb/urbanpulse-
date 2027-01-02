import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import type { ReactNode } from 'react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import type { MapPoint } from './mapApi'

// Leaflet simulado: la zona visible la fija cada test y "moveend" se lanza a mano
const leaflet = vi.hoisted(() => {
  const state = {
    bounds: { south: 36.70, north: 36.74, west: -4.44, east: -4.40 },
    center: { lat: 36.72, lng: -4.42 },
    zoom: 14,
    moveHandlers: {} as Record<string, () => void>,
    tileHandlers: {} as Record<string, () => void>,
    panTo: vi.fn(),
    map: undefined as unknown,
  }
  state.map = {
    getBounds: () => ({
      getSouth: () => state.bounds.south,
      getNorth: () => state.bounds.north,
      getWest: () => state.bounds.west,
      getEast: () => state.bounds.east,
    }),
    getCenter: () => state.center,
    getZoom: () => state.zoom,
    panTo: state.panTo,
  }
  return state
})

vi.mock('react-leaflet', () => {
  const LayersControl = Object.assign(
    ({ children }: { children: ReactNode }) => <div>{children}</div>,
    { BaseLayer: ({ name, children }: { name: string; children: ReactNode }) => <div data-layer={name}>{children}</div> },
  )
  return {
    MapContainer: ({ center, zoom, children }: { center: number[]; zoom: number; children: ReactNode }) =>
      <div data-testid="map" data-center={center.join(',')} data-zoom={zoom}>{children}</div>,
    LayersControl,
    TileLayer: ({ eventHandlers }: { eventHandlers?: Record<string, () => void> }) => {
      leaflet.tileHandlers = eventHandlers ?? {}
      return null
    },
    CircleMarker: ({ pathOptions, eventHandlers }: {
      pathOptions: { className: string }
      eventHandlers: { click: () => void }
    }) => <button type="button" data-testid="point" data-class={pathOptions.className} onClick={eventHandlers.click} />,
    useMap: () => leaflet.map,
    useMapEvents: (handlers: Record<string, () => void>) => {
      leaflet.moveHandlers = handlers
      return null
    },
  }
})

startApiServer()

const POINT: MapPoint = {
  id: 42,
  title: 'Farola apagada en Larios',
  status: 'ASSIGNED',
  priority: 'URGENT',
  categoryId: 2,
  latitude: 36.7201,
  longitude: -4.4203,
  normalizedAddress: 'Calle Marqués de Larios, 1',
  createdAt: '2026-11-01T10:00:00Z',
  reportCount: 1,
}

const OTHER: MapPoint = {
  ...POINT, id: 43, title: 'Bache en Alameda', status: 'VALIDATED', priority: null, normalizedAddress: null,
}

function mapRespond(reply: (params: URLSearchParams) => Response | Promise<Response>) {
  const requests: URLSearchParams[] = []
  server.use(http.get('*/api/v1/search/map-incidents', ({ request }) => {
    const params = new URL(request.url).searchParams
    requests.push(params)
    return reply(params)
  }))
  return requests
}

const respondWith = (items: MapPoint[], truncated = false) => mapRespond(() => HttpResponse.json({ items, truncated }))
const problem = (status: number, code: string) => HttpResponse.json({ status, code, requestId: 'req-test' }, { status })

beforeEach(() => {
  leaflet.bounds = { south: 36.70, north: 36.74, west: -4.44, east: -4.40 }
  leaflet.center = { lat: 36.72, lng: -4.42 }
  leaflet.zoom = 14
  leaflet.panTo.mockClear()
})

describe('MapPage (spec frontend/018)', () => {
  it('consulta la zona visible con los filtros de la URL (criterios 1 y 2)', async () => {
    server.use(http.get('*/api/v1/categories', () => HttpResponse.json([
      { id: 2, name: 'Alumbrado público', active: true, departmentId: 4 },
    ])))
    const requests = respondWith([POINT, OTHER])
    renderApp('/map?statuses=VALIDATED&statuses=ASSIGNED&categoryId=2&priority=URGENT'
      + '&createdFrom=2026-11-01&createdTo=2026-11-30&statuses=NOPE', 'OPERATOR')

    await waitFor(() => expect(screen.getAllByTestId('point')).toHaveLength(2))
    const params = requests[0]
    expect(params.get('minLatitude')).toBe('36.700000')
    expect(params.get('maxLatitude')).toBe('36.740000')
    expect(params.get('minLongitude')).toBe('-4.440000')
    expect(params.get('maxLongitude')).toBe('-4.400000')
    expect(params.get('limit')).toBe('500')
    expect(params.getAll('statuses')).toEqual(['VALIDATED', 'ASSIGNED'])
    expect(params.get('categoryId')).toBe('2')
    expect(params.get('priority')).toBe('URGENT')
    expect(params.get('createdFrom')).toBe('2026-11-01')
    expect(params.get('createdTo')).toBe('2026-11-30')
    expect(await screen.findByRole('button', { name: 'Quitar filtro Categoría: Alumbrado público' })).toBeInTheDocument()
  })

  it('pinta color por prioridad y forma por estado, y lo explica en la leyenda (criterio 8)', async () => {
    respondWith([POINT, OTHER])
    renderApp('/map', 'OPERATOR')

    const points = await screen.findAllByTestId('point')
    expect(points[0].dataset.class).toContain('up-map__point--urgent')
    expect(points[0].dataset.class).toContain('up-map__point--working')
    expect(points[1].dataset.class).toContain('up-map__point--none')
    expect(points[1].dataset.class).toContain('up-map__point--open')
    const legend = within(screen.getByRole('list', { name: 'Leyenda' }))
    for (const text of ['Urgente', 'Alta', 'Media', 'Baja', 'Sin prioridad', 'Relleno: pendiente de atender',
      'Anillo: en resolución', 'Pequeño y tenue: terminada']) {
      expect(legend.getByText(text)).toBeInTheDocument()
    }
  })

  it('consulta la zona nueva al moverse y descarta la respuesta atrasada (criterio 3)', async () => {
    let releaseFirst: () => void = () => {}
    const firstGate = new Promise<void>(resolve => { releaseFirst = resolve })
    const requests = mapRespond(async params => {
      if (params.get('minLatitude') === '36.700000') {
        await firstGate
        return HttpResponse.json({ items: [OTHER], truncated: false })
      }
      return HttpResponse.json({ items: [POINT], truncated: false })
    })
    renderApp('/map', 'OPERATOR')
    await waitFor(() => expect(requests).toHaveLength(1))

    leaflet.bounds = { south: 36.71, north: 36.75, west: -4.43, east: -4.39 }
    act(() => leaflet.moveHandlers.moveend())

    await waitFor(() => expect(requests).toHaveLength(2))
    expect(requests[1].get('minLatitude')).toBe('36.710000')
    expect(await screen.findByRole('heading', { name: 'Lista de lo que se ve (1)' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: /Farola apagada en Larios/ })).toBeInTheDocument()
    releaseFirst()
    await new Promise(resolve => setTimeout(resolve, 20))
    expect(screen.queryByRole('button', { name: /Bache en Alameda/ })).not.toBeInTheDocument()
  })

  it('no consulta una zona demasiado grande y pide acercar el mapa (criterio 4)', async () => {
    leaflet.bounds = { south: 36.4, north: 37.0, west: -4.6, east: -4.2 }
    const requests = respondWith([POINT])
    renderApp('/map', 'OPERATOR')

    expect(await screen.findByText('Acerca el mapa para ver las incidencias de la zona.')).toBeInTheDocument()
    expect(requests).toHaveLength(0)
  })

  it('avisa cuando hay más incidencias de las que se muestran (criterio 5)', async () => {
    respondWith([POINT, OTHER], true)
    renderApp('/map', 'OPERATOR')

    expect(await screen.findByText('Se muestran 2 incidencias y hay más: acerca el mapa o filtra.')).toBeInTheDocument()
  })

  it('selecciona un punto, muestra su resumen y guarda la selección en la URL (criterio 6)', async () => {
    respondWith([POINT, OTHER])
    const router = renderApp('/map', 'OPERATOR')

    await userEvent.click((await screen.findAllByTestId('point'))[0])

    const card = within(await screen.findByRole('region', { name: 'Incidencia seleccionada' }))
    expect(card.getByRole('heading', { name: 'Farola apagada en Larios' })).toBeInTheDocument()
    expect(card.getByText('Asignada')).toBeInTheDocument()
    expect(card.getByText('Urgente')).toBeInTheDocument()
    expect(card.getByText('Calle Marqués de Larios, 1')).toBeInTheDocument()
    expect(card.getByRole('link', { name: 'Ver detalle' })).toHaveAttribute('href', '/incidents/42')
    expect(new URLSearchParams(router.state.location.search).get('selected')).toBe('42')
    expect((await screen.findAllByTestId('point'))[0].dataset.class).toContain('up-map__point--selected')
    expect(screen.getByRole('button', { name: /Farola apagada en Larios/ })).toHaveAttribute('aria-pressed', 'true')
  })

  it('elegir en la lista selecciona y centra el mapa en el punto (criterio 6)', async () => {
    respondWith([POINT, OTHER])
    renderApp('/map', 'OPERATOR')

    await screen.findByRole('heading', { name: 'Lista de lo que se ve (2)' })
    await userEvent.click(screen.getByRole('button', { name: /Bache en Alameda/ }))

    expect(await screen.findByRole('heading', { level: 2, name: 'Bache en Alameda' })).toBeInTheDocument()
    expect(screen.getByRole('region', { name: 'Incidencia seleccionada' })).toHaveTextContent('Sin prioridad')
    expect(leaflet.panTo).toHaveBeenCalledWith([OTHER.latitude, OTHER.longitude])
  })

  it('recupera la zona y la selección de la URL al volver del detalle (criterio 7)', async () => {
    respondWith([POINT])
    renderApp('/map?priority=URGENT&lat=36.73000&lng=-4.41000&zoom=16&selected=42', 'OPERATOR')

    expect(await screen.findByTestId('map')).toHaveAttribute('data-center', '36.73,-4.41')
    expect(screen.getByTestId('map')).toHaveAttribute('data-zoom', '16')
    expect(await screen.findByRole('heading', { level: 2, name: 'Farola apagada en Larios' })).toBeInTheDocument()
  })

  it('conserva filtros, zona y selección al abrir el detalle y volver atrás (criterio 7)', async () => {
    respondWith([POINT])
    server.use(http.get('*/api/v1/incidents/42', () => problem(404, 'INCIDENT_NOT_FOUND')))
    const router = renderApp('/map?priority=URGENT', 'OPERATOR')
    await userEvent.click((await screen.findAllByTestId('point'))[0])
    await screen.findByRole('heading', { level: 2, name: 'Farola apagada en Larios' })
    const before = router.state.location.search

    await userEvent.click(screen.getByRole('link', { name: 'Ver detalle' }))
    expect(router.state.location.pathname).toBe('/incidents/42')
    await act(() => router.navigate(-1))

    expect(router.state.location.pathname).toBe('/map')
    expect(router.state.location.search).toBe(before)
    expect(new URLSearchParams(before).get('priority')).toBe('URGENT')
    expect(await screen.findByRole('heading', { level: 2, name: 'Farola apagada en Larios' })).toBeInTheDocument()
  })

  it('no envía distrito ni departamento y avisa de que solo filtran la lista (criterio 9)', async () => {
    server.use(
      http.get('*/api/v1/search/districts', () => HttpResponse.json([{ externalId: 'district-7', name: 'Centro' }])),
      http.get('*/api/v1/departments', () => HttpResponse.json([{ id: 4, name: 'Alumbrado', active: true }])),
    )
    const requests = respondWith([POINT])
    renderApp('/map?districtId=district-7&departmentId=4', 'OPERATOR')

    await waitFor(() => expect(requests).toHaveLength(1))
    expect(requests[0].has('districtId')).toBe(false)
    expect(requests[0].has('departmentId')).toBe(false)
    expect(screen.getByText('Distrito y departamento solo filtran la lista.')).toBeInTheDocument()
    expect(await screen.findByRole('button', { name: 'Quitar filtro Distrito: Centro' })).toBeInTheDocument()
    expect(await screen.findByRole('button', { name: 'Quitar filtro Departamento: Alumbrado' })).toBeInTheDocument()
  })

  it('muestra el error con Reintentar y vuelve a consultar (criterio 10)', async () => {
    let attempts = 0
    mapRespond(() => {
      attempts += 1
      return attempts === 1 ? problem(422, 'VALIDATION_ERROR') : HttpResponse.json({ items: [POINT], truncated: false })
    })
    renderApp('/map', 'OPERATOR')

    expect(await screen.findByRole('alert')).toHaveTextContent('No se ha podido consultar esta zona.')
    await userEvent.click(screen.getByRole('button', { name: 'Reintentar' }))

    await waitFor(() => expect(screen.getAllByTestId('point')).toHaveLength(1))
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('avisa si no carga el mapa base y la lista sigue disponible (criterio 10)', async () => {
    respondWith([POINT])
    renderApp('/map', 'OPERATOR')
    await screen.findAllByTestId('point')

    act(() => leaflet.tileHandlers.tileerror())

    expect(await screen.findByText('No se puede cargar el mapa base.')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Lista de lo que se ve (1)' })).toBeInTheDocument()
  })

  it('dice que no hay incidencias en la zona (criterio 11)', async () => {
    respondWith([])
    renderApp('/map', 'OPERATOR')

    expect(await screen.findByText('No hay incidencias en esta zona con estos filtros.')).toBeInTheDocument()
  })

  it('Ver en la lista conserva los filtros (criterio 12)', async () => {
    respondWith([])
    renderApp('/map?statuses=VALIDATED&priority=HIGH', 'OPERATOR')

    expect(await screen.findByRole('link', { name: 'Ver en la lista' }))
      .toHaveAttribute('href', '/inbox?statuses=VALIDATED&priority=HIGH')
  })

  it('quita un filtro activo y mantiene los demás (criterio 13)', async () => {
    const requests = respondWith([])
    const router = renderApp('/map?statuses=VALIDATED&priority=HIGH', 'OPERATOR')
    await waitFor(() => expect(requests).toHaveLength(1))

    await userEvent.click(screen.getByRole('button', { name: 'Quitar filtro Prioridad: Alta' }))

    await waitFor(() => expect(requests).toHaveLength(2))
    expect(requests[1].has('priority')).toBe(false)
    expect(requests[1].getAll('statuses')).toEqual(['VALIDATED'])
    const params = new URLSearchParams(router.state.location.search)
    expect(params.has('priority')).toBe(false)
    expect(params.getAll('statuses')).toEqual(['VALIDATED'])
  })
})

describe('Número de reportes en el mapa (spec frontend/023)', () => {
  it('criterio 26: la lista y la tarjeta leen cuántos tiene, también si es uno', async () => {
    respondWith([POINT, { ...OTHER, reportCount: 2 }])
    renderApp('/map', 'TECHNICIAN')

    const list = within(await screen.findByRole('list', { name: 'Incidencias del mapa' }))
    expect(list.getByRole('button', { name: /Farola apagada en Larios/ })).toHaveTextContent(/Asignada · Urgente · 1 reporte$/)
    const other = list.getByRole('button', { name: /Bache en Alameda/ })
    expect(other).toHaveTextContent(/Validada · Sin prioridad · 2 reportes$/)

    await userEvent.click(other)

    expect(await screen.findByText(/^Creada .+ · 2 reportes$/)).toBeInTheDocument()
  })
})
