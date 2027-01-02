/// <reference types="node" />
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { File as NodeFile } from 'node:buffer'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { createMemoryRouter, RouterProvider } from 'react-router'
import type { ReactNode } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { renderWithSession } from '../../../test/renderWithSession'
import { server, startApiServer } from '../../../test/server'
import { resetUploadKeys } from '../detail/attachmentUpload'
import { IncidentAttachments } from '../detail/IncidentAttachments'
import { NewIncidentPage } from './NewIncidentPage'
import { FIELD_TEXTS } from './newIncidentApi'

startApiServer()
beforeEach(() => resetUploadKeys())

// El mapa real necesita un navegador: aquí solo se comprueba que la página lo monta
const leaflet = vi.hoisted(() => ({ mapHandlers: {} as Record<string, (e: unknown) => void> }))
vi.mock('react-leaflet', () => ({
  MapContainer: ({ children }: { children: ReactNode }) => <div data-testid="map">{children}</div>,
  TileLayer: () => null,
  CircleMarker: () => null,
  useMapEvents: (handlers: Record<string, (e: unknown) => void>) => { leaflet.mapHandlers = handlers; return null },
  useMap: () => ({ setView: () => undefined }),
}))

const CATEGORIES = [
  { id: 2, name: 'Alumbrado público', active: true, departmentId: 1 },
  { id: 5, name: 'Limpieza viaria', active: true, departmentId: 2 },
]

// GET /categories y contador de POST /incidents (en el paso 1 nunca debe llamarse)
function mockApi(categories: () => Response = () => HttpResponse.json(CATEGORIES)) {
  const counter = { posts: 0 }
  server.use(
    http.get('*/api/v1/categories', () => categories()),
    http.post('*/api/v1/incidents', () => {
      counter.posts += 1
      return HttpResponse.json({}, { status: 201 })
    }),
  )
  return counter
}

async function renderPage() {
  const router = createMemoryRouter(
    [{ path: '/incidents/new', element: <NewIncidentPage /> }, { path: '/incidents/:id', element: <h1>Detalle</h1> }],
    { initialEntries: ['/incidents/new'] },
  )
  renderWithSession(<RouterProvider router={router} />, 'CITIZEN')
  await screen.findByRole('heading', { level: 1, name: 'Nueva incidencia' })
  return router
}

const submitButton = () => screen.getByRole('button', { name: 'Enviar incidencia' })

describe('Nueva incidencia: formulario', () => {
  it('criterio 1: el formulario vacío no llama a la API y marca el título y la ubicación', async () => {
    const counter = mockApi()
    await renderPage()

    await userEvent.click(submitButton())

    const title = screen.getByLabelText('Título')
    expect(title).toHaveAttribute('aria-invalid', 'true')
    expect(title).toHaveAccessibleDescription('Escribe un título (hasta 200 caracteres).')
    expect(screen.getByRole('group', { name: 'Ubicación' }))
      .toHaveAccessibleDescription('Marca la ubicación: toca el mapa, usa el GPS o escribe las coordenadas.')
    expect(screen.getByLabelText('Latitud')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('Longitud')).toHaveAttribute('aria-invalid', 'true')
    expect(counter.posts).toBe(0)
  })

  it('criterio 6: una latitud fuera de rango marca su campo y no llama a la API', async () => {
    const counter = mockApi()
    await renderPage()

    await userEvent.type(screen.getByLabelText('Título'), 'Farola rota')
    await userEvent.type(screen.getByLabelText('Latitud'), '91')
    await userEvent.type(screen.getByLabelText('Longitud'), '-4,42')
    await userEvent.click(submitButton())

    expect(screen.getByLabelText('Latitud')).toHaveAccessibleDescription('Escribe una latitud entre -90 y 90 (con punto o coma).')
    expect(screen.getByLabelText('Longitud')).not.toHaveAttribute('aria-invalid')
    expect(counter.posts).toBe(0)
  })

  it.each([
    ['Latitud', '91', 'Longitud', '-4,42', FIELD_TEXTS.latitude],
    ['Longitud', '-181', 'Latitud', '36,72', FIELD_TEXTS.longitude],
    ['Latitud', 'abc', 'Longitud', '-4,42', FIELD_TEXTS.latitude],
  ])('criterio 6: %s "%s" fuera de rango o no numérica marca su campo y no llama a la API', async (label, value, otherLabel, otherValue, text) => {
    const counter = mockApi()
    await renderPage()

    await userEvent.type(screen.getByLabelText('Título'), 'Farola rota')
    await userEvent.type(screen.getByLabelText(label), value)
    await userEvent.type(screen.getByLabelText(otherLabel), otherValue)
    await userEvent.click(submitButton())

    expect(screen.getByLabelText(label)).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText(label)).toHaveAccessibleDescription(text)
    expect(screen.getByLabelText(otherLabel)).not.toHaveAttribute('aria-invalid')
    expect(counter.posts).toBe(0)
  })

  it('criterio 1: un título de 201 caracteres y una descripción de 5001 marcan su campo y no llaman a la API', async () => {
    const counter = mockApi()
    await renderPage()

    fireEvent.change(screen.getByLabelText('Título'), { target: { value: 'a'.repeat(201) } })
    fireEvent.change(screen.getByLabelText('Descripción'), { target: { value: 'b'.repeat(5001) } })
    await userEvent.click(submitButton())

    expect(screen.getByLabelText('Título')).toHaveAccessibleDescription('Escribe un título (hasta 200 caracteres).')
    expect(screen.getByLabelText('Descripción')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.getByLabelText('Descripción')).toHaveAccessibleDescription('La descripción admite hasta 5000 caracteres.')
    expect(counter.posts).toBe(0)
  })

  it('criterio 1: un título de 200 caracteres es válido', async () => {
    mockApi()
    await renderPage()

    fireEvent.change(screen.getByLabelText('Título'), { target: { value: 'a'.repeat(200) } })
    await userEvent.click(submitButton())

    expect(screen.getByLabelText('Título')).not.toHaveAttribute('aria-invalid')
  })

  it('criterio 2: el desplegable ofrece "Sin categoría" (por defecto) y las categorías activas, en el orden de la API', async () => {
    mockApi()
    await renderPage()

    const select = screen.getByLabelText('Categoría') as HTMLSelectElement
    await screen.findByRole('option', { name: 'Limpieza viaria' })
    expect([...select.options].map(option => option.textContent)).toEqual(['Sin categoría', 'Alumbrado público', 'Limpieza viaria'])
    expect(select.value).toBe('')
    expect(screen.getByRole('option', { name: 'Sin categoría', selected: true })).toBeInTheDocument()
  })

  it('criterio 2: si el catálogo falla, se avisa y el formulario sigue disponible', async () => {
    mockApi(() => HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR' }, { status: 500 }))
    await renderPage()

    expect(await screen.findByRole('status')).toHaveTextContent('No se han podido cargar las categorías. Puedes enviarla sin categoría.')
    expect(screen.getByLabelText('Título')).toBeEnabled()
    expect(screen.getByLabelText('Categoría')).toBeEnabled()
    expect(submitButton()).toBeEnabled()

    // Sin catálogo, el alta se envía sin categoryId
    const bodies: Record<string, unknown>[] = []
    server.use(http.post('*/api/v1/incidents', async ({ request }) => {
      bodies.push(await request.json() as Record<string, unknown>)
      return HttpResponse.json({ id: 77, title: 'Farola apagada', status: 'PENDING' }, { status: 201 })
    }))
    await userEvent.type(screen.getByLabelText('Título'), 'Farola apagada')
    act(() => leaflet.mapHandlers.click({ latlng: { lat: 36.72, lng: -4.42 } }))
    await userEvent.click(submitButton())

    expect(await screen.findByRole('heading', { name: 'Detalle' })).toBeInTheDocument()
    expect(bodies).toHaveLength(1)
    expect(bodies[0]).not.toHaveProperty('categoryId')
  })
})

describe('Nueva incidencia: archivos', () => {
  const user = userEvent.setup({ applyAccept: false })
  const make = (name: string, type: string, size = 10) => {
    const file = new File(['x'], name, { type })
    Object.defineProperty(file, 'size', { value: size })
    return file
  }
  const upload = (...files: File[]) => user.upload(screen.getByLabelText('Añadir foto o vídeo'), files)
  const listed = () => within(screen.getByRole('list', { name: 'Archivos elegidos' }))

  it('criterio 7: se listan por nombre y "Quitar" quita solo el elegido', async () => {
    mockApi()
    await renderPage()

    await upload(make('a.jpg', 'image/jpeg'), make('b.png', 'image/png'), make('c.mp4', 'video/mp4'))
    expect(listed().getAllByRole('listitem').map(item => item.textContent)).toEqual(['a.jpgQuitar', 'b.pngQuitar', 'c.mp4Quitar'])

    await user.click(screen.getByRole('button', { name: 'Quitar b.png' }))

    expect(listed().queryByText('b.png')).not.toBeInTheDocument()
    expect(listed().getByText('a.jpg')).toBeInTheDocument()
    expect(listed().getByText('c.mp4')).toBeInTheDocument()
  })

  it('criterio 7: el sexto archivo se rechaza con su motivo, también al añadir más tarde', async () => {
    mockApi()
    await renderPage()

    await upload(...['a', 'b', 'c', 'd', 'e', 'f'].map(letter => make(`${letter}.jpg`, 'image/jpeg')))
    expect(listed().getAllByRole('listitem')).toHaveLength(5)
    expect(screen.getByRole('alert')).toHaveTextContent('f.jpg: Solo puedes añadir 5 archivos.')

    await upload(make('g.jpg', 'image/jpeg'))
    expect(listed().getAllByRole('listitem')).toHaveLength(5)
    expect(screen.getByRole('alert')).toHaveTextContent('g.jpg: Solo puedes añadir 5 archivos.')
    expect(screen.getByRole('alert')).not.toHaveTextContent('f.jpg')
  })

  it('criterio 7: tipo no admitido, vacío y de más de 20 MB se rechazan con su motivo; 20 MB justos se aceptan', async () => {
    mockApi()
    await renderPage()

    await upload(make('documento.html', 'text/html'), make('vacio.jpg', 'image/jpeg', 0), make('grande.mp4', 'video/mp4', 20 * 1024 * 1024 + 1))
    const alert = screen.getByRole('alert')
    expect(alert).toHaveTextContent('documento.html: No es JPEG, PNG ni MP4.')
    expect(alert).toHaveTextContent('vacio.jpg: Está vacío.')
    expect(alert).toHaveTextContent('grande.mp4: Ocupa más de 20 MB.')
    expect(screen.queryByRole('list', { name: 'Archivos elegidos' })).not.toBeInTheDocument()

    await upload(make('justo.jpg', 'image/jpeg', 20 * 1024 * 1024))
    expect(listed().getByText('justo.jpg')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('criterio 11: el botón de archivos se llama "Añadir foto o vídeo" y explica los formatos y el tamaño', async () => {
    mockApi()
    await renderPage()

    expect(screen.getByLabelText('Añadir foto o vídeo')).toHaveAccessibleDescription('JPG, PNG o MP4 · máximo 20 MB')
  })
})

describe('Nueva incidencia: envío y subidas', () => {
  const user = userEvent.setup({ applyAccept: false })
  const created = { id: 77, title: 'Farola apagada', status: 'PENDING' }
  const file = (name: string, type: string) => new NodeFile(['x'], name, { type }) as unknown as File
  const problem = (status: number, code: string) => HttpResponse.json({ status, code, detail: 'DETALLE INTERNO' }, { status })
  const deferred = () => {
    let release = () => {}
    const promise = new Promise<void>(resolve => { release = resolve })
    return { promise, release }
  }
  const clickMap = (lat: number, lng: number) => act(() => leaflet.mapHandlers.click({ latlng: { lat, lng } }))
  const fillValid = async () => {
    await user.type(screen.getByLabelText('Título'), 'Farola apagada')
    clickMap(36.72, -4.42)
  }
  const pick = (...files: File[]) => user.upload(screen.getByLabelText('Añadir foto o vídeo'), files)
  const A = () => file('a.jpg', 'image/jpeg')
  const B = () => file('b.png', 'image/png')
  const C = () => file('c.mp4', 'video/mp4')

  // POST /incidents guarda los cuerpos; las subidas guardan el nombre del archivo al empezar
  function mockCreate(upload: (name: string) => Response | Promise<Response> = () => HttpResponse.json({ id: 1 }, { status: 201 })) {
    const bodies: Record<string, unknown>[] = []
    const uploads: string[] = []
    const keys: (string | null)[] = []
    server.use(
      http.get('*/api/v1/categories', () => HttpResponse.json(CATEGORIES)),
      http.post('*/api/v1/incidents', async ({ request }) => {
        bodies.push(await request.json() as Record<string, unknown>)
        return HttpResponse.json(created, { status: 201, headers: { Location: '/api/v1/incidents/77' } })
      }),
      http.post('*/api/v1/incidents/77/attachments', async ({ request }) => {
        const name = ((await request.formData()).get('file') as File).name
        uploads.push(name)
        keys.push(request.headers.get('Idempotency-Key'))
        return upload(name)
      }),
    )
    return { bodies, uploads, keys }
  }

  beforeEach(async () => {
    // fetch/MSW usan las streams nativas de Node; la File y la FormData de jsdom no las implementan
    const nativeForm = await new Response('a=b', { headers: { 'Content-Type': 'application/x-www-form-urlencoded' } }).formData()
    vi.stubGlobal('FormData', nativeForm.constructor)
    vi.stubGlobal('File', NodeFile)
  })
  afterEach(() => {
    vi.unstubAllGlobals()
    Reflect.deleteProperty(window, 'isSecureContext')
    Reflect.deleteProperty(navigator, 'geolocation')
  })

  it('criterio 8: dos clics rápidos crean una sola incidencia y las subidas van de una en una y en orden', async () => {
    const gates: Record<string, ReturnType<typeof deferred>> = { 'a.jpg': deferred(), 'b.png': deferred() }
    const { bodies, uploads } = mockCreate(async name => {
      await gates[name]?.promise
      return HttpResponse.json({ id: 1 }, { status: 201 })
    })
    const router = await renderPage()
    await fillValid()
    await pick(A(), B(), C())

    await user.dblClick(submitButton())

    expect(await screen.findByText('Subiendo 1 de 3…')).toBeInTheDocument()
    await waitFor(() => expect(uploads).toEqual(['a.jpg']))
    expect(bodies).toHaveLength(1)
    gates['a.jpg'].release()
    expect(await screen.findByText('Subiendo 2 de 3…')).toBeInTheDocument()
    await waitFor(() => expect(uploads).toEqual(['a.jpg', 'b.png']))
    gates['b.png'].release()
    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/77'))
    expect(uploads).toEqual(['a.jpg', 'b.png', 'c.mp4'])
    expect(bodies).toHaveLength(1)
  })

  it('criterio 3: con el mapa se envía MAP, sin precisión ni categoría, y sin archivos se va directo al detalle', async () => {
    const { bodies, uploads } = mockCreate()
    const router = await renderPage()
    await fillValid()

    await user.click(submitButton())

    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/77'))
    expect(bodies).toEqual([{ title: 'Farola apagada', latitude: 36.72, longitude: -4.42, locationSource: 'MAP' }])
    expect(bodies[0]).not.toHaveProperty('accuracyMeters')
    expect(bodies[0]).not.toHaveProperty('categoryId')
    expect(uploads).toEqual([])
  })

  it('criterio 2: la categoría elegida se envía como número', async () => {
    const { bodies } = mockCreate()
    const router = await renderPage()
    await fillValid()
    await screen.findByRole('option', { name: 'Limpieza viaria' })
    await user.selectOptions(screen.getByLabelText('Categoría'), 'Limpieza viaria')

    await user.click(submitButton())

    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/77'))
    expect(bodies[0]).toMatchObject({ categoryId: 5 })
  })

  it('criterio 4: con el GPS se envía GPS con su precisión', async () => {
    Object.defineProperty(window, 'isSecureContext', { value: true, configurable: true })
    Object.defineProperty(navigator, 'geolocation', {
      value: { getCurrentPosition: (ok: (p: unknown) => void) => ok({ coords: { latitude: 36.7201, longitude: -4.4203, accuracy: 12.4 } }) },
      configurable: true,
    })
    const { bodies } = mockCreate()
    const router = await renderPage()
    await user.type(screen.getByLabelText('Título'), 'Farola apagada')

    await user.click(screen.getByRole('button', { name: 'Usar mi ubicación (GPS)' }))
    await user.click(submitButton())

    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/77'))
    expect(bodies[0]).toMatchObject({ latitude: 36.7201, longitude: -4.4203, locationSource: 'GPS', accuracyMeters: 12.4 })
  })

  it('criterio 6: con coordenadas escritas (con coma) se envía MANUAL, con punto decimal y sin precisión', async () => {
    const { bodies } = mockCreate()
    const router = await renderPage()
    await user.type(screen.getByLabelText('Título'), 'Farola apagada')
    await user.type(screen.getByLabelText('Latitud'), '36,72')
    await user.type(screen.getByLabelText('Longitud'), '-4,42')

    await user.click(submitButton())

    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/77'))
    expect(bodies[0]).toMatchObject({ latitude: 36.72, longitude: -4.42, locationSource: 'MANUAL' })
    expect(bodies[0]).not.toHaveProperty('accuracyMeters')
  })

  it('criterio 9: si fallan subidas, el alta no se repite, se intentan todas y el resumen no muestra el detalle del servidor', async () => {
    const { bodies, uploads } = mockCreate(name => name === 'b.png' ? problem(413, 'PAYLOAD_TOO_LARGE')
      : name === 'c.mp4' ? problem(422, 'ATTACHMENT_TYPE_NOT_ALLOWED') : HttpResponse.json({ id: 1 }, { status: 201 }))
    const router = await renderPage()
    await fillValid()
    await pick(A(), B(), C())

    await user.click(submitButton())

    const summary = await screen.findByRole('alert')
    expect(summary).toHaveTextContent('Incidencia creada.')
    expect(summary).toHaveTextContent('No se han podido subir: b.png (El archivo supera los 20 MB.), c.mp4 (Elige una imagen JPEG, PNG o un vídeo MP4.).')
    expect(screen.queryByText(/DETALLE INTERNO/)).not.toBeInTheDocument()
    expect(bodies).toHaveLength(1)
    expect(uploads).toEqual(['a.jpg', 'b.png', 'c.mp4'])
    expect(screen.getByLabelText('Título')).toBeDisabled()
    expect(router.state.location.pathname).toBe('/incidents/new')

    await user.click(screen.getByRole('button', { name: 'Ver la incidencia' }))

    expect(router.state.location.pathname).toBe('/incidents/77')
  })

  it.each([
    [409, 'INCIDENT_NOT_ACCEPTING_ATTACHMENTS', 'Esta incidencia ya no admite archivos.'],
    [500, 'INTERNAL_ERROR', 'Ha fallado algo en el servidor.'],
    [503, 'ATTACHMENT_STORAGE_UNAVAILABLE', 'El almacén de archivos no está disponible.'],
  ])('criterio 9: una subida con %s indica su motivo en el resumen', async (status, code, reason) => {
    const { bodies } = mockCreate(() => problem(status, code))
    await renderPage()
    await fillValid()
    await pick(A())

    await user.click(submitButton())

    expect(await screen.findByRole('alert')).toHaveTextContent(`Incidencia creada. No se han podido subir: a.jpg (${reason}).`)
    expect(screen.queryByText(/DETALLE INTERNO/)).not.toBeInTheDocument()
    expect(bodies).toHaveLength(1)
  })

  const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/
  const accepted = () => HttpResponse.json({ idempotencyKey: 'clave', status: 'PENDING' }, { status: 202 })

  it('spec 024, criterio 1: cada subida lleva su propio Idempotency-Key UUID v4', async () => {
    const { keys } = mockCreate()
    const router = await renderPage()
    await fillValid()
    await pick(A(), B())

    await user.click(submitButton())

    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/77'))
    expect(keys).toHaveLength(2)
    expect(keys[0]).toMatch(UUID_V4)
    expect(keys[1]).toMatch(UUID_V4)
    expect(keys[1]).not.toBe(keys[0])
  })

  it('spec 024, criterio 10: un 202 se anota como pendiente de confirmar, no como fallo, y no navega solo', async () => {
    const { uploads } = mockCreate(accepted)
    const router = await renderPage()
    await fillValid()
    await pick(A())

    await user.click(submitButton())

    const button = await screen.findByRole('button', { name: 'Ver la incidencia' })
    expect(document.body).toHaveTextContent('Incidencia creada.')
    expect(document.body).toHaveTextContent('a.jpg (pendiente de confirmar)')
    expect(document.body).not.toHaveTextContent('No se han podido subir')
    expect(router.state.location.pathname).toBe('/incidents/new')
    expect(uploads).toEqual(['a.jpg'])

    await user.click(button)

    expect(router.state.location.pathname).toBe('/incidents/77')
  })

  it('spec 024, criterio 10: con un 202 y un fallo, solo el fallido sale como no subido', async () => {
    const { uploads } = mockCreate(name => name === 'b.png' ? accepted()
      : name === 'c.mp4' ? problem(413, 'PAYLOAD_TOO_LARGE') : HttpResponse.json({ id: 1 }, { status: 201 }))
    await renderPage()
    await fillValid()
    await pick(A(), B(), C())

    await user.click(submitButton())

    await screen.findByRole('button', { name: 'Ver la incidencia' })
    expect(document.body).toHaveTextContent('No se han podido subir: c.mp4 (El archivo supera los 20 MB.)')
    expect(document.body).toHaveTextContent('b.png (pendiente de confirmar)')
    expect(document.body).not.toHaveTextContent(/No se han podido subir: b\.png/)
    expect(uploads).toEqual(['a.jpg', 'b.png', 'c.mp4'])
  })

  it('spec 024, criterio 10: la foto que falla en el alta se reintenta en el detalle con la misma clave', async () => {
    let fail = true
    const { keys } = mockCreate(() => fail ? HttpResponse.error() : HttpResponse.json({ id: 1 }, { status: 201 }))
    server.use(http.get('*/api/v1/incidents/77/attachments', () => HttpResponse.json({ items: [] })))
    await renderPage()
    await fillValid()
    await pick(A())
    await user.click(submitButton())
    await screen.findByRole('button', { name: 'Ver la incidencia' })

    cleanup()
    fail = false
    render(<IncidentAttachments incidentId={77} canContribute onChanged={() => undefined} />)
    await pick(A())
    await user.click(screen.getByRole('button', { name: 'Añadir archivo' }))

    expect(await screen.findByText('Archivo añadido.')).toBeInTheDocument()
    expect(keys[0]).toMatch(UUID_V4)
    expect(keys[1]).toBe(keys[0])
  })

  it('un fallo al crear muestra un aviso genérico, conserva el formulario y permite reenviar', async () => {
    let calls = 0
    const bodies: unknown[] = []
    server.use(
      http.get('*/api/v1/categories', () => HttpResponse.json(CATEGORIES)),
      http.post('*/api/v1/incidents', async ({ request }) => {
        bodies.push(await request.json())
        calls += 1
        return calls === 1 ? problem(500, 'INTERNAL_ERROR') : HttpResponse.json(created, { status: 201 })
      }),
    )
    const router = await renderPage()
    await fillValid()

    await user.click(submitButton())

    expect(await screen.findByRole('alert')).toHaveTextContent('Ha fallado algo en el servidor.')
    expect(screen.queryByText(/DETALLE INTERNO/)).not.toBeInTheDocument()
    expect(calls).toBe(1)
    expect(screen.getByLabelText('Título')).toBeEnabled()
    expect(screen.getByLabelText('Título')).toHaveValue('Farola apagada')

    await user.click(submitButton())

    await waitFor(() => expect(router.state.location.pathname).toBe('/incidents/77'))
    expect(calls).toBe(2)
    expect(bodies[1]).toEqual(bodies[0])
  })

  // POST /incidents responde siempre con `reply`; devuelve el contador de categorías y los cuerpos enviados
  function mockFailure(reply: () => Response, categories: () => Response = () => HttpResponse.json(CATEGORIES)) {
    const seen = { categoryGets: 0, bodies: [] as Record<string, unknown>[] }
    server.use(
      http.get('*/api/v1/categories', () => { seen.categoryGets += 1; return categories() }),
      http.post('*/api/v1/incidents', async ({ request }) => {
        seen.bodies.push(await request.json() as Record<string, unknown>)
        return reply()
      }),
    )
    return seen
  }

  it('criterio 10: un 422 con campos conocidos marca Título y Ubicación con textos propios, sin el mensaje del servidor', async () => {
    mockFailure(() => HttpResponse.json({
      status: 422, code: 'VALIDATION_ERROR', errors: [
        { field: 'title', message: 'MENSAJE SERVIDOR TITULO' },
        { field: 'latitude', message: 'MENSAJE SERVIDOR LAT' },
        { field: 'accuracyConsistentWithLocationSource', message: 'MENSAJE SERVIDOR PRECISION' },
      ],
    }, { status: 422 }))
    await renderPage()
    await fillValid()

    await user.click(submitButton())

    await waitFor(() => expect(screen.getByLabelText('Título')).toHaveAttribute('aria-invalid', 'true'))
    expect(screen.getByLabelText('Título')).toHaveAccessibleDescription('Escribe un título (hasta 200 caracteres).')
    const latitude = screen.getByLabelText('Latitud')
    expect(latitude).toHaveAttribute('aria-invalid', 'true')
    expect(latitude).toHaveAccessibleDescription('Revisa la ubicación: vuelve a tocar el mapa, usar el GPS o escribir las coordenadas.')
    expect(screen.getByRole('group', { name: 'Ubicación' })).toHaveAccessibleDescription(/Revisa la ubicación/)
    expect(screen.queryByText(/MENSAJE SERVIDOR/)).not.toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(submitButton()).toBeEnabled()
  })

  it('criterio 10: un 422 con un campo desconocido o null muestra el aviso general y no sus mensajes', async () => {
    mockFailure(() => HttpResponse.json({
      status: 422, code: 'VALIDATION_ERROR', errors: [{ field: 'unknownField', message: 'X' }, { field: null, message: 'Y' }],
    }, { status: 422 }))
    await renderPage()
    await fillValid()

    await user.click(submitButton())

    expect(await screen.findByRole('alert')).toHaveTextContent('Revisa los campos marcados.')
    expect(screen.queryByText('X')).not.toBeInTheDocument()
    expect(screen.queryByText('Y')).not.toBeInTheDocument()
    expect(submitButton()).toBeEnabled()
  })

  it.each([
    ['500 INTERNAL_ERROR', () => problem(500, 'INTERNAL_ERROR'), 'Ha fallado algo en el servidor.'],
    ['fallo de red', () => HttpResponse.error(), 'No hay conexión con el servidor.'],
  ])('criterio 10: %s muestra su texto y el formulario sigue disponible con sus datos', async (_name, reply, text) => {
    mockFailure(reply)
    await renderPage()
    await fillValid()

    await user.click(submitButton())

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(submitButton()).toBeEnabled()
    expect(screen.getByLabelText('Título')).toHaveValue('Farola apagada')
  })

  it('criterio 2: INVALID_CATEGORY marca Categoría, repide las categorías y, si la elegida ya no viene, vuelve a "Sin categoría"', async () => {
    const reply = vi.fn(() => HttpResponse.json({ status: 422, code: 'INVALID_CATEGORY' }, { status: 422 }))
    const seen = mockFailure(reply, () => HttpResponse.json(seen.categoryGets === 1 ? CATEGORIES : [CATEGORIES[0]]))
    await renderPage()
    await fillValid()
    await screen.findByRole('option', { name: 'Limpieza viaria' })
    await user.selectOptions(screen.getByLabelText('Categoría'), 'Limpieza viaria')
    expect(seen.categoryGets).toBe(1)

    await user.click(submitButton())

    await waitFor(() => expect(screen.getByLabelText('Categoría')).toHaveAttribute('aria-invalid', 'true'))
    expect(screen.getByLabelText('Categoría')).toHaveAccessibleDescription('Esa categoría ya no está disponible. Elige otra o envía sin categoría.')
    await waitFor(() => expect(seen.categoryGets).toBe(2))
    await waitFor(() => expect(screen.queryByRole('option', { name: 'Limpieza viaria' })).not.toBeInTheDocument())
    expect(screen.getByLabelText('Categoría')).toHaveValue('')
    expect(screen.getByRole('option', { name: 'Sin categoría', selected: true })).toBeInTheDocument()
    expect(submitButton()).toBeEnabled()

    await user.click(submitButton())

    await waitFor(() => expect(seen.bodies).toHaveLength(2))
    expect(seen.bodies[0]).toMatchObject({ categoryId: 5 })
    expect(seen.bodies[1]).not.toHaveProperty('categoryId')
  })
})

describe('Nueva incidencia: ruta', () => {
  it('muestra la pantalla de alta a un ciudadano', async () => {
    server.use(http.get('*/api/v1/categories', () => HttpResponse.json(CATEGORIES)))
    renderApp('/incidents/new', 'CITIZEN')

    expect(await screen.findByRole('heading', { level: 1, name: 'Nueva incidencia' })).toBeInTheDocument()
    expect(screen.getByRole('textbox', { name: 'Título' })).toBeInTheDocument()
    expect(screen.getByLabelText('Añadir foto o vídeo')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Enviar incidencia' })).toBeInTheDocument()
    expect(screen.queryByText('En construcción')).not.toBeInTheDocument()
  })
})
