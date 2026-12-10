import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { delay, http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import { teamApi } from './teamTestApi'
import type { FakeTeam } from './teamTestApi'

startApiServer()

const AGUA = { id: 1, name: 'Agua y saneamiento', active: true }
const ALUMBRADO = { id: 2, name: 'Alumbrado público', active: true }
const OBRAS = { id: 3, name: 'Obras', active: false }
const ANA = { id: 10, fullName: 'Ana Técnica' }
const LUIS = { id: 11, fullName: 'Luis Técnico' }
const EVA = { id: 12, fullName: 'Eva Técnica' }
const NORTE: FakeTeam = { id: 40, departmentId: 1, name: 'Brigada norte', active: true, memberIds: [11, 10] }
const SUR: FakeTeam = { id: 41, departmentId: 1, name: 'Brigada sur', active: false, memberIds: [] }
const FAROLAS: FakeTeam = { id: 42, departmentId: 2, name: 'Brigada de farolas', active: true, memberIds: [12] }
const TECHNICIANS = { 1: [ANA, LUIS], 2: [EVA] }

function api(overrides: Parameters<typeof teamApi>[0] = {}) {
  return teamApi({ departments: [ALUMBRADO, OBRAS, AGUA], teams: [SUR, NORTE, FAROLAS], technicians: TECHNICIANS, ...overrides })
}

const rows = () => within(screen.getByRole('list', { name: 'Equipos' })).getAllByRole('listitem')
const rowOf = (name: string) => rows().find(row => row.querySelector('strong')?.textContent === name)!
const serverError = () => HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR' }, { status: 500 })

async function open() {
  renderApp('/admin/teams', 'ADMIN')
  await screen.findByRole('list', { name: 'Equipos' })
  return userEvent.setup()
}

describe('Equipos: departamento y lista (spec frontend/020)', () => {
  it('elige el primer departamento activo por nombre y lista sus equipos, activos e inactivos, con sus miembros (criterio 3)', async () => {
    const { requests } = api()
    await open()

    const select = screen.getByLabelText('Departamento') as HTMLSelectElement
    expect(within(select).getAllByRole('option').map(option => option.textContent)).toEqual(['Agua y saneamiento', 'Alumbrado público'])
    expect(select.value).toBe('1')
    expect(requests).toContainEqual({ method: 'GET', path: '/departments/1/teams?includeInactive=true' })
    expect(rows()).toHaveLength(2)
    expect(rowOf('Brigada norte')).toHaveTextContent('Activo')
    expect(rowOf('Brigada norte')).toHaveTextContent('Ana Técnica, Luis Técnico')
    expect(rowOf('Brigada sur')).toHaveTextContent('Inactivo')
    expect(rowOf('Brigada sur')).toHaveTextContent('Sin miembros')
  })

  it('un departamento sin equipos lo dice (criterio 3)', async () => {
    api({ teams: [] })
    renderApp('/admin/teams', 'ADMIN')

    expect(await screen.findByText('Este departamento no tiene equipos.')).toBeInTheDocument()
  })

  it('sin departamentos activos lo explica, sin desplegable ni formulario (criterio 5)', async () => {
    api({ departments: [OBRAS], teams: [] })
    renderApp('/admin/teams', 'ADMIN')

    expect(await screen.findByText('No hay departamentos activos.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Departamento')).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Crear equipo' })).not.toBeInTheDocument()
  })

  it('al cambiar de departamento descarta la respuesta tardía del anterior (criterio 4)', async () => {
    api()
    // La primera lista de Agua y saneamiento tarda: llega después de elegir Alumbrado público
    server.use(http.get('*/api/v1/departments/1/teams', async () => {
      await delay(200)
      return HttpResponse.json([{ id: 40, departmentId: 1, name: 'Brigada norte', active: true, members: [] }])
    }, { once: true }))
    renderApp('/admin/teams', 'ADMIN')
    const user = userEvent.setup()

    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Alumbrado público')

    expect(await screen.findByText('Brigada de farolas')).toBeInTheDocument()
    await new Promise(resolve => setTimeout(resolve, 300))
    expect(screen.queryByText('Brigada norte')).not.toBeInTheDocument()
    expect(rows()).toHaveLength(1)
  })

  it.each([
    ['los departamentos', '*/api/v1/departments'],
    ['los equipos', '*/api/v1/departments/:id/teams'],
  ])('si %s no cargan, muestra el error con "Reintentar", sin datos a medias (criterio 12)', async (_, endpoint) => {
    api()
    server.use(http.get(endpoint, serverError, { once: true }))
    renderApp('/admin/teams', 'ADMIN')
    const user = userEvent.setup()

    expect(await screen.findByText('Ha fallado algo en el servidor.')).toBeInTheDocument()
    expect(screen.queryByRole('list', { name: 'Equipos' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Reintentar' }))

    expect(await screen.findByRole('list', { name: 'Equipos' })).toBeInTheDocument()
    expect(screen.queryByText('Ha fallado algo en el servidor.')).not.toBeInTheDocument()
  })

  it('con un error de red al cargar también ofrece "Reintentar" (criterio 12)', async () => {
    api()
    server.use(http.get('*/api/v1/departments/:id/teams', () => HttpResponse.error(), { once: true }))
    renderApp('/admin/teams', 'ADMIN')

    expect(await screen.findByText('No hay conexión con el servidor.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reintentar' })).toBeInTheDocument()
  })

  it('con un 401 al cargar cierra la sesión y lleva a entrar (criterio 12)', async () => {
    api()
    server.use(http.get('*/api/v1/departments/:id/teams', () => HttpResponse.json({ status: 401, code: 'UNAUTHENTICATED' }, { status: 401 })))
    const router = renderApp('/admin/teams', 'ADMIN')

    expect(await screen.findByText(/Tu sesión ha caducado/)).toBeInTheDocument()
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'))
  })
})
