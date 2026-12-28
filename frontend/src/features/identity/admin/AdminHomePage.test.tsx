import { act, screen } from '@testing-library/react'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'

startApiServer()

describe('Inicio de administración (spec frontend/008, criterio 1)', () => {
  it('lleva a Departamentos, Categorías, Cuentas de personal (spec frontend/017, criterio 1), Técnicos (spec frontend/016, criterio 3) y Auditoría, ya en /audit-logs (spec frontend/019, criterio 4)', async () => {
    const router = renderApp('/admin', 'ADMIN')
    await screen.findByRole('heading', { level: 1, name: 'Administración' })

    const links = ['Departamentos', 'Categorías', 'Cuentas de personal', 'Técnicos', 'Auditoría'].map(name => screen.getByRole('link', { name: new RegExp(`^${name}`) }))
    expect(links.map(link => link.getAttribute('href'))).toEqual(['/admin/departments', '/admin/categories', '/admin/staff', '/admin/technicians', '/audit-logs'])

    await act(() => links[0].click())
    expect(router.state.location.pathname).toBe('/admin/departments')
  })

  it('lleva a Panel de auditoría, después de Auditoría (spec frontend/022, criterio 2)', async () => {
    server.use(http.get('*/audit/api/v1/audit-events', () => HttpResponse.json({ items: [] })))
    const router = renderApp('/admin', 'ADMIN')
    await screen.findByRole('heading', { level: 1, name: 'Administración' })

    const link = screen.getByRole('link', { name: /^Panel de auditoría/ })
    expect(link).toHaveAttribute('href', '/audit-panel')
    expect(link).toHaveTextContent('La historia de cada incidencia y los indicadores de trabajo, según el servicio de auditoría.')
    const hrefs = screen.getAllByRole('link').map(item => item.getAttribute('href'))
    expect(hrefs.indexOf('/audit-panel')).toBe(hrefs.indexOf('/audit-logs') + 1)

    await act(() => link.click())
    expect(router.state.location.pathname).toBe('/audit-panel')
    expect(await screen.findByRole('heading', { level: 1, name: 'Panel de auditoría' })).toBeInTheDocument()
  })

  it('lleva a Equipos (spec frontend/020, criterio 1)', async () => {
    server.use(http.get('*/api/v1/departments', () => HttpResponse.json([])))
    const router = renderApp('/admin', 'ADMIN')
    await screen.findByRole('heading', { level: 1, name: 'Administración' })

    const link = screen.getByRole('link', { name: /^Equipos/ })
    expect(link).toHaveAttribute('href', '/admin/teams')
    expect(link).toHaveTextContent('Los técnicos de cada departamento que trabajan juntos.')

    await act(() => link.click())
    expect(router.state.location.pathname).toBe('/admin/teams')
    expect(await screen.findByRole('heading', { level: 1, name: 'Equipos' })).toBeInTheDocument()
  })

  it('lleva a Plazo de cierre (spec lifecycle/017, criterio 29)', async () => {
    server.use(
      http.get('*/api/v1/categories', () => HttpResponse.json([])),
      http.get('*/api/v1/auto-close-deadlines', () => HttpResponse.json({ defaultDays: 7, deadlines: [] })),
    )
    const router = renderApp('/admin', 'ADMIN')
    await screen.findByRole('heading', { level: 1, name: 'Administración' })

    const link = screen.getByRole('link', { name: /^Plazo de cierre/ })
    expect(link).toHaveAttribute('href', '/admin/auto-close-deadlines')

    await act(() => link.click())
    expect(router.state.location.pathname).toBe('/admin/auto-close-deadlines')
    expect(await screen.findByRole('heading', { level: 1, name: 'Plazo de cierre' })).toBeInTheDocument()
  })

  it('lleva a Prioridad sugerida (spec lifecycle/012, criterio 28)', async () => {
    server.use(
      http.get('*/api/v1/categories', () => HttpResponse.json([])),
      http.get('*/api/v1/priority-suggestions', () => HttpResponse.json([])),
    )
    const router = renderApp('/admin', 'ADMIN')
    await screen.findByRole('heading', { level: 1, name: 'Administración' })

    const link = screen.getByRole('link', { name: /^Prioridad sugerida/ })
    expect(link).toHaveAttribute('href', '/admin/priority-suggestions')

    await act(() => link.click())
    expect(router.state.location.pathname).toBe('/admin/priority-suggestions')
    expect(await screen.findByRole('heading', { level: 1, name: 'Prioridad sugerida' })).toBeInTheDocument()
  })

  it.each([
    ['/admin/departments', '*/api/v1/departments'],
    ['/admin/categories', '*/api/v1/categories'],
    ['/admin/audit-logs', '*/api/v1/audit-logs'],
    ['/admin/technicians', '*/api/v1/users'],
    ['/admin/staff', '*/api/v1/users'],
  ])('%s con un 401 al cargar cierra la sesión y lleva a entrar (criterio 15)', async (path, endpoint) => {
    server.use(http.get(endpoint, () => HttpResponse.json({ status: 401, code: 'UNAUTHENTICATED' }, { status: 401 })))
    const router = renderApp(path, 'ADMIN')

    expect(await screen.findByText(/Tu sesión ha caducado/)).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
  })
})
