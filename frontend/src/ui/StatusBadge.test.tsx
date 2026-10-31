import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { statusLabels, type IncidentStatus } from '../lib/labels'
import { StatusBadge } from './StatusBadge'

describe('StatusBadge', () => {
  it.each(Object.entries(statusLabels))('muestra %s con su texto', (status, label) => {
    render(<StatusBadge status={status as IncidentStatus} />)
    expect(screen.getByText(label)).toBeInTheDocument()
  })

  it('tiene un texto para cada uno de los 8 estados', () => {
    expect(Object.values(statusLabels)).toEqual(
      ['Reportada', 'Validada', 'Asignada', 'En curso', 'Resuelta', 'Reabierta', 'Cerrada', 'Rechazada'])
  })
})
