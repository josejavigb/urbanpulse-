import { act, fireEvent, render, screen, within } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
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

// jsdom no mide: se le dicen el alto del contenido y el de la zona visible
function measures(scrollHeight: number, clientHeight: number) {
  vi.spyOn(Element.prototype, 'scrollHeight', 'get').mockReturnValue(scrollHeight)
  vi.spyOn(Element.prototype, 'clientHeight', 'get').mockReturnValue(clientHeight)
}

const table = (labels: string[], limited: boolean) => (
  <BarTable caption="Horas por estado" rowHeading="Estado" columns={[{ label: 'Mediana' }]} limited={limited}
    rows={labels.map(label => ({ id: label, label, cells: [cell(1)] }))} />
)
const area = () => screen.getByRole('region', { name: 'Horas por estado' })
const moreRows = () => screen.queryByText('Más filas ↓')
const scrollTo = (scrollTop: number) => fireEvent.scroll(area(), { target: { scrollTop } })

describe('BarTable, tabla larga', () => {
  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
  })

  it('sin pedirlo no limita su altura ni avisa', () => {
    measures(800, 360)
    render(table(['Asignada'], false))

    expect(area()).not.toHaveClass('up-bars--limited')
    expect(moreRows()).not.toBeInTheDocument()
  })

  it('con límite avisa de que quedan filas, hasta que se llega al final', () => {
    measures(800, 360)
    render(table(['Asignada'], true))

    expect(area()).toHaveClass('up-bars--limited')
    expect(moreRows()).toHaveAttribute('aria-hidden', 'true')
    expect(area()).not.toContainElement(moreRows())

    scrollTo(440)
    expect(moreRows()).not.toBeInTheDocument()

    scrollTo(0)
    expect(moreRows()).toBeInTheDocument()
  })

  it('con límite y todas las filas a la vista no avisa', () => {
    measures(360, 360)
    render(table(['Asignada'], true))

    expect(moreRows()).not.toBeInTheDocument()
  })

  it('vuelve a mirar cuando cambian las filas', () => {
    measures(360, 360)
    const { rerender } = render(table(['Asignada'], true))

    measures(800, 360)
    rerender(table(['Asignada', 'En curso'], true))

    expect(moreRows()).toBeInTheDocument()
  })

  it('vuelve a mirar cuando cambia el tamaño', () => {
    const resizes: (() => void)[] = []
    vi.stubGlobal('ResizeObserver', class {
      constructor(callback: () => void) { resizes.push(callback) }
      observe() {}
      disconnect() {}
    })
    measures(360, 360)
    render(table(['Asignada'], true))

    measures(800, 360)
    act(() => resizes.forEach(resize => resize()))

    expect(moreRows()).toBeInTheDocument()
  })
})
