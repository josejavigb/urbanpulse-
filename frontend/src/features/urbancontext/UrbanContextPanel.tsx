import { useState } from 'react'
import { ContextMap } from './ContextMap'
import type { ContextViewModel, Quality, Selection, Source } from './model'
import './urban-context.css'

const qualityLabels: Record<Quality, string> = {
  AVAILABLE: 'Fuentes disponibles', DEGRADED: 'Contexto degradado', UNAVAILABLE: 'Fuentes no disponibles',
}
const sourceLabels: Record<Source, string> = {
  NEIGHBORHOODS: 'Barrios', DISTRICTS: 'Distritos', BUS_STOPS: 'Paradas EMT',
}
function date(value: string | null) {
  return value ? new Intl.DateTimeFormat('es-ES', { dateStyle: 'medium', timeStyle: 'short', timeZone: 'Europe/Madrid' })
    .format(new Date(value)) : 'Sin fecha disponible'
}
interface Props {
  snapshot: ContextViewModel | null
  loading?: boolean
  errorCode?: string
  onRetry?: () => void
  onSelect?: (selection: Selection) => void | Promise<void>
}
export function UrbanContextPanel({ snapshot, loading = false, errorCode, onRetry, onSelect }: Props) {
  const [saving, setSaving] = useState(false)
  const [saveError, setSaveError] = useState<string>()
  async function select(selection: Selection) {
    if (!onSelect || saving) return
    setSaving(true)
    setSaveError(undefined)
    try { await onSelect(selection) } catch (error) {
      setSaveError(error && typeof error === 'object' && 'code' in error && typeof error.code === 'string' ? error.code : 'SAVE_FAILED')
    } finally { setSaving(false) }
  }
  if (loading) return <section className="uc-panel" role="status">Calculando el contexto urbano…</section>
  if (errorCode) return <section className="uc-panel" role="alert">
    <h2>{errorCode === 'UNAUTHENTICATED' || errorCode === 'INVALID_TOKEN' ? 'Inicia sesión para consultar el contexto'
      : errorCode === 'FORBIDDEN' ? 'No tienes permiso para consultar este contexto'
      : 'No se pudo consultar el contexto urbano'}</h2>
    {onRetry && <button type="button" className="uc-button" onClick={onRetry}>Reintentar</button>}
  </section>
  if (!snapshot) return <section className="uc-panel" role="status">
    El contexto todavía no está disponible. Puede tardar unos instantes tras registrar la incidencia.
    {onRetry && <button type="button" className="uc-button" onClick={onRetry}>Actualizar contexto</button>}
  </section>
  return <article className="uc-panel" aria-label={`Contexto urbano de la incidencia ${snapshot.incidentId}`}>
    <header className="uc-header">
      <div><p className="uc-eyebrow">LOCALIZACIÓN Y ENTORNO</p><h2>Contexto de la incidencia #{snapshot.incidentId}</h2>
        <p className="uc-muted">Fotografía del reporte · {date(snapshot.enrichedAt)} (hora de Málaga)</p></div>
      <span aria-label="Calidad global del contexto" className={`uc-badge uc-${snapshot.quality.toLowerCase()}`}>{qualityLabels[snapshot.quality]}</span>
    </header>
    {snapshot.quality !== 'AVAILABLE' && <p className="uc-note" role="status">
      {snapshot.quality === 'UNAVAILABLE' ? 'No hay una copia válida de las fuentes municipales para completar este contexto.'
        : 'Alguna fuente estaba caducada o no pudo actualizarse. Los datos conservados pueden estar desactualizados.'}
      {' '}Esto no impide registrar la incidencia.
    </p>}
    <section className="uc-location" aria-label="Ubicación y territorio">
      <div><h3>Coordenadas</h3><p>{snapshot.location.latitude.toFixed(5)}, {snapshot.location.longitude.toFixed(5)}</p></div>
      <div><h3>Barrio</h3><p>{snapshot.neighborhoods.map(area => area.name).join(' · ') || 'Sin identificar'}</p>
        {snapshot.neighborhoods.length > 1 && <small>Coincidencias en un límite: revisar.</small>}</div>
      <div><h3>Distrito</h3><p>{snapshot.districts.map(area => area.name).join(' · ') || 'Sin identificar'}</p>
        {snapshot.districts.length > 1 && <small>Coincidencias en un límite: revisar.</small>}</div>
    </section>
    <section className="uc-location" aria-label="Meteorología observada">
      <h3>Meteorología del reporte</h3>
      {snapshot.weather ? <div>
        <p>{snapshot.weather.stationName} · {snapshot.weather.stationId} · {date(snapshot.weather.observedAt ?? null)}</p>
        <p>Temperatura: {snapshot.weather.temperatureCelsius == null ? 'No registrada' : `${snapshot.weather.temperatureCelsius} °C`}</p>
        <p>Humedad: {snapshot.weather.relativeHumidityPercent == null ? 'No registrada' : `${snapshot.weather.relativeHumidityPercent} %`}</p>
        <p>Precipitación: {snapshot.weather.precipitationMm == null ? 'No registrada' : `${snapshot.weather.precipitationMm} mm`}</p>
        {snapshot.weather.precipitationStartAt && <p>Intervalo de precipitación: {date(snapshot.weather.precipitationStartAt)} — {date(snapshot.weather.observedAt ?? null)}</p>}
        <small>{snapshot.weather.attribution} · Estación a {snapshot.weather.distanceMeters?.toFixed(0)} m. Observación histórica, no tiempo actual.</small>
      </div> : <p>No hay observación meteorológica elegible registrada para este reporte. No significa precipitación cero.</p>}
    </section>
    <div className="uc-grid">
      <ContextMap snapshot={snapshot} />
      <section className="uc-candidates" aria-label="Activos próximos">
        <h3>Activos próximos</h3><p className="uc-muted">Elementos municipales cercanos, como las paradas de autobús, hasta {snapshot.radiusMeters} m y ordenados por distancia.</p>
        <p>La proximidad no confirma qué activo está afectado. Revisa y elige uno.</p>
        {snapshot.nearbyAssets.length === 0 ? <p>No hay activos urbanos a menos de {snapshot.radiusMeters} m.</p> : <ul>
          {snapshot.nearbyAssets.map(asset => {
            const selected = snapshot.selectedAsset?.externalId === asset.externalId && snapshot.selectedAsset.source === asset.source
            return <li key={`${asset.source}:${asset.externalId}`}>
              <div className="uc-candidate-title"><strong>{asset.name}</strong><span>{asset.distanceMeters.toFixed(1)} m</span></div>
              <small>{sourceLabels[asset.source]} · {asset.externalId}</small>
              <button type="button" className="uc-button" disabled={!onSelect || saving || selected}
                onClick={() => void select({ externalId: asset.externalId, source: asset.source })}>
                {selected ? 'Activo asociado' : `Asociar ${asset.name}`}
              </button>
            </li>
          })}
        </ul>}
        {saving && <p role="status">Guardando selección…</p>}
        {saveError && <p role="alert">{saveError === 'URBAN_CONTEXT_CONFLICT'
          ? 'Otro operador ha cambiado la selección. Actualiza el contexto y revisa antes de volver a elegir.'
          : saveError === 'UNAUTHENTICATED' || saveError === 'INVALID_TOKEN' ? 'Tu sesión no es válida. Vuelve a iniciar sesión.'
          : saveError === 'FORBIDDEN' ? 'No tienes permiso para asociar activos.'
          : 'No se pudo guardar la selección. Puedes intentarlo de nuevo.'}</p>}
        {!onSelect && <p className="uc-muted">La asociación estará disponible al conectar la consulta protegida de P5.</p>}
      </section>
    </div>
    <section className="uc-sources" aria-label="Procedencia de los datos">
      <h3>Fuentes y vigencia</h3><p className="uc-muted">Ayuntamiento de Málaga · estado de los datos cuando se calculó el contexto.</p>
      <ul>{snapshot.sources.map(source => <li key={source.source}>
        <a href={source.sourceUrl} target="_blank" rel="noreferrer">{sourceLabels[source.source]}</a>
        <span>{qualityLabels[source.quality]}</span>
        <small>Ingesta: {date(source.ingestedAt)} · Vigencia local: {date(source.expiresAt)}</small>
        <small>Observación municipal: {date(source.observedAt)}</small>
      </li>)}</ul>
    </section>
  </article>
}
