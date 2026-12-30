// Modelo de presentación propio de P5. No sustituye tipos HTTP generados de OpenAPI.
export type Quality = 'AVAILABLE' | 'DEGRADED' | 'UNAVAILABLE'
export type Source = 'NEIGHBORHOODS' | 'DISTRICTS' | 'BUS_STOPS'
export interface Point { latitude: number; longitude: number }
export interface Candidate {
  externalId: string; name: string; source: Source; location: Point; distanceMeters: number
}
export interface Selection { externalId: string; source: Source }
export interface Observation {
  source: Source; sourceUrl: string; observedAt: string | null; ingestedAt: string | null
  expiresAt: string | null; quality: Quality; code: string | null
}
export interface ContextViewModel {
  weather?: {
    stationId?: string; stationName?: string; observedAt?: string; precipitationStartAt?: string | null
    ingestedAt?: string; temperatureCelsius?: number | null; relativeHumidityPercent?: number | null
    precipitationMm?: number | null; distanceMeters?: number; attribution?: string
  } | null
  weatherCode?: string | null
  incidentId: number; location: Point; reportedAt: string; enrichedAt: string; quality: Quality
  neighborhoods: { externalId: string; name: string; source: Source }[]
  districts: { externalId: string; name: string; source: Source }[]
  nearbyAssets: Candidate[]; sources: Observation[]; selectedAsset: Selection | null; radiusMeters: number
}
