import { screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { renderApp } from '../test/renderApp'
import { startApiServer } from '../test/server'

startApiServer()

describe('estructura accesible de una pantalla', () => {
  it('ofrece un salto al único contenido principal enfocable', async () => {
    renderApp('/profile', 'CITIZEN')
    await screen.findByRole('heading', { name: 'Perfil', level: 1 })
    const main = screen.getByRole('main')
    expect(screen.getAllByRole('main')).toHaveLength(1)
    expect(main).toHaveAttribute('id', 'main-content')
    expect(main).toHaveAttribute('tabindex', '-1')
    expect(screen.getByRole('link', { name: 'Saltar al contenido' })).toHaveAttribute('href', '#main-content')
    expect(screen.getByText('UrbanPulse')).toBeInTheDocument()
  })
})
