import { act, cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import type { ReactNode } from 'react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { LocationPicker } from './LocationPicker'
import { EMPTY_LOCATION } from './newIncidentApi'
import type { LocationValue } from './newIncidentApi'

const leaflet = vi.hoisted(() => ({
  mapHandlers: {} as Record<string, (e: unknown) => void>,
  tileHandlers: {} as Record<string, () => void>,
  setView: vi.fn(),
}))
vi.mock('react-leaflet', () => ({
  MapContainer: ({ children }: { children: ReactNode }) => <div data-testid="map">{children}</div>,
  TileLayer: ({ eventHandlers }: { eventHandlers?: Record<string, () => void> }) => { leaflet.tileHandlers = eventHandlers ?? {}; return null },
  CircleMarker: ({ center }: { center: number[] }) => <div data-testid="marker" data-center={center.join(',')} />,
  useMapEvents: (handlers: Record<string, (e: unknown) => void>) => { leaflet.mapHandlers = handlers; return null },
  useMap: () => ({ setView: leaflet.setView }),
}))

// Envoltorio con estado que guarda cada valor emitido
const emitted: LocationValue[] = []
function Harness() {
  const [value, setValue] = useState<LocationValue>(EMPTY_LOCATION)
  return <LocationPicker value={value} onChange={next => { emitted.push(next); setValue(next) }} />
}
const last = () => emitted[emitted.length - 1]
const clickMap = (lat: number, lng: number) => act(() => leaflet.mapHandlers.click({ latlng: { lat, lng } }))
const latitude = () => screen.getByLabelText('Latitud') as HTMLInputElement
const longitude = () => screen.getByLabelText('Longitud') as HTMLInputElement
const gpsButton = () => screen.getByRole('button', { name: 'Usar mi ubicación (GPS)' })

function setGeolocation(secure: boolean, geolocation: unknown) {
  Object.defineProperty(window, 'isSecureContext', { value: secure, configurable: true })
  Object.defineProperty(navigator, 'geolocation', { value: geolocation, configurable: true })
}
const granted = () => ({ getCurrentPosition: vi.fn((ok: (p: unknown) => void) => ok({ coords: { latitude: 36.7201, longitude: -4.4203, accuracy: 12.4 } })) })
const failing = (code: number) => ({ getCurrentPosition: vi.fn((_ok: unknown, fail: (e: unknown) => void) => fail({ code })) })

beforeEach(() => { emitted.length = 0; leaflet.setView.mockClear() })
afterEach(() => {
  cleanup()
  Reflect.deleteProperty(window, 'isSecureContext')
  Reflect.deleteProperty(navigator, 'geolocation')
})

describe('LocationPicker', () => {
  it('criterio 3: un clic en el mapa marca el punto con origen Mapa y sin precisión', () => {
    render(<Harness />)
    expect(screen.queryByTestId('marker')).not.toBeInTheDocument()

    clickMap(36.72, -4.42)

    expect(screen.getByTestId('marker')).toHaveAttribute('data-center', '36.72,-4.42')
    expect(latitude()).toHaveValue('36.720000')
    expect(longitude()).toHaveValue('-4.420000')
    expect(screen.getByText(/Origen:/)).toHaveTextContent('Origen: Mapa.')
    expect(last().source).toBe('MAP')
    expect(last()).not.toHaveProperty('accuracyMeters')
    expect(leaflet.setView).not.toHaveBeenCalled()
  })

  it('criterio 4: el GPS rellena las coordenadas, muestra la precisión y centra el mapa', async () => {
    const geolocation = granted()
    setGeolocation(true, geolocation)
    render(<Harness />)

    await userEvent.click(gpsButton())

    expect(geolocation.getCurrentPosition).toHaveBeenCalledWith(expect.any(Function), expect.any(Function), { enableHighAccuracy: true, timeout: 10000 })
    expect(latitude()).toHaveValue('36.720100')
    expect(longitude()).toHaveValue('-4.420300')
    expect(screen.getByText(/Origen:/)).toHaveTextContent('Origen: GPS (± 12 m).')
    expect(leaflet.setView).toHaveBeenCalledWith([36.7201, -4.4203], 16, { animate: false })
    expect(screen.getByTestId('marker')).toHaveAttribute('data-center', '36.7201,-4.4203')
    expect(last()).toMatchObject({ source: 'GPS', accuracyMeters: 12.4 })
  })

  // #325: setView animado seguía en marcha si se enviaba la incidencia y el mapa se desmontaba, y Leaflet lanzaba
  // "Cannot read properties of undefined (reading '_leaflet_pos')". El mapa salta al punto sin animación.
  it('regression: el mapa se centra en el punto del GPS sin animación, para que salir de la pantalla no deje una animación en marcha (#325)', async () => {
    setGeolocation(true, granted())
    render(<Harness />)

    await userEvent.click(gpsButton())

    expect(leaflet.setView).toHaveBeenCalledWith([36.7201, -4.4203], 16, { animate: false })
  })

  it('criterio 4: tras el GPS, un clic en el mapa pasa a Mapa y descarta la precisión', async () => {
    setGeolocation(true, granted())
    render(<Harness />)
    await userEvent.click(gpsButton())

    clickMap(36.73, -4.43)

    expect(last().source).toBe('MAP')
    expect(last()).not.toHaveProperty('accuracyMeters')
    expect(screen.getByText(/Origen:/)).toHaveTextContent('Origen: Mapa.')
  })

  it('criterio 4: tras el GPS, escribir una coordenada pasa a Coordenadas y descarta la precisión', async () => {
    setGeolocation(true, granted())
    render(<Harness />)
    await userEvent.click(gpsButton())

    await userEvent.type(latitude(), '5')

    expect(last().source).toBe('MANUAL')
    expect(last().accuracyMeters).toBeUndefined()
    expect(screen.getByText(/Origen:/)).toHaveTextContent('Origen: Coordenadas.')
  })

  it.each([
    ['permiso denegado', true, failing(1), 'Has denegado el permiso de ubicación.'],
    ['tiempo agotado', true, failing(3), 'El GPS ha tardado demasiado.'],
    ['posición no disponible', true, failing(2), 'No se ha podido obtener tu ubicación.'],
    ['navegador sin geolocalización', true, undefined, 'Este navegador no ofrece ubicación.'],
    ['contexto no seguro', false, granted(), 'El GPS solo funciona con HTTPS.'],
  ])('criterio 5: %s avisa y deja marcar el punto en el mapa o escribirlo', async (_name, secure, geolocation, warning) => {
    setGeolocation(secure, geolocation)
    render(<Harness />)

    await userEvent.click(gpsButton())

    expect(screen.getByRole('status')).toHaveTextContent(`${warning} Toca el mapa o escribe las coordenadas.`)
    expect(emitted).toHaveLength(0)

    clickMap(36.72, -4.42)
    expect(last().source).toBe('MAP')
    await userEvent.type(latitude(), '1')
    expect(last().source).toBe('MANUAL')
  })

  it('criterio 5: el aviso del GPS desaparece al volver a pulsar si ahora funciona', async () => {
    setGeolocation(true, failing(1))
    render(<Harness />)
    await userEvent.click(gpsButton())
    expect(screen.getByRole('status')).toBeInTheDocument()

    setGeolocation(true, granted())
    await userEvent.click(gpsButton())

    expect(screen.queryByRole('status')).not.toBeInTheDocument()
    expect(last().source).toBe('GPS')
  })

  it('criterio 6: escribir las coordenadas con coma marca el punto y centra el mapa', async () => {
    render(<Harness />)

    await userEvent.type(latitude(), '36,72')
    await userEvent.type(longitude(), '-4,42')

    expect(last()).toMatchObject({ latitude: '36,72', longitude: '-4,42', source: 'MANUAL' })
    expect(last().accuracyMeters).toBeUndefined()
    expect(screen.getByTestId('marker')).toHaveAttribute('data-center', '36.72,-4.42')
    expect(leaflet.setView).toHaveBeenLastCalledWith([36.72, -4.42], 16, { animate: false })
    expect(screen.getByText(/Origen:/)).toHaveTextContent('Origen: Coordenadas.')
  })

  it('criterio 6: una coordenada inválida no dibuja el marcador', async () => {
    render(<Harness />)

    await userEvent.type(latitude(), '91')
    await userEvent.type(longitude(), '-4,42')

    expect(screen.queryByTestId('marker')).not.toBeInTheDocument()
    expect(leaflet.setView).not.toHaveBeenCalled()
  })

  it('criterio 11: si fallan las teselas se avisa y las coordenadas siguen disponibles', async () => {
    render(<Harness />)
    expect(screen.queryByRole('status')).not.toBeInTheDocument()

    act(() => leaflet.tileHandlers.tileerror())

    expect(screen.getByRole('status')).toHaveTextContent('No se puede cargar el mapa. Escribe las coordenadas.')
    expect(latitude()).toBeEnabled()
    await userEvent.type(latitude(), '36,7')
    expect(last().source).toBe('MANUAL')
  })

  it('los errores de ubicación marcan los campos de coordenadas', () => {
    render(<LocationPicker value={EMPTY_LOCATION} onChange={() => {}} error="Falta el punto" longitudeError="Longitud mal" />)

    expect(latitude()).toHaveAccessibleDescription('Falta el punto')
    expect(longitude()).toHaveAccessibleDescription('Longitud mal')
    expect(latitude()).toHaveAttribute('aria-invalid', 'true')
  })
})
