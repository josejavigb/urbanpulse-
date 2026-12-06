import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router'
import { describe, expect, it } from 'vitest'
import { IncidentCard } from './IncidentCard'
import type { IncidentSummary } from './myIncidentsApi'

const TWO_HOURS_AND_A_MINUTE = 2 * 60 * 60_000 + 60_000

function incident(overrides: Partial<IncidentSummary> = {}): IncidentSummary {
  return {
    id: 42,
    uuid: '3f2b8c1e-5a4d-4e7b-9c1a-2d6e8f0a1b34',
    title: 'Farola apagada en Larios',
    status: 'ASSIGNED',
    categoryId: 9,
    createdAt: new Date(Date.now() - 24 * 60 * 60_000).toISOString(),
    updatedAt: new Date(Date.now() - TWO_HOURS_AND_A_MINUTE).toISOString(),
    ...overrides,
  }
}

function renderCard(item: IncidentSummary, categoryName?: string) {
  render(<MemoryRouter><IncidentCard incident={item} categoryName={categoryName} /></MemoryRouter>)
}

describe('IncidentCard (spec frontend/005)', () => {
  it('shows the title, the status as text and the category with the last update (criterion 1)', () => {
    renderCard(incident(), 'Alumbrado público')

    expect(screen.getByRole('heading', { name: 'Farola apagada en Larios' })).toBeInTheDocument()
    expect(screen.getByText('Asignada')).toBeInTheDocument()
    expect(screen.getByText('Alumbrado público · Actualizada hace 2 h')).toBeInTheDocument()
  })

  it('is a link to the incident whose accessible name is the title (criterion 2)', () => {
    renderCard(incident(), 'Alumbrado público')

    const link = screen.getByRole('link', { name: 'Farola apagada en Larios' })
    expect(link).toHaveAttribute('href', '/incidents/42')
    expect(link).toHaveAccessibleDescription(/Asignada/)
    expect(link).toHaveAccessibleDescription(/Actualizada hace 2 h/)
  })

  it('says "Sin categoría" when the incident has no category (criterion 6)', () => {
    renderCard(incident({ categoryId: null }))

    expect(screen.getByText('Sin categoría · Actualizada hace 2 h')).toBeInTheDocument()
  })

  it('shows no category name when the id has none, without inventing one (criterion 6)', () => {
    renderCard(incident({ categoryId: 9 }))

    expect(screen.getByText('Actualizada hace 2 h')).toBeInTheDocument()
    expect(screen.queryByText(/Categoría/)).not.toBeInTheDocument()
    expect(screen.queryByText(/9/)).not.toBeInTheDocument()
  })
})
