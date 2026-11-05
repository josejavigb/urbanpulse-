import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { AppHeader } from './AppHeader'

describe('cabecera común', () => {
  it('mantiene la marca, un título de pantalla y el rol del personal', () => {
    render(<AppHeader title="Bandeja" roleLabel="Operador" />)
    expect(screen.getByText('UrbanPulse')).toBeInTheDocument()
    expect(screen.getAllByRole('heading', { level: 1 })).toHaveLength(1)
    expect(screen.getByRole('heading', { name: 'Bandeja' })).toBeInTheDocument()
    expect(screen.getByText('Operador')).toBeInTheDocument()
    expect(screen.queryByRole('button')).not.toBeInTheDocument()
  })

  it('conserva Volver y su manejador sin perder la marca', async () => {
    const onBack = vi.fn()
    render(<AppHeader title="Incidencia 128" onBack={onBack} />)
    await userEvent.click(screen.getByRole('button', { name: 'Volver' }))
    expect(onBack).toHaveBeenCalledOnce()
    expect(screen.getByText('UrbanPulse')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Incidencia 128' })).toBeInTheDocument()
  })
})
