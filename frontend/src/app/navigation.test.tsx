import { act, render, screen, within } from '@testing-library/react'
import { createMemoryRouter, RouterProvider } from 'react-router'
import { describe, expect, it } from 'vitest'
import type { Role } from '../lib/labels'
import { SessionProvider } from '../session/SessionProvider'
import { saveSession } from '../session/storage'
import { startApiServer, tokenOf, users } from '../test/server'
import { protectedRoutes } from './access'
import { routes } from './routes'

startApiServer()

function renderAt(path: string, role?: Role) {
  if (role) saveSession(tokenOf(users[role]), 3600)
  const router = createMemoryRouter(routes, { initialEntries: [path] })
  render(<SessionProvider><RouterProvider router={router} /></SessionProvider>)
  return router
}

const heading = (name: string) => screen.findByRole('heading', { level: 1, name })
const tabs = () => within(screen.getByRole('navigation', { name: 'Navegación principal' }))
  .getAllByRole('link').map(link => link.textContent)

describe('navegación según el rol', () => {
  it('sin sesión, una ruta protegida lleva a /login recordando a dónde iba', async () => {
    const router = renderAt('/inbox')

    expect(await heading('Entrar')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
    expect(router.state.location.state).toEqual({ from: '/inbox' })
  })

  it('el ciudadano ve Mis incidencias, Nueva, Avisos y Perfil, y empieza en sus incidencias', async () => {
    const router = renderAt('/', 'CITIZEN')

    expect(await heading('Mis incidencias')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/incidents')
    expect(tabs()).toEqual(['Mis incidencias', 'Nueva', 'Avisos', 'Perfil'])
  })

  it.each<Role>(['OPERATOR', 'TECHNICIAN', 'ADMIN'])('%s ve Bandeja, Mapa, Avisos y Perfil, y empieza en la bandeja', async role => {
    const router = renderAt('/', role)

    expect(await heading('Bandeja')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/inbox')
    expect(tabs()).toEqual(['Bandeja', 'Mapa', 'Avisos', 'Perfil'])
  })

  it('una ruta que su rol no puede ver lleva a su inicio', async () => {
    const router = renderAt('/inbox', 'CITIZEN')

    expect(await heading('Mis incidencias')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/incidents')
  })

  it('una ruta que no existe lleva al inicio', async () => {
    const router = renderAt('/no-existe', 'OPERATOR')

    expect(await heading('Bandeja')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/inbox')
  })

  it.each(protectedRoutes.map(route => [route.path, route.screen, route.roles[0]] as const))(
    '%s se abre directamente y muestra "%s"', async (path, screenName, role) => {
      renderAt(path.replace(':id', '128'), role)

      expect(await heading(screenName)).toBeInTheDocument()
    })

  it('las pantallas que aún no existen dicen "En construcción"', async () => {
    renderAt('/map', 'OPERATOR')

    expect(await screen.findByText('En construcción')).toBeInTheDocument()
  })

  it('el botón atrás vuelve a la pantalla anterior', async () => {
    const router = renderAt('/inbox', 'OPERATOR')
    await heading('Bandeja')

    await act(() => router.navigate('/map'))
    expect(await heading('Mapa')).toBeInTheDocument()
    await act(() => router.navigate(-1))

    expect(await heading('Bandeja')).toBeInTheDocument()
  })
})
