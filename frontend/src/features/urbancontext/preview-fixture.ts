import type { ContextViewModel } from './model'
// Solo para previsualización y tests: no es un registro ni una capa municipal real.
export const previewSnapshot: ContextViewModel = {
  incidentId: 42, location: { latitude: 36.7196, longitude: -4.4214 },
  reportedAt: '2026-10-27T09:00:00Z', enrichedAt: '2026-10-27T09:00:01Z', quality: 'DEGRADED',
  neighborhoods: [{ externalId: 'preview-neighborhood', name: 'Barrio de muestra', source: 'NEIGHBORHOODS' }],
  districts: [{ externalId: 'preview-district', name: 'Distrito de muestra', source: 'DISTRICTS' }],
  nearbyAssets: [
    { externalId: 'preview-a', name: 'Parada de muestra A', source: 'BUS_STOPS', location: { latitude: 36.7198, longitude: -4.4213 }, distanceMeters: 24.0 },
    { externalId: 'preview-b', name: 'Parada de muestra B', source: 'BUS_STOPS', location: { latitude: 36.7192, longitude: -4.421 }, distanceMeters: 57.0 },
  ],
  sources: [
    { source: 'NEIGHBORHOODS', sourceUrl: 'https://datosabiertos.malaga.eu/dataset/sistema-de-informacion-cartografica-barrio', observedAt: null, ingestedAt: '2026-10-26T08:00:00Z', expiresAt: '2026-10-28T08:00:00Z', quality: 'AVAILABLE', code: null },
    { source: 'DISTRICTS', sourceUrl: 'https://datosabiertos.malaga.eu/dataset/sistema-de-informacion-cartografica-distrito-municipal', observedAt: null, ingestedAt: '2026-10-26T08:00:00Z', expiresAt: '2026-10-28T08:00:00Z', quality: 'AVAILABLE', code: null },
    { source: 'BUS_STOPS', sourceUrl: 'https://datosabiertos.malaga.eu/dataset/lineas-y-paradas-autobuses-emt', observedAt: null, ingestedAt: '2026-10-24T08:00:00Z', expiresAt: '2026-10-26T08:00:00Z', quality: 'DEGRADED', code: 'SOURCE_EXPIRED' },
  ], selectedAsset: null, radiusMeters: 100,
}
