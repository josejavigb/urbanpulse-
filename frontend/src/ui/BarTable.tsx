import { useLayoutEffect, useRef, useState } from 'react'
import './ui.css'

type Column = { label: string; withoutBar?: boolean }
type Row = { id: string; label: string; cells: { value: number; text: string }[] }
type Props = { caption: string; rowHeading: string; columns: Column[]; rows: Row[]; limited?: boolean }

/** Una gráfica de barras que es una tabla: cada cifra está escrita y su barra solo la dibuja. */
export function BarTable({ caption, rowHeading, columns, rows, limited = false }: Props) {
  const region = useRef<HTMLDivElement>(null)
  const [hasRowsBelow, setHasRowsBelow] = useState(false)
  // Tras cada pintado, porque las filas pueden haber cambiado
  useLayoutEffect(() => {
    const area = region.current
    if (!limited || !area) return
    // Con zoom, las medidas pueden no ser enteras: menos de 1 px no es otra fila
    const measure = () => setHasRowsBelow(area.scrollHeight - area.clientHeight - area.scrollTop > 1)
    measure()
    area.addEventListener('scroll', measure)
    // jsdom no tiene ResizeObserver
    const observer = typeof ResizeObserver === 'undefined' ? undefined : new ResizeObserver(measure)
    observer?.observe(area)
    observer?.observe(area.firstElementChild!)
    return () => {
      area.removeEventListener('scroll', measure)
      observer?.disconnect()
    }
  })
  // Todas las barras de la tabla comparten escala
  const max = Math.max(0, ...rows.flatMap(row => row.cells.filter((_cell, index) => !columns[index].withoutBar).map(cell => cell.value)))
  return (
    <div className="up-bars-frame">
      {/* Con foco para poder desplazarla con el teclado */}
      <div ref={region} className={limited ? 'up-bars up-bars--limited' : 'up-bars'} role="region" aria-label={caption} tabIndex={0}>
        <table>
          <caption className="up-visually-hidden">{caption}</caption>
          <thead>
            <tr>
              <th scope="col">{rowHeading}</th>
              {columns.map(column => <th key={column.label} scope="col">{column.label}</th>)}
            </tr>
          </thead>
          <tbody>
            {rows.map(row => (
              <tr key={row.id}>
                <th scope="row">{row.label}</th>
                {row.cells.map((cell, index) => (
                  <td key={columns[index].label}>
                    {cell.text}
                    {!columns[index].withoutBar && (
                      <span className="up-bars__bar" aria-hidden="true" style={{ width: `${max > 0 ? (cell.value / max) * 100 : 0}%` }} />
                    )}
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {/* Un lector de pantalla ya lee la tabla entera */}
      {limited && hasRowsBelow && <span className="up-bars__more" aria-hidden="true">Más filas ↓</span>}
    </div>
  )
}
