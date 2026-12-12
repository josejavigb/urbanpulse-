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

  it('si falla la recarga después de un cambio, la lista anterior se queda con el error y "Reintentar" (criterio 12)', async () => {
    api()
    const user = await open()
    server.use(http.get('*/api/v1/departments/:id/teams', serverError, { once: true }))

    await user.type(screen.getByLabelText('Nombre'), 'Brigada este')
    await user.click(screen.getByRole('button', { name: 'Crear equipo' }))

    expect(await screen.findByText('Ha fallado algo en el servidor.')).toBeInTheDocument()
    expect(rowOf('Brigada norte')).toBeDefined()
    await user.click(screen.getByRole('button', { name: 'Reintentar' }))
    await waitFor(() => expect(rowOf('Brigada este')).toBeDefined())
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

describe('Equipos: crear y renombrar (spec frontend/020)', () => {
  it('crea un equipo en el departamento elegido, vuelve a pedir la lista y avisa (criterio 6)', async () => {
    const { requests } = api()
    const user = await open()
    const listed = requests.filter(request => request.path.startsWith('/departments/1/teams?')).length

    await user.type(screen.getByLabelText('Nombre'), '  Brigada este ')
    await user.click(screen.getByRole('button', { name: 'Crear equipo' }))

    expect(await screen.findByText('«Brigada este» creado.')).toBeInTheDocument()
    expect(requests).toContainEqual({ method: 'POST', path: '/departments/1/teams', body: { name: 'Brigada este' } })
    await waitFor(() => expect(rowOf('Brigada este')).toHaveTextContent('Sin miembros'))
    expect(requests.filter(request => request.path.startsWith('/departments/1/teams?')).length).toBe(listed + 1)
    expect(screen.getByLabelText('Nombre')).toHaveValue('')
  })

  it('con un nombre repetido lo dice junto al campo y conserva lo escrito (criterio 6)', async () => {
    api()
    const user = await open()

    await user.type(screen.getByLabelText('Nombre'), 'brigada NORTE')
    await user.click(screen.getByRole('button', { name: 'Crear equipo' }))

    const field = screen.getByLabelText('Nombre')
    expect(await screen.findByText('Ya hay un equipo con ese nombre en este departamento.')).toBeInTheDocument()
    expect(field).toHaveAccessibleDescription(/Ya hay un equipo con ese nombre en este departamento\./)
    expect(field).toHaveValue('brigada NORTE')
  })

  it('con el nombre vacío no envía nada y pide el nombre (criterio 6)', async () => {
    const { requests } = api()
    const user = await open()

    await user.type(screen.getByLabelText('Nombre'), '   ')
    await user.click(screen.getByRole('button', { name: 'Crear equipo' }))

    expect(await screen.findByText('Escribe un nombre.')).toBeInTheDocument()
    expect(requests.some(request => request.method === 'POST')).toBe(false)
  })

  it('renombra un equipo enviando solo el nombre (criterio 7)', async () => {
    const { requests } = api()
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Renombrar Brigada norte' }))
    const field = within(rowOf('Brigada norte')).getByLabelText('Nombre')
    expect(field).toHaveValue('Brigada norte')
    await user.clear(field)
    await user.type(field, 'Brigada centro')
    await user.click(within(rowOf('Brigada norte')).getByRole('button', { name: 'Guardar' }))

    expect(await screen.findByText('«Brigada centro» renombrado.')).toBeInTheDocument()
    expect(requests).toContainEqual({ method: 'PATCH', path: '/teams/40', body: { name: 'Brigada centro' } })
    await waitFor(() => expect(rowOf('Brigada centro')).toBeDefined())
  })

  it('al renombrar con un nombre repetido lo dice junto al campo (criterio 7)', async () => {
    api()
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Renombrar Brigada norte' }))
    const field = within(rowOf('Brigada norte')).getByLabelText('Nombre')
    await user.clear(field)
    await user.type(field, 'Brigada SUR')
    await user.click(within(rowOf('Brigada norte')).getByRole('button', { name: 'Guardar' }))

    expect(await within(rowOf('Brigada norte')).findByText('Ya hay un equipo con ese nombre en este departamento.')).toBeInTheDocument()
    expect(field).toHaveValue('Brigada SUR')
  })

  it.each([
    ['renombrar', 'Renombrar Brigada norte'],
    ['dar de baja', 'Dar de baja Brigada norte'],
  ])('si el equipo ya no existe al %s, lo dice y vuelve a pedir la lista (criterios 7 y 8)', async (_, button) => {
    const { requests, state } = api()
    const user = await open()
    const listed = requests.filter(request => request.path.startsWith('/departments/1/teams?')).length
    // Otro ADMIN lo ha borrado de la base de datos
    state.teams = state.teams.filter(team => team.id !== 40)

    await user.click(screen.getByRole('button', { name: button }))
    if (button.startsWith('Renombrar')) {
      await user.type(within(rowOf('Brigada norte')).getByLabelText('Nombre'), ' 2')
      await user.click(within(rowOf('Brigada norte')).getByRole('button', { name: 'Guardar' }))
    } else {
      await user.click(within(rowOf('Brigada norte')).getByRole('button', { name: 'Sí, dar de baja' }))
    }

    expect(await screen.findByText('Ese equipo ya no existe.')).toBeInTheDocument()
    expect(screen.getByText('Hemos vuelto a cargar la lista.')).toBeInTheDocument()
    await waitFor(() => expect(requests.filter(request => request.path.startsWith('/departments/1/teams?')).length).toBe(listed + 1))
    await waitFor(() => expect(screen.queryByText('Brigada norte')).not.toBeInTheDocument())
  })

  it('sin cambiar el nombre no envía nada (criterio 7)', async () => {
    const { requests } = api()
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Renombrar Brigada norte' }))
    await user.click(within(rowOf('Brigada norte')).getByRole('button', { name: 'Guardar' }))

    await waitFor(() => expect(within(rowOf('Brigada norte')).queryByLabelText('Nombre')).not.toBeInTheDocument())
    expect(requests.some(request => request.method === 'PATCH')).toBe(false)
  })
})

describe('Equipos: baja y reactivación (spec frontend/020)', () => {
  it('"Dar de baja" pide confirmación y el equipo pasa a "Inactivo" con sus miembros (criterio 8)', async () => {
    const { requests } = api()
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Dar de baja Brigada norte' }))
    await user.click(within(rowOf('Brigada norte')).getByRole('button', { name: 'Sí, dar de baja' }))

    expect(await screen.findByText('«Brigada norte» dado de baja.')).toBeInTheDocument()
    expect(requests).toContainEqual({ method: 'POST', path: '/teams/40:deactivate' })
    await waitFor(() => expect(rowOf('Brigada norte')).toHaveTextContent('Inactivo'))
    expect(rowOf('Brigada norte')).toHaveTextContent('Ana Técnica, Luis Técnico')
  })

  it('cancelar la baja no envía nada (criterio 8)', async () => {
    const { requests } = api()
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Dar de baja Brigada norte' }))
    await user.click(within(rowOf('Brigada norte')).getByRole('button', { name: 'Cancelar' }))

    expect(within(rowOf('Brigada norte')).getByRole('button', { name: 'Dar de baja Brigada norte' })).toBeInTheDocument()
    expect(requests.some(request => request.path.includes(':deactivate'))).toBe(false)
  })

  it('"Reactivar" no pide confirmación (criterio 8)', async () => {
    const { requests } = api()
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Reactivar Brigada sur' }))

    expect(await screen.findByText('«Brigada sur» reactivado.')).toBeInTheDocument()
    expect(requests).toContainEqual({ method: 'POST', path: '/teams/41:activate' })
    await waitFor(() => expect(rowOf('Brigada sur')).toHaveTextContent('Activo'))
  })

  it('si su departamento está de baja, lo dice junto al equipo (criterio 8)', async () => {
    api()
    server.use(http.post('*/api/v1/teams/:action', () => HttpResponse.json({ status: 422, code: 'INVALID_DEPARTMENT' }, { status: 422 }), { once: true }))
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Reactivar Brigada sur' }))

    expect(await within(rowOf('Brigada sur')).findByText('No se puede reactivar: su departamento está de baja.')).toBeInTheDocument()
    expect(rowOf('Brigada sur')).toHaveTextContent('Inactivo')
  })
})

describe('Equipos: miembros (spec frontend/020)', () => {
  const openMembers = async (user: ReturnType<typeof userEvent.setup>, team = 'Brigada norte') => {
    await user.click(screen.getByRole('button', { name: `Cambiar miembros de ${team}` }))
    return within(rowOf(team))
  }

  it('al abrir pide el equipo y los técnicos, y marca según el equipo recibido, no según la fila (criterio 9)', async () => {
    const { requests, state } = api()
    const user = await open()
    // Otro ADMIN ha quitado a Luis después de cargar la lista
    state.teams.find(team => team.id === 40)!.memberIds = [10]

    const row = await openMembers(user)

    expect(await row.findByRole('checkbox', { name: 'Ana Técnica' })).toBeChecked()
    expect(row.getByRole('checkbox', { name: 'Luis Técnico' })).not.toBeChecked()
    expect(requests).toContainEqual({ method: 'GET', path: '/teams/40' })
    expect(requests).toContainEqual({ method: 'GET', path: '/departments/1/technicians' })
  })

  it('mientras cargan no se puede guardar (criterio 9)', async () => {
    api()
    server.use(http.get('*/api/v1/departments/:id/technicians', async () => {
      await delay(200)
      return HttpResponse.json([ANA, LUIS])
    }, { once: true }))
    const user = await open()

    const row = await openMembers(user)

    expect(row.queryByRole('button', { name: 'Guardar' })).not.toBeInTheDocument()
    expect(await row.findByRole('button', { name: 'Guardar' })).toBeEnabled()
  })

  it('guarda los marcados, la fila muestra los miembros de la respuesta y avisa (criterio 10)', async () => {
    const { requests } = api()
    const user = await open()

    const row = await openMembers(user)
    await user.click(await row.findByRole('checkbox', { name: 'Luis Técnico' }))
    await user.click(row.getByRole('button', { name: 'Guardar' }))

    expect(await screen.findByText('Miembros de «Brigada norte» guardados.')).toBeInTheDocument()
    expect(requests).toContainEqual({ method: 'PUT', path: '/teams/40/members', body: { memberIds: [10] } })
    expect(rowOf('Brigada norte')).toHaveTextContent('Ana Técnica')
    expect(rowOf('Brigada norte')).not.toHaveTextContent('Luis Técnico')
    expect(within(rowOf('Brigada norte')).queryByRole('checkbox')).not.toBeInTheDocument()
  })

  it('con todas desmarcadas lo deja sin miembros (criterio 10)', async () => {
    const { requests } = api()
    const user = await open()

    const row = await openMembers(user)
    await user.click(await row.findByRole('checkbox', { name: 'Ana Técnica' }))
    await user.click(row.getByRole('checkbox', { name: 'Luis Técnico' }))
    await user.click(row.getByRole('button', { name: 'Guardar' }))

    await waitFor(() => expect(rowOf('Brigada norte')).toHaveTextContent('Sin miembros'))
    expect(requests).toContainEqual({ method: 'PUT', path: '/teams/40/members', body: { memberIds: [] } })
  })

  it('con 422 INVALID_TEAM_MEMBER conserva lo marcado y vuelve a pedir los técnicos (criterio 11)', async () => {
    const { requests } = api()
    server.use(http.put('*/api/v1/teams/:id/members', () => HttpResponse.json({ status: 422, code: 'INVALID_TEAM_MEMBER' }, { status: 422 }), { once: true }))
    const user = await open()

    const row = await openMembers(user)
    await user.click(await row.findByRole('checkbox', { name: 'Luis Técnico' }))
    await user.click(row.getByRole('button', { name: 'Guardar' }))

    expect(await row.findByText('Algún técnico ya no es de este departamento.')).toBeInTheDocument()
    await waitFor(() => expect(requests.filter(request => request.path === '/departments/1/technicians')).toHaveLength(2))
    expect(row.getByRole('checkbox', { name: 'Ana Técnica' })).toBeChecked()
    expect(row.getByRole('checkbox', { name: 'Luis Técnico' })).not.toBeChecked()
  })

  it('si el equipo ya no existe al guardar, lo explica fuera de la fila, que desaparece, y vuelve a pedir la lista (criterio 11)', async () => {
    const { state } = api()
    const user = await open()

    const row = await openMembers(user)
    await user.click(await row.findByRole('checkbox', { name: 'Luis Técnico' }))
    state.teams = state.teams.filter(team => team.id !== 40)
    await user.click(row.getByRole('button', { name: 'Guardar' }))

    await waitFor(() => expect(screen.queryByText('Brigada norte')).not.toBeInTheDocument())
    expect(screen.getByText('Ese equipo ya no existe.')).toBeInTheDocument()
    expect(screen.getByText('Hemos vuelto a cargar la lista.')).toBeInTheDocument()
  })

  it.each([
    ['INVALID_DEPARTMENT', 422, 'El departamento del equipo está de baja.'],
  ])('con %s lo explica y vuelve a pedir la lista (criterio 11)', async (code, status, text) => {
    const { requests } = api()
    server.use(http.put('*/api/v1/teams/:id/members', () => HttpResponse.json({ status, code }, { status }), { once: true }))
    const user = await open()
    const listed = requests.filter(request => request.path.startsWith('/departments/1/teams?')).length

    const row = await openMembers(user)
    await user.click(await row.findByRole('checkbox', { name: 'Luis Técnico' }))
    await user.click(row.getByRole('button', { name: 'Guardar' }))

    expect(await row.findByText(text)).toBeInTheDocument()
    expect(row.getByText('Hemos vuelto a cargar la lista.')).toBeInTheDocument()
    await waitFor(() => expect(requests.filter(request => request.path.startsWith('/departments/1/teams?')).length).toBe(listed + 1))
    expect(row.getByRole('checkbox', { name: 'Luis Técnico' })).not.toBeChecked()
  })

  it('si el formulario no carga, muestra el error con "Reintentar" y no deja guardar (criterio 12)', async () => {
    api()
    server.use(http.get('*/api/v1/departments/:id/technicians', serverError, { once: true }))
    const user = await open()

    const row = await openMembers(user)

    expect(await row.findByText('Ha fallado algo en el servidor.')).toBeInTheDocument()
    expect(row.queryByRole('button', { name: 'Guardar' })).not.toBeInTheDocument()
    await user.click(row.getByRole('button', { name: 'Reintentar' }))
    expect(await row.findByRole('checkbox', { name: 'Ana Técnica' })).toBeChecked()
  })
})
