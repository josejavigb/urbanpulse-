import { render, screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { BarTable } from './BarTable'

const cell = (value: number) => ({ value, text: `${value} h` })

function renderTable(rows: [string, number, number, number][]) {
  render(<BarTable caption="Horas por estado" rowHeading="Estado"
    columns={[{ label: 'Mediana' }, { label: 'p90' }, { label: 'Periodos', withoutBar: true }]}
    rows={rows.map(([label, ...values]) => ({ id: label, label, cells: values.map(cell) }))} />)
}

const bars = (container: HTMLElement) => [...container.querySelectorAll<HTMLElement>('.up-bars__bar')]

describe('BarTable', () => {
  it('es una tabla con título, cabeceras y cada cifra en texto', () => {
    renderTable([['Asignada', 5, 20, 40]])

    const table = screen.getByRole('table', { name: 'Horas por estado' })
    expect(within(table).getAllByRole('columnheader').map(header => header.textContent))
      .toEqual(['Estado', 'Mediana', 'p90', 'Periodos'])
    expect(within(table).getByRole('rowheader', { name: 'Asignada' })).toHaveAttribute('scope', 'row')
    expect(within(table).getAllByRole('cell').map(each => each.textContent)).toEqual(['5 h', '20 h', '40 h'])
  })

  it('pinta las barras en la misma escala, sin anunciarlas y sin barra en la columna que no la lleva', () => {
    renderTable([['Asignada', 5, 20, 400], ['En curso', 10, 0, 800]])

    const drawn = bars(document.body)
    expect(drawn.map(bar => bar.style.width)).toEqual(['25%', '100%', '50%', '0%'])
    for (const bar of drawn) expect(bar).toHaveAttribute('aria-hidden', 'true')
    expect(screen.queryByText(/%/)).not.toBeInTheDocument()
  })

  it('con todo a cero no falla', () => {
    renderTable([['Asignada', 0, 0, 0]])

    expect(bars(document.body).map(bar => bar.style.width)).toEqual(['0%', '0%'])
  })

  it('se desplaza en su propia zona, también con el teclado', () => {
    renderTable([['Asignada', 1, 2, 3]])

    const region = screen.getByRole('region', { name: 'Horas por estado' })
    expect(region).toHaveAttribute('tabindex', '0')
    expect(within(region).getByRole('table')).toBeInTheDocument()
  })
})
