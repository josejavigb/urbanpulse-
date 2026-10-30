import { cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, expect, it, vi } from 'vitest'
import type { ReactNode } from 'react'
import { ContextMap } from './ContextMap'
import { MALAGA_CENTER } from './map-settings'
import { previewSnapshot } from './preview-fixture'
const { setView } = vi.hoisted(() => ({ setView: vi.fn() }))
vi.mock('react-leaflet', () => ({
  MapContainer: ({ center, zoom, children }: { center: number[]; zoom: number; children: ReactNode }) => <div data-testid="map" data-center={center.join(',')} data-zoom={zoom}>{children}</div>,
  TileLayer: () => <div>OpenStreetMap</div>,
  CircleMarker: ({ children }: { children: ReactNode }) => <div data-testid="marker">{children}</div>,
  Popup: ({ children }: { children: ReactNode }) => <div>{children}</div>,
  useMap: () => ({ setView }),
}))
afterEach(() => { cleanup(); setView.mockClear() })
it('parte de Málaga sin inventar marcadores', () => {
  render(<ContextMap snapshot={null} />)
  expect(screen.getByTestId('map')).toHaveAttribute('data-center', '36.7213,-4.4214')
  expect(screen.getByTestId('map')).toHaveAttribute('data-zoom', '13')
  expect(screen.queryAllByTestId('marker')).toHaveLength(0)
})
it('dibuja la fotografía y permite volver a Málaga', async () => {
  render(<ContextMap snapshot={previewSnapshot} />)
  expect(screen.getAllByTestId('marker')).toHaveLength(1 + previewSnapshot.nearbyAssets.length)
  await userEvent.click(screen.getByRole('button', { name: 'Ver Málaga' }))
  expect(setView).toHaveBeenCalledWith(MALAGA_CENTER, 13)
})
