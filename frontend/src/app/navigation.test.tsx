import { act, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import type { Role } from '../lib/labels'
import { renderApp as renderAt } from '../test/renderApp'
import { apiFetch } from '../api/client'
import { PASSWORD, server, startApiServer, users } from '../test/server'
import { protectedRoutes } from './access'

startApiServer()

const heading = (name: string) => screen.findByRole('heading', { level: 1, name })
const tabs = () => within(screen.getByRole('navigation', { name: 'Navegación principal' }))
  .getAllByRole('link').map(link => link.getAttribute('href'))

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
    expect(tabs()).toEqual(['/incidents', '/incidents/new', '/notifications', '/profile'])
  })

  it('el operador ve Bandeja, Panel, Mapa, Avisos y Perfil, y empieza en el panel (spec frontend/018, criterio 14, y frontend/021, criterios 17 y 19)', async () => {
    const router = renderAt('/', 'OPERATOR')

    expect(await heading('Panel')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/panel')
    expect(tabs()).toEqual(['/inbox', '/panel', '/map', '/notifications', '/profile'])
  })

  it('el técnico ve Bandeja, Panel, Mapa, Avisos y Perfil, y empieza en el panel (spec frontend/021, criterios 17 a 19)', async () => {
    const router = renderAt('/', 'TECHNICIAN')

    expect(await heading('Panel')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/panel')
    expect(tabs()).toEqual(['/inbox', '/panel', '/map', '/notifications', '/profile'])
  })

  it('el técnico abre /map directamente (spec frontend/021, criterio 18)', async () => {
    const router = renderAt('/map', 'TECHNICIAN')

    expect(await heading('Mapa')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/map')
  })

  it.each(['CITIZEN', 'AUDITOR'] as const)(
    'el %s que abre /panel ve el aviso de acceso denegado y vuelve a su inicio con "Ir a mi área" (spec frontend/021, criterio 17, y frontend/019, criterio 8)',
    async role => {
      const router = renderAt('/panel', role)

      expect(await heading('Acceso denegado')).toBeInTheDocument()
      expect(router.state.location.pathname).toBe('/panel')
      await userEvent.click(screen.getByRole('button', { name: 'Ir a mi área' }))
      expect(await heading(role === 'CITIZEN' ? 'Mis incidencias' : 'Auditoría')).toBeInTheDocument()
      expect(router.state.location.pathname).toBe(role === 'CITIZEN' ? '/incidents' : '/audit-logs')
    })

  it('el administrador ve Administración, Bandeja, Panel, Mapa, Avisos y Perfil, y empieza en Administración (spec frontend/008)', async () => {
    const router = renderAt('/', 'ADMIN')

    expect(await heading('Administración')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/admin')
    expect(tabs()).toEqual(['/admin', '/inbox', '/panel', '/map', '/notifications', '/profile'])
  })

  it('el auditor ve Auditoría, Panel, Avisos y Perfil, con su rol, y empieza en la auditoría (spec frontend/019, criterios 1 y 2, y frontend/022, criterio 1)', async () => {
    const router = renderAt('/', 'AUDITOR')

    expect(await heading('Auditoría')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/audit-logs')
    expect(tabs()).toEqual(['/audit-logs', '/audit-panel', '/notifications', '/profile'])
    const nav = within(screen.getByRole('navigation', { name: 'Navegación principal' }))
    for (const name of [/Nueva/, /Bandeja/, /Mapa/, /Administración/]) {
      expect(nav.queryByRole('link', { name })).not.toBeInTheDocument()
      expect(nav.queryByRole('button', { name })).not.toBeInTheDocument()
    }
    expect(nav.getByText('Auditor')).toBeInTheDocument()
  })

  it('"Panel" abre el panel de auditoría (spec frontend/022, criterio 1)', async () => {
    server.use(http.get('*/audit/api/v1/audit-events', () => HttpResponse.json({ items: [] })))
    const router = renderAt('/', 'AUDITOR')
    await heading('Auditoría')

    await userEvent.click(within(screen.getByRole('navigation', { name: 'Navegación principal' })).getByRole('link', { name: 'Panel' }))

    expect(await heading('Panel de auditoría')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/audit-panel')
  })

  it('una ruta que no existe lleva al auditor a la auditoría (spec frontend/019, criterio 1)', async () => {
    const router = renderAt('/no-existe', 'AUDITOR')

    expect(await heading('Auditoría')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/audit-logs')
  })

  it.each<Role>(['CITIZEN', 'OPERATOR', 'TECHNICIAN', 'AUDITOR'])('%s no ve Administración y en /admin ve el aviso de acceso denegado (spec frontend/019, criterio 8)', async role => {
    const router = renderAt('/admin/categories', role)

    expect(await heading('Acceso denegado')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/admin/categories')
    expect(tabs()).not.toContain('/admin')
  })

  it.each<[Role, string]>([
    ['CITIZEN', '/admin/technicians'], ['OPERATOR', '/admin/technicians'], ['TECHNICIAN', '/admin/technicians'],
    ['CITIZEN', '/admin/staff'], ['OPERATOR', '/admin/staff'], ['TECHNICIAN', '/admin/staff'], ['AUDITOR', '/admin/staff'],
  ])('%s ve el aviso de acceso denegado en %s (specs frontend/016, criterio 8, frontend/017, criterio 9, y frontend/019, criterio 8)', async (role, path) => {
    const router = renderAt(path, role)

    expect(await heading('Acceso denegado')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe(path)
  })

  it.each<Role>(['CITIZEN', 'OPERATOR', 'TECHNICIAN', 'AUDITOR'])('%s ve el aviso de acceso denegado en /admin/priority-suggestions y vuelve a su inicio con "Ir a mi área" (spec lifecycle/012, criterio 28, y frontend/019, criterio 8)', async role => {
    const router = renderAt('/admin/priority-suggestions', role)

    expect(await heading('Acceso denegado')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/admin/priority-suggestions')
    await userEvent.click(screen.getByRole('button', { name: 'Ir a mi área' }))
    const home = { CITIZEN: ['Mis incidencias', '/incidents'], OPERATOR: ['Panel', '/panel'], TECHNICIAN: ['Panel', '/panel'], AUDITOR: ['Auditoría', '/audit-logs'] } as const
    expect(await heading(home[role as keyof typeof home][0])).toBeInTheDocument()
    expect(router.state.location.pathname).toBe(home[role as keyof typeof home][1])
  })

  it.each<Role>(['CITIZEN', 'OPERATOR', 'TECHNICIAN', 'AUDITOR'])('%s ve el aviso de acceso denegado en /admin/auto-close-deadlines, sin pedir los plazos, y vuelve a su inicio con "Ir a mi área" (spec lifecycle/017, criterio 29)', async role => {
    let asked = 0
    server.use(http.get('*/api/v1/auto-close-deadlines', () => {
      asked++
      return HttpResponse.json({ defaultDays: 7, deadlines: [] })
    }))
    const router = renderAt('/admin/auto-close-deadlines', role)

    expect(await heading('Acceso denegado')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/admin/auto-close-deadlines')
    expect(asked).toBe(0)
    await userEvent.click(screen.getByRole('button', { name: 'Ir a mi área' }))
    const home = { CITIZEN: ['Mis incidencias', '/incidents'], OPERATOR: ['Panel', '/panel'], TECHNICIAN: ['Panel', '/panel'], AUDITOR: ['Auditoría', '/audit-logs'] } as const
    expect(await heading(home[role as keyof typeof home][0])).toBeInTheDocument()
    expect(router.state.location.pathname).toBe(home[role as keyof typeof home][1])
  })

  it.each<Role>(['CITIZEN', 'OPERATOR', 'TECHNICIAN', 'AUDITOR'])('%s ve el aviso de acceso denegado en /admin/teams y vuelve a su inicio con "Ir a mi área" (spec frontend/020, criterio 2)', async role => {
    const router = renderAt('/admin/teams', role)

    expect(await heading('Acceso denegado')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/admin/teams')
    await userEvent.click(screen.getByRole('button', { name: 'Ir a mi área' }))
    const home = { CITIZEN: ['Mis incidencias', '/incidents'], OPERATOR: ['Panel', '/panel'], TECHNICIAN: ['Panel', '/panel'], AUDITOR: ['Auditoría', '/audit-logs'] } as const
    expect(await heading(home[role as keyof typeof home][0])).toBeInTheDocument()
    expect(router.state.location.pathname).toBe(home[role as keyof typeof home][1])
  })

  it.each<Role>(['CITIZEN', 'OPERATOR', 'TECHNICIAN'])('%s ve el aviso de acceso denegado en /audit-panel, sin pedir nada al servicio de auditoría (spec frontend/022, criterio 3)', async role => {
    let asked = 0
    server.use(http.get('*/audit/api/*', () => {
      asked++
      return HttpResponse.json({ items: [] })
    }))
    const router = renderAt('/audit-panel', role)

    expect(await heading('Acceso denegado')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/audit-panel')
    expect(asked).toBe(0)
  })

  it('el ciudadano llega a Nueva desde la navegación y solo marca esa sección', async () => {
    const router = renderAt('/', 'CITIZEN')
    await heading('Mis incidencias')
    const nav = screen.getByRole('navigation', { name: 'Navegación principal' })
    const link = within(nav).getByRole('link', { name: 'Nueva' })
    await act(() => link.click())

    expect(await heading('Nueva incidencia')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/incidents/new')
    expect(nav.querySelectorAll('[aria-current="page"]')).toHaveLength(1)
    expect(link).toHaveAttribute('aria-current', 'page')
  })

  it.each<Role>(['OPERATOR', 'TECHNICIAN', 'ADMIN', 'AUDITOR'])('%s recibe acceso denegado en la ruta de alta', async role => {
    const router = renderAt('/incidents/new', role)
    expect(await heading('Acceso denegado')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/incidents/new')
    expect(screen.getByRole('button', { name: 'Ir a mi área' })).toBeInTheDocument()
    expect(screen.queryByRole('link', { name: 'Nueva' })).not.toBeInTheDocument()
  })

  it('abre el menú por teclado y Escape devuelve el foco al botón', async () => {
    const user = userEvent.setup()
    renderAt('/', 'CITIZEN')
    await heading('Mis incidencias')
    const menu = await screen.findByRole('button', { name: 'Menú de navegación' })
    expect(menu).toHaveAttribute('aria-expanded', 'false')

    await user.tab()
    expect(screen.getByRole('link', { name: 'Saltar al contenido' })).toHaveFocus()
    await user.tab()
    expect(menu).toHaveFocus()
    await user.keyboard('{Enter}')
    expect(menu).toHaveAttribute('aria-expanded', 'true')

    await user.tab()
    expect(screen.getByRole('link', { name: 'Mis incidencias' })).toHaveFocus()
    await user.keyboard('{Escape}')
    expect(menu).toHaveAttribute('aria-expanded', 'false')
    expect(menu).toHaveFocus()
  })

  it('cierra el menú al ir a otro destino aunque se vuelva atrás', async () => {
    const user = userEvent.setup()
    const router = renderAt('/', 'CITIZEN')
    await heading('Mis incidencias')
    const menu = await screen.findByRole('button', { name: 'Menú de navegación' })
    await user.click(menu)
    expect(menu).toHaveAttribute('aria-expanded', 'true')
    await user.click(screen.getByRole('link', { name: 'Nueva' }))

    expect(await heading('Nueva incidencia')).toBeInTheDocument()
    expect(menu).toHaveAttribute('aria-expanded', 'false')
    await act(() => router.navigate(-1))
    expect(await heading('Mis incidencias')).toBeInTheDocument()
    expect(menu).toHaveAttribute('aria-expanded', 'false')
  })

  it('el detalle no atribuye una sección de origen que no conoce', async () => {
    server.use(http.get('*/api/v1/incidents/128', () => HttpResponse.json({ code: 'INCIDENT_NOT_FOUND' }, { status: 404 })))
    renderAt('/incidents/128', 'OPERATOR')
    await heading('Incidencia 128')
    const nav = screen.getByRole('navigation', { name: 'Navegación principal' })
    expect(nav.querySelector('[aria-current]')).toBeNull()
  })

  it('una ruta que su rol no puede ver muestra el aviso, con su cabecera, y "Ir a mi área" lleva a su inicio sin cerrar la sesión (spec frontend/019, criterio 8)', async () => {
    const router = renderAt('/inbox', 'CITIZEN')

    expect(await heading('Acceso denegado')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/inbox')
    expect(tabs()).toEqual(['/incidents', '/incidents/new', '/notifications', '/profile'])
    expect(screen.getByRole('status')).toHaveTextContent('No tienes permiso para ver esta página')
    expect(screen.queryByText(/Bandeja/)).not.toBeInTheDocument()

    await userEvent.click(screen.getByRole('button', { name: 'Ir a mi área' }))

    expect(await heading('Mis incidencias')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/incidents')
  })

  it('el aviso de acceso denegado lleva el foco a su título y su botón es de tamaño táctil (spec frontend/019, criterio 9)', async () => {
    renderAt('/admin/staff', 'AUDITOR')

    const title = await heading('Acceso denegado')
    await waitFor(() => expect(title).toHaveFocus())
    expect(screen.getByRole('status')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Ir a mi área' })).toHaveClass('up-button')
  })

  it.each(['/incidents/new', '/incidents/42'])('el auditor no puede abrir %s (spec frontend/019, criterio 12)', async path => {
    renderAt(path, 'AUDITOR')

    expect(await heading('Acceso denegado')).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: 'Ir a mi área' }))
    expect(await heading('Auditoría')).toBeInTheDocument()
  })

  it('una ruta que no existe lleva al inicio', async () => {
    const router = renderAt('/no-existe', 'OPERATOR')

    expect(await heading('Panel')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/panel')
  })

  it.each(protectedRoutes.map(route => [route.path, route.screen, route.roles[0]] as const))(
    '%s se abre directamente y muestra "%s"', async (path, screenName, role) => {
      if (path === '/incidents/:id') {
        server.use(http.get('*/api/v1/incidents/128', () => HttpResponse.json({ code: 'INCIDENT_NOT_FOUND' }, { status: 404 })))
      }
      if (path === '/audit-panel') {
        server.use(http.get('*/audit/api/v1/audit-events', () => HttpResponse.json({ items: [] })))
      }
      renderAt(path.replace(':id', '128'), role)

      expect(await heading(path === '/incidents/:id' ? 'Incidencia 128' : screenName)).toBeInTheDocument()
      if (path === '/incidents/:id') expect(await screen.findByText('No se ha encontrado la incidencia.')).toBeInTheDocument()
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

describe('sesión caducada (spec frontend/019, criterio 6)', () => {
  it('el operador vuelve a la bandeja con sus filtros después de entrar otra vez', async () => {
    const router = renderAt('/inbox?statuses=VALIDATED&priority=HIGH', 'OPERATOR')
    await heading('Bandeja')
    server.use(http.get('*/api/v1/categories', () => HttpResponse.json({ status: 401, code: 'UNAUTHENTICATED' }, { status: 401 })))

    // when: una petición responde 401
    await act(async () => { await apiFetch('/api/v1/categories').catch(() => undefined) })
    expect(await screen.findByRole('status')).toHaveTextContent('Tu sesión ha caducado. Vuelve a entrar.')
    server.resetHandlers()

    // and: vuelve a entrar
    const user = userEvent.setup()
    await user.type(screen.getByLabelText('Correo electrónico'), users.OPERATOR.email)
    await user.type(screen.getByLabelText('Contraseña'), PASSWORD)
    await user.click(screen.getByRole('button', { name: 'Entrar' }))

    // then
    expect(await heading('Bandeja')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/inbox')
    expect(router.state.location.search).toBe('?statuses=VALIDATED&priority=HIGH')
  })

  it('el auditor vuelve a la historia con sus filtros después de entrar otra vez (spec frontend/022, criterio 28)', async () => {
    const search = '?incidentUuid=3f6c2b9e-8a41-4d0e-9c57-1f2a6b7d8e90&type=INCIDENT_STARTED'
    server.use(http.get('*/audit/api/v1/audit-events', () => HttpResponse.json({ status: 401, code: 'UNAUTHENTICATED' }, { status: 401 })))
    const router = renderAt(`/audit-panel${search}`, 'AUDITOR')
    expect(await heading('Entrar')).toBeInTheDocument()
    expect(screen.getByRole('status')).toHaveTextContent('Tu sesión ha caducado. Vuelve a entrar.')
    server.resetHandlers()
    server.use(http.get('*/audit/api/v1/audit-events', () => HttpResponse.json({ items: [] })))

    const user = userEvent.setup()
    await user.type(screen.getByLabelText('Correo electrónico'), users.AUDITOR.email)
    await user.type(screen.getByLabelText('Contraseña'), PASSWORD)
    await user.click(screen.getByRole('button', { name: 'Entrar' }))

    expect(await heading('Panel de auditoría')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/audit-panel')
    expect(router.state.location.search).toBe(search)
  })
})

describe('número de avisos sin leer en la campana (spec frontend/010)', () => {
  const unreadCountIs = (unreadCount: number) =>
    server.use(http.get('*/api/v1/notifications/unread-count', () => HttpResponse.json({ unreadCount })))
  const nav = () => within(screen.getByRole('navigation', { name: 'Navegación principal' }))
  const homeOf: Record<Role, string> = { CITIZEN: 'Mis incidencias', OPERATOR: 'Bandeja', TECHNICIAN: 'Bandeja', ADMIN: 'Administración', AUDITOR: 'Auditoría' }

  it.each<Role>(['CITIZEN', 'OPERATOR', 'TECHNICIAN', 'ADMIN', 'AUDITOR'])('%s con 3 sin leer ve "3" y el enlace se anuncia como "Avisos, 3 sin leer" (criterio 1)', async role => {
    unreadCountIs(3)
    renderAt('/', role)
    await heading(homeOf[role])

    const link = await nav().findByRole('link', { name: 'Avisos, 3 sin leer' })
    expect(link).toHaveTextContent(/^3$/)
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

    expect(nav().getByRole('link', { name: 'Avisos' })).toHaveTextContent(/^$/)
  })

  it('con más de 99 sin leer ve "99+" y el enlace dice el número real (criterio 3)', async () => {
    unreadCountIs(134)
    renderAt('/', 'CITIZEN')
    await heading('Mis incidencias')

    const link = await nav().findByRole('link', { name: 'Avisos, 134 sin leer' })
    expect(link).toHaveTextContent(/^99\+$/)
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
