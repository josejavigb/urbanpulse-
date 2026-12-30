import { afterEach, describe, expect, it, vi } from 'vitest'
import { cleanup, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { UrbanContextPanel } from './UrbanContextPanel'
import { previewSnapshot } from './preview-fixture'

vi.mock('./ContextMap', () => ({ ContextMap: () => <div aria-label="Mapa del contexto" /> }))
afterEach(cleanup)

describe('vista contextual P5', () => {
  it('muestra la observación histórica sin convertir los opcionales ausentes en cero', () => {
    render(<UrbanContextPanel snapshot={{ ...previewSnapshot, weather: {
      stationId: '6175X', stationName: 'Rincón de la Victoria', observedAt: '2026-12-30T10:00:00Z',
      temperatureCelsius: 18, relativeHumidityPercent: null, precipitationMm: null, distanceMeters: 1200,
      attribution: 'AEMET',
    } }} />)
    expect(screen.getByLabelText('Meteorología observada')).toHaveTextContent('18 °C')
    expect(screen.getByLabelText('Meteorología observada')).toHaveTextContent('Precipitación: No registrada')
    expect(screen.getByLabelText('Meteorología observada')).toHaveTextContent('Observación histórica')
  })
  it('muestra calculando sin presentarlo como un fallo', () => {
    render(<UrbanContextPanel snapshot={null} loading />)
    expect(screen.getByRole('status')).toHaveTextContent('Calculando')
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })
  it('permite actualizar cuando el contexto aún no existe', async () => {
    const retry = vi.fn()
    render(<UrbanContextPanel snapshot={null} onRetry={retry} />)
    await userEvent.click(screen.getByRole('button', { name: 'Actualizar contexto' }))
    expect(retry).toHaveBeenCalledOnce()
  })
  it('presenta procedencia, coordenadas y límites de los datos degradados', () => {
    render(<UrbanContextPanel snapshot={previewSnapshot} />)
    expect(screen.getByLabelText('Calidad global del contexto')).toHaveTextContent('Contexto degradado')
    expect(screen.getByText('36.71960, -4.42140')).toBeInTheDocument()
    expect(screen.getByText('Barrio de muestra')).toBeInTheDocument()
    expect(screen.getByText('Distrito de muestra')).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Esto no impide registrar')
    expect(screen.getAllByText(/Observación municipal: Sin fecha disponible/)).toHaveLength(3)
  })
  it('nunca asocia automáticamente y emite solo la elección explícita', async () => {
    const select = vi.fn()
    render(<UrbanContextPanel snapshot={previewSnapshot} onSelect={select} />)
    expect(select).not.toHaveBeenCalled()
    expect(screen.getByText('24.0 m')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Asociar Parada de muestra B' }))
    expect(select).toHaveBeenCalledExactlyOnceWith({ externalId: 'preview-b', source: 'BUS_STOPS' })
  })
  it('desactiva la asociación si no hay conexión protegida', () => {
    render(<UrbanContextPanel snapshot={previewSnapshot} />)
    expect(screen.getByRole('button', { name: 'Asociar Parada de muestra A' })).toBeDisabled()
  })
  it('presenta la selección confirmada por el contenedor', () => {
    render(<UrbanContextPanel snapshot={{ ...previewSnapshot, selectedAsset: { externalId: 'preview-a', source: 'BUS_STOPS' } }} onSelect={vi.fn()} />)
    expect(screen.getByRole('button', { name: 'Activo asociado' })).toBeDisabled()
  })
  it('informa del fallo de guardado y permite reintentar', async () => {
    const select = vi.fn().mockRejectedValue(new Error('detalle interno que no debe mostrarse'))
    render(<UrbanContextPanel snapshot={previewSnapshot} onSelect={select} />)
    const button = screen.getByRole('button', { name: 'Asociar Parada de muestra A' })
    await userEvent.click(button)
    expect(await screen.findByRole('alert')).toHaveTextContent('No se pudo guardar')
    expect(screen.queryByText('detalle interno que no debe mostrarse')).not.toBeInTheDocument()
    await waitFor(() => expect(button).toBeEnabled())
  })
  it('distingue no disponible y sin candidatos de un fallo HTTP', () => {
    render(<UrbanContextPanel snapshot={{ ...previewSnapshot, quality: 'UNAVAILABLE', nearbyAssets: [], neighborhoods: [], districts: [] }} />)
    expect(screen.getByRole('status')).toHaveTextContent('No hay una copia válida')
    expect(screen.getByText(`No hay activos urbanos a menos de ${previewSnapshot.radiusMeters} m.`)).toBeInTheDocument()
    expect(screen.getByText(/Elementos municipales cercanos, como las paradas de autobús/)).toBeInTheDocument()
    expect(screen.queryByText(/fotografía/)).not.toBeInTheDocument()
    expect(screen.getAllByText('Sin identificar')).toHaveLength(2)
  })
  it.each([
    ['UNAUTHENTICATED', 'Inicia sesión para consultar el contexto'],
    ['FORBIDDEN', 'No tienes permiso para consultar este contexto'],
    ['INTERNAL_ERROR', 'No se pudo consultar el contexto urbano'],
  ])('elige el mensaje por code %s', (code, message) => {
    render(<UrbanContextPanel snapshot={null} errorCode={code} />)
    expect(screen.getByRole('alert')).toHaveTextContent(message)
  })
})
