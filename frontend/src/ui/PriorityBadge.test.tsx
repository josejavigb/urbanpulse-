import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { priorityLabels, type IncidentPriority } from '../lib/labels'
import { PriorityBadge } from './PriorityBadge'

describe('PriorityBadge', () => {
  it.each(Object.entries(priorityLabels))('muestra %s con su texto', (priority, label) => {
    render(<PriorityBadge priority={priority as IncidentPriority} />)
    expect(screen.getByText(label)).toBeInTheDocument()
  })

  it('tiene un texto para cada una de las 4 prioridades', () => {
    expect(Object.values(priorityLabels)).toEqual(['Baja', 'Media', 'Alta', 'Urgente'])
  })
})
