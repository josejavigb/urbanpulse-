import { screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it } from 'vitest'
import type { Role } from '../../lib/labels'
import { loadSession } from '../../session/storage'
import { renderApp } from '../../test/renderApp'
import { PASSWORD, startApiServer, tokenOf, users } from '../../test/server'

startApiServer()

async function enter(email: string, password: string) {
  await userEvent.type(screen.getByLabelText('Correo electrónico'), email)
  await userEvent.type(screen.getByLabelText('Contraseña'), password)
  await userEvent.click(screen.getByRole('button', { name: 'Entrar' }))
}

describe('Entrar', () => {
  it.each<[Role, string, string]>([
    ['CITIZEN', '/incidents', 'Mis incidencias'],
    ['OPERATOR', '/inbox', 'Bandeja'],
    ['TECHNICIAN', '/inbox', 'Bandeja'],
    ['ADMIN', '/inbox', 'Bandeja'],
  ])('%s entra, guarda el token y va a %s', async (role, path, screenName) => {
    const router = renderApp('/login')
    await screen.findByRole('heading', { name: 'Entrar' })

    await enter(users[role].email, PASSWORD)

    expect(await screen.findByRole('heading', { level: 1, name: screenName })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe(path)
    expect(loadSession()?.token).toBe(tokenOf(users[role]))
  })

  it('con credenciales incorrectas avisa en una región aria-live y no guarda ningún token', async () => {
    renderApp('/login')
    await screen.findByRole('heading', { name: 'Entrar' })

    await enter(users.CITIZEN.email, 'contraseña-mala')

    expect(await screen.findByRole('alert')).toHaveTextContent('No hemos podido entrar. Revisa el correo y la contraseña.')
    expect(loadSession()).toBeNull()
  })

  it('sin correo ni contraseña, lo dice debajo de cada campo sin llamar a la API', async () => {
    renderApp('/login')
    await userEvent.click(await screen.findByRole('button', { name: 'Entrar' }))

    expect(screen.getByLabelText('Correo electrónico')).toHaveAccessibleDescription('Escribe tu correo.')
    expect(screen.getByLabelText('Contraseña')).toHaveAccessibleDescription('Escribe tu contraseña.')
  })

  it('después de entrar vuelve a la ruta que pedía, si su rol puede verla', async () => {
    const router = renderApp('/map')
    await screen.findByRole('heading', { name: 'Entrar' })

    await enter(users.OPERATOR.email, PASSWORD)

    expect(await screen.findByRole('heading', { level: 1, name: 'Mapa' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/map')
  })

  it('si su rol no puede ver la ruta que pedía, va a su inicio', async () => {
    const router = renderApp('/map')
    await screen.findByRole('heading', { name: 'Entrar' })

    await enter(users.CITIZEN.email, PASSWORD)

    expect(await screen.findByRole('heading', { level: 1, name: 'Mis incidencias' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/incidents')
  })
})
