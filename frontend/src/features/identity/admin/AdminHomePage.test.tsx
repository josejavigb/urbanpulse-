import { act, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { startApiServer } from '../../../test/server'

startApiServer()

describe('Inicio de administración (spec frontend/008, criterio 1)', () => {
  it('lleva a Departamentos, Categorías y Auditoría', async () => {
    const router = renderApp('/admin', 'ADMIN')
    await screen.findByRole('heading', { level: 1, name: 'Administración' })

    const links = ['Departamentos', 'Categorías', 'Auditoría'].map(name => screen.getByRole('link', { name: new RegExp(`^${name}`) }))
    expect(links.map(link => link.getAttribute('href'))).toEqual(['/admin/departments', '/admin/categories', '/admin/audit-logs'])

    await act(() => links[0].click())
    expect(router.state.location.pathname).toBe('/admin/departments')
  })
})
