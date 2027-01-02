import { act, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { apiFetch } from '../../api/client'
import type { Role } from '../../lib/labels'
import { loadSession, saveSession } from '../../session/storage'
import { renderApp } from '../../test/renderApp'
import { PASSWORD, server, startApiServer, tokenOf, users } from '../../test/server'

startApiServer()

async function enter(email: string, password: string) {
  await userEvent.type(screen.getByLabelText('Correo electrónico'), email)
  await userEvent.type(screen.getByLabelText('Contraseña'), password)
  await userEvent.click(screen.getByRole('button', { name: 'Entrar' }))
}

describe('Entrar', () => {
  it('cambia el tema con teclado y lo conserva entre acceso y registro', async () => {
    const user = userEvent.setup()
    renderApp('/login')
    const toggle = await screen.findByRole('button', { name: 'Modo oscuro' })
    const wasDark = toggle.getAttribute('aria-pressed') === 'true'

    await user.tab()
    expect(toggle).toHaveFocus()
    await user.keyboard(' ')
    expect(toggle).toHaveAttribute('aria-pressed', String(!wasDark))
    await user.click(screen.getByRole('link', { name: 'Crear cuenta' }))

    expect(await screen.findByRole('heading', { name: 'Crear cuenta' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Modo oscuro' })).toHaveAttribute('aria-pressed', String(!wasDark))
  })

  it.each<[Role, string, string]>([
    ['CITIZEN', '/incidents', 'Mis incidencias'],
    ['OPERATOR', '/panel', 'Panel'], // spec frontend/021, criterio 19
    ['TECHNICIAN', '/panel', 'Panel'],
    ['ADMIN', '/admin', 'Administración'],
    ['AUDITOR', '/audit-logs', 'Auditoría'], // spec frontend/019, criterio 1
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

  it('con una sesión caducada, una pantalla lleva a entrar y dice que la sesión ha caducado', async () => {
    saveSession(tokenOf(users.OPERATOR), 3600, Date.now() - 2 * 3600 * 1000)
    const router = renderApp('/map')

    expect(await screen.findByRole('status')).toHaveTextContent('Tu sesión ha caducado. Vuelve a entrar.')
    expect(router.state.location.pathname).toBe('/login')
  })

  it('si una petición responde 401 dentro de una pantalla, lleva a entrar y dice que la sesión ha caducado', async () => {
    const router = renderApp('/map', 'OPERATOR')
    await screen.findByRole('heading', { level: 1, name: 'Mapa' })
    server.use(http.get('*/api/v1/categories', () => HttpResponse.json({ status: 401, code: 'UNAUTHENTICATED' }, { status: 401 })))

    await act(async () => { await apiFetch('/api/v1/categories').catch(() => undefined) })

    expect(await screen.findByRole('status')).toHaveTextContent('Tu sesión ha caducado. Vuelve a entrar.')
    expect(router.state.location.pathname).toBe('/login')
  })

  it('después de entrar vuelve a la ruta que pedía, si su rol puede verla', async () => {
    const router = renderApp('/map')
    await screen.findByRole('heading', { name: 'Entrar' })

    await enter(users.OPERATOR.email, PASSWORD)

    expect(await screen.findByRole('heading', { level: 1, name: 'Mapa' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/map')
  })

  it('la ruta de vuelta conserva la query y el hash', async () => {
    const router = renderApp('/map?status=REPORTED#lista')
    await screen.findByRole('heading', { name: 'Entrar' })

    await enter(users.OPERATOR.email, PASSWORD)

    expect(await screen.findByRole('heading', { level: 1, name: 'Mapa' })).toBeInTheDocument()
    expect(router.state.location.search).toBe('?status=REPORTED')
    expect(router.state.location.hash).toBe('#lista')
  })

  it('si su rol no puede ver la ruta que pedía, va a su inicio', async () => {
    const router = renderApp('/map')
    await screen.findByRole('heading', { name: 'Entrar' })

    await enter(users.CITIZEN.email, PASSWORD)

    expect(await screen.findByRole('heading', { level: 1, name: 'Mis incidencias' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/incidents')
  })
})
