import './ui.css'

type Column = { label: string; withoutBar?: boolean }
type Row = { id: string; label: string; cells: { value: number; text: string }[] }
type Props = { caption: string; rowHeading: string; columns: Column[]; rows: Row[] }

/** Una gráfica de barras que es una tabla: cada cifra está escrita y su barra solo la dibuja. */
export function BarTable({ caption, rowHeading, columns, rows }: Props) {
  // Todas las barras de la tabla comparten escala
  const max = Math.max(0, ...rows.flatMap(row => row.cells.filter((_cell, index) => !columns[index].withoutBar).map(cell => cell.value)))
  return (
    // Con foco para poder desplazarla con el teclado
    <div className="up-bars" role="region" aria-label={caption} tabIndex={0}>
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
  )
}
