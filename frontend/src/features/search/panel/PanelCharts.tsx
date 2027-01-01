import { Card } from '../../../ui/Card'
import { formatCount } from './panelFormat'

// Gráficas propias en CSS y SVG, con el texto siempre visible (spec frontend/021, decisión 4)

export type Bar = { key: string; label: string; count: number; color?: string }


/** Barras horizontales, de más a menos, con el nombre y el número en texto (criterio 8). */
export function BarList({ title, bars, note }: { title: string; bars: Bar[]; note?: string }) {
  const sorted = [...bars].sort((left, right) => right.count - left.count || left.label.localeCompare(right.label, 'es'))
  const max = Math.max(1, ...sorted.map(bar => bar.count))
  return (
    <Card className="up-panel__group">
      <h2 className="up-panel__group-title">{title}</h2>
      {sorted.length === 0
        ? <p className="up-panel__muted">Sin datos.</p>
        : (
          <ul className="up-panel__bars">
            {sorted.map(bar => (
              <li key={bar.key} className="up-panel__bar">
                <span className="up-panel__bar-label">{bar.label}</span>
                <span className="up-panel__bar-count">{formatCount(bar.count)}</span>
                <span className="up-panel__bar-track" aria-hidden="true">
                  <span className="up-panel__bar-fill"
                    style={{ width: `${(bar.count / max) * 100}%`, background: bar.color ?? 'var(--up-primary)' }} />
                </span>
              </li>
            ))}
          </ul>
        )}
      {note && <p className="up-panel__muted">{note}</p>}
    </Card>
  )
}

export type WeekPoint = { weekStart: string; created: number; resolved: number }

const weekFormat = new Intl.DateTimeFormat('es-ES', { day: 'numeric', month: 'short', timeZone: 'UTC' })
const weekLabel = (weekStart: string) => weekFormat.format(new Date(`${weekStart}T00:00:00Z`))

const WIDTH = 640
const HEIGHT = 200
const AXIS = 24

/** Creadas y resueltas por semana, con la misma información en una tabla (criterio 11). */
export function WeeklySeries({ series }: { series: WeekPoint[] }) {
  const max = Math.max(1, ...series.flatMap(point => [point.created, point.resolved]))
  const slot = WIDTH / Math.max(1, series.length)
  const bar = Math.max(1, slot * 0.35)
  const height = (value: number) => (value / max) * (HEIGHT - AXIS)
  return (
    <Card className="up-panel__group up-panel__series">
      <h2 className="up-panel__group-title">Evolución semanal</h2>
      <p className="up-panel__legend">
        <span><span className="up-panel__swatch up-panel__swatch--created" aria-hidden="true" />Creadas</span>
        <span><span className="up-panel__swatch up-panel__swatch--resolved" aria-hidden="true" />Resueltas</span>
      </p>
      <svg className="up-panel__chart" viewBox={`0 0 ${WIDTH} ${HEIGHT}`} preserveAspectRatio="none" aria-hidden="true">
        <line x1="0" y1={HEIGHT - AXIS} x2={WIDTH} y2={HEIGHT - AXIS} className="up-panel__axis" />
        {series.map((point, index) => {
          const x = index * slot + slot * 0.12
          return (
            <g key={point.weekStart}>
              <rect className="up-panel__chart-created" x={x} width={bar}
                y={HEIGHT - AXIS - height(point.created)} height={height(point.created)} />
              <rect className="up-panel__chart-resolved" x={x + bar} width={bar}
                y={HEIGHT - AXIS - height(point.resolved)} height={height(point.resolved)} />
            </g>
          )
        })}
      </svg>
      {series.length > 0 && (
        <p className="up-panel__chart-range">
          <span>{weekLabel(series[0].weekStart)}</span>
          <span>{weekLabel(series[series.length - 1].weekStart)}</span>
        </p>
      )}
      <details className="up-panel__table">
        <summary>Ver los datos por semana</summary>
        <table>
          <caption>Incidencias creadas y resueltas por semana</caption>
          <thead>
            <tr><th scope="col">Semana del</th><th scope="col">Creadas</th><th scope="col">Resueltas</th></tr>
          </thead>
          <tbody>
            {series.map(point => (
              <tr key={point.weekStart}>
                <th scope="row">{weekLabel(point.weekStart)}</th>
                <td>{formatCount(point.created)}</td>
                <td>{formatCount(point.resolved)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </details>
    </Card>
  )
}
