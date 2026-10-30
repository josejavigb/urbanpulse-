import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import { loadSession } from '../../session/storage'
import { renderApp } from '../../test/renderApp'
import { startApiServer } from '../../test/server'

startApiServer()

describe('Perfil', () => {
  it('muestra el nombre, el correo y el rol', async () => {
    renderApp('/profile', 'TECHNICIAN')

    expect(await screen.findByText('Técnica de ejemplo')).toBeInTheDocument()
    expect(screen.getByText('tecnico@urbanpulse.dev')).toBeInTheDocument()
    expect(screen.getByText('Técnico', { selector: 'dd' })).toBeInTheDocument()
  })

  it('"Salir" borra la sesión y vuelve a entrar', async () => {
    const router = renderApp('/profile', 'CITIZEN')
    await screen.findByText('Ciudadana de ejemplo')

    await userEvent.click(screen.getByRole('button', { name: 'Salir' }))

    expect(await screen.findByRole('heading', { name: 'Entrar' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
    expect(router.state.location.state).toBeNull()
    expect(loadSession()).toBeNull()
  })
})
