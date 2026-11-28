import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import type { Role } from '../lib/labels'
import { renderApp as renderAt } from '../test/renderApp'
import { server, startApiServer } from '../test/server'
import { protectedRoutes } from './access'

startApiServer()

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

  it.each<Role>(['OPERATOR', 'TECHNICIAN'])('%s ve Bandeja, Nueva, Avisos y Perfil y el mapa pendiente', async role => {
    const router = renderAt('/', role)

    expect(await heading('Bandeja')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/inbox')
    expect(tabs()).toEqual(['Bandeja', 'Nueva', 'Avisos', 'Perfil'])
    expect(screen.getByRole('button', { name: 'Mapa: en preparación' })).toBeDisabled()
    expect(screen.queryByRole('link', { name: /Mapa/ })).not.toBeInTheDocument()
  })

  it('el administrador ve Administración, Bandeja, Avisos y Perfil, el mapa pendiente, y empieza en Administración (spec frontend/008)', async () => {
    const router = renderAt('/', 'ADMIN')

    expect(await heading('Administración')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/admin')
    expect(tabs()).toEqual(['Administración', 'Bandeja', 'Avisos', 'Perfil'])
    expect(screen.getByRole('button', { name: 'Mapa: en preparación' })).toBeDisabled()
  })

  it.each<Role>(['CITIZEN', 'OPERATOR', 'TECHNICIAN'])('%s no ve Administración y vuelve a su inicio desde /admin', async role => {
    const router = renderAt('/admin/categories', role)

    expect(await heading(role === 'CITIZEN' ? 'Mis incidencias' : 'Bandeja')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe(role === 'CITIZEN' ? '/incidents' : '/inbox')
    expect(tabs()).not.toContain('Administración')
  })

  it.each<Role>(['CITIZEN', 'OPERATOR', 'TECHNICIAN'])('%s llega a Nueva desde la navegación y solo marca esa sección', async role => {
    const router = renderAt('/', role)
    await heading(role === 'CITIZEN' ? 'Mis incidencias' : 'Bandeja')
    const nav = screen.getByRole('navigation', { name: 'Navegación principal' })
    const link = within(nav).getByRole('link', { name: 'Nueva' })
    await act(() => link.click())

    expect(await heading('Nueva incidencia')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/incidents/new')
    expect(nav.querySelectorAll('[aria-current="page"]')).toHaveLength(1)
    expect(link).toHaveAttribute('aria-current', 'page')
  })

  it('el detalle no atribuye una sección de origen que no conoce', async () => {
    server.use(http.get('*/api/v1/incidents/128', () => HttpResponse.json({ code: 'INCIDENT_NOT_FOUND' }, { status: 404 })))
    renderAt('/incidents/128', 'OPERATOR')
    await heading('Incidencia 128')
    const nav = screen.getByRole('navigation', { name: 'Navegación principal' })
    expect(nav.querySelector('[aria-current]')).toBeNull()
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
      if (path === '/incidents/:id') {
        server.use(http.get('*/api/v1/incidents/128', () => HttpResponse.json({ code: 'INCIDENT_NOT_FOUND' }, { status: 404 })))
      }
      renderAt(path.replace(':id', '128'), role)

      expect(await heading(path === '/incidents/:id' ? 'Incidencia 128' : screenName)).toBeInTheDocument()
      if (path === '/incidents/:id') expect(await screen.findByText('No se ha encontrado la incidencia.')).toBeInTheDocument()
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

describe('número de avisos sin leer en la campana (spec frontend/010)', () => {
  const unreadCountIs = (unreadCount: number) =>
    server.use(http.get('*/api/v1/notifications/unread-count', () => HttpResponse.json({ unreadCount })))
  const nav = () => within(screen.getByRole('navigation', { name: 'Navegación principal' }))
  const homeOf: Record<Role, string> = { CITIZEN: 'Mis incidencias', OPERATOR: 'Bandeja', TECHNICIAN: 'Bandeja', ADMIN: 'Administración' }

  it.each<Role>(['CITIZEN', 'OPERATOR', 'TECHNICIAN', 'ADMIN'])('%s con 3 sin leer ve "3" y el enlace se anuncia como "Avisos, 3 sin leer" (criterio 1)', async role => {
    unreadCountIs(3)
    renderAt('/', role)
    await heading(homeOf[role])

    const link = await nav().findByRole('link', { name: 'Avisos, 3 sin leer' })
    expect(link).toHaveTextContent(/^Avisos3$/)
    expect(within(link).getByText('3')).toHaveAttribute('aria-hidden', 'true')
  })

  it('sin avisos sin leer no hay número y el enlace se anuncia solo como "Avisos" (criterio 2)', async () => {
    let served = false
    server.use(http.get('*/api/v1/notifications/unread-count', () => {
      served = true
      return HttpResponse.json({ unreadCount: 0 })
    }))
    renderAt('/', 'CITIZEN')
    await heading('Mis incidencias')
    await waitFor(() => expect(served).toBe(true))

    expect(nav().getByRole('link', { name: 'Avisos' })).toHaveTextContent(/^Avisos$/)
  })

  it('con más de 99 sin leer ve "99+" y el enlace dice el número real (criterio 3)', async () => {
    unreadCountIs(134)
    renderAt('/', 'CITIZEN')
    await heading('Mis incidencias')

    const link = await nav().findByRole('link', { name: 'Avisos, 134 sin leer' })
    expect(link).toHaveTextContent(/^Avisos99\+$/)
  })

  it('con el teclado, "Avisos" recibe el foco y su nombre incluye el número (criterio 8)', async () => {
    unreadCountIs(3)
    renderAt('/', 'OPERATOR')
    await heading(homeOf.OPERATOR)
    const link = await nav().findByRole('link', { name: 'Avisos, 3 sin leer' })
    const user = userEvent.setup()

    for (let presses = 0; presses < 50 && document.activeElement !== link; presses += 1) await user.tab()

    expect(link).toHaveFocus()
  })
})
