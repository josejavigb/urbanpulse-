import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import { technicianApi } from './technicianTestApi'

startApiServer()

const AGUA = { id: 1, name: 'Agua y saneamiento', active: true }
const ALUMBRADO = { id: 2, name: 'Alumbrado público', active: true }
const OBRAS = { id: 3, name: 'Obras', active: false }
const ANA = { id: 10, fullName: 'Ana Técnica', email: 'ana@urbanpulse.dev', departmentIds: [2, 1] }
const LUIS = { id: 11, fullName: 'Luis Técnico', email: 'luis@urbanpulse.dev', departmentIds: [] }
const EVA = { id: 12, fullName: 'Eva Técnica', email: 'eva@urbanpulse.dev', departmentIds: [3] }

const rows = () => within(screen.getByRole('list', { name: 'Técnicos' })).getAllByRole('listitem')
const rowOf = (name: string) => rows().find(row => row.textContent?.includes(name))!

async function open() {
  renderApp('/admin/technicians', 'ADMIN')
  await screen.findByRole('list', { name: 'Técnicos' })
  return userEvent.setup()
}

describe('Técnicos (spec frontend/016)', () => {
  it('lista los técnicos con su nombre, su correo y sus departamentos, o "Sin departamento" (criterio 3)', async () => {
    technicianApi({ technicians: [ANA, LUIS], departments: [AGUA, ALUMBRADO] })
    await open()

    expect(rows()).toHaveLength(2)
    expect(within(rowOf('Ana')).getByText('ana@urbanpulse.dev')).toBeInTheDocument()
    expect(within(rowOf('Ana')).getByText('Agua y saneamiento, Alumbrado público')).toBeInTheDocument()
    expect(within(rowOf('Luis')).getByText('Sin departamento')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument()
  })

  it('"Cargar más" añade la página siguiente con pageToken (criterio 3)', async () => {
    const api = technicianApi({ technicians: [ANA, LUIS, EVA], departments: [AGUA, ALUMBRADO], pageSize: 2 })
    const user = await open()
    expect(rows()).toHaveLength(2)

    await user.click(screen.getByRole('button', { name: 'Cargar más' }))

    await waitFor(() => expect(rows()).toHaveLength(3))
    expect(rowOf('Eva')).toBeDefined()
    expect(api.requests.filter(request => request.method === 'GET').map(request => request.path)).toEqual([
      '/users?role=TECHNICIAN&pageSize=20',
      '/users?role=TECHNICIAN&pageSize=20&pageToken=2',
    ])
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument()
  })

  it('el formulario tiene una casilla por departamento activo, con las del técnico marcadas (criterio 4)', async () => {
    technicianApi({ technicians: [ANA], departments: [AGUA, ALUMBRADO, OBRAS] })
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Cambiar departamentos de Ana Técnica' }))

    const group = screen.getByRole('group', { name: 'Departamentos de Ana Técnica' })
    expect(within(group).getAllByRole('checkbox').map(box => box.closest('label')?.textContent)).toEqual(['Agua y saneamiento', 'Alumbrado público'])
    expect(within(group).getByRole('checkbox', { name: 'Agua y saneamiento' })).toBeChecked()
    expect(within(group).getByRole('checkbox', { name: 'Alumbrado público' })).toBeChecked()
    expect(within(group).queryByRole('checkbox', { name: 'Obras' })).not.toBeInTheDocument()
  })

  it('al abrir el formulario vuelve a pedir los departamentos activos, para no quitar uno reactivado (criterio 4)', async () => {
    const api = technicianApi({ technicians: [ANA, EVA], departments: [AGUA, ALUMBRADO, OBRAS], pageSize: 1 })
    const user = await open()
    // Otro ADMIN reactiva Obras después de cargar la pantalla; Eva, que está en él, llega con "Cargar más"
    api.state.departments[2].active = true
    await user.click(screen.getByRole('button', { name: 'Cargar más' }))
    await waitFor(() => expect(within(rowOf('Eva')).getByText('Obras')).toBeInTheDocument())

    await user.click(screen.getByRole('button', { name: 'Cambiar departamentos de Eva Técnica' }))
    const group = screen.getByRole('group', { name: 'Departamentos de Eva Técnica' })
    expect(await within(group).findByRole('checkbox', { name: 'Obras' })).toBeChecked()
    await user.click(within(group).getByRole('checkbox', { name: 'Agua y saneamiento' }))
    await user.click(screen.getByRole('button', { name: 'Guardar' }))

    expect(await screen.findByText('Departamentos de Eva Técnica guardados.')).toBeInTheDocument()
    expect(api.requests).toContainEqual({ method: 'PUT', path: '/users/12/departments', body: { departmentIds: [1, 3] } })
  })

  it('guarda los marcados, muestra lo que devuelve la API y avisa (criterio 5)', async () => {
    const api = technicianApi({ technicians: [LUIS], departments: [AGUA, ALUMBRADO] })
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Cambiar departamentos de Luis Técnico' }))
    await user.click(screen.getByRole('checkbox', { name: 'Alumbrado público' }))
    await user.click(screen.getByRole('button', { name: 'Guardar' }))

    expect(await screen.findByText('Departamentos de Luis Técnico guardados.')).toBeInTheDocument()
    expect(api.requests).toContainEqual({ method: 'PUT', path: '/users/11/departments', body: { departmentIds: [2] } })
    expect(within(rowOf('Luis')).getByText('Alumbrado público')).toBeInTheDocument()
    expect(screen.queryByRole('group')).not.toBeInTheDocument()
  })

  it('con todas las casillas desmarcadas lo deja sin departamentos (criterio 5)', async () => {
    const api = technicianApi({ technicians: [ANA], departments: [AGUA, ALUMBRADO] })
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Cambiar departamentos de Ana Técnica' }))
    await user.click(screen.getByRole('checkbox', { name: 'Agua y saneamiento' }))
    await user.click(screen.getByRole('checkbox', { name: 'Alumbrado público' }))
    await user.click(screen.getByRole('button', { name: 'Guardar' }))

    expect(await screen.findByText('Departamentos de Ana Técnica guardados.')).toBeInTheDocument()
    expect(api.requests).toContainEqual({ method: 'PUT', path: '/users/10/departments', body: { departmentIds: [] } })
    expect(within(rowOf('Ana')).getByText('Sin departamento')).toBeInTheDocument()
  })

  it('"Cancelar" cierra el formulario sin guardar', async () => {
    const api = technicianApi({ technicians: [ANA], departments: [AGUA, ALUMBRADO] })
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Cambiar departamentos de Ana Técnica' }))
    await user.click(screen.getByRole('checkbox', { name: 'Agua y saneamiento' }))
    await user.click(screen.getByRole('button', { name: 'Cancelar' }))

    expect(screen.queryByRole('group')).not.toBeInTheDocument()
    expect(api.requests.some(request => request.method === 'PUT')).toBe(false)
    expect(within(rowOf('Ana')).getByText('Agua y saneamiento, Alumbrado público')).toBeInTheDocument()
  })

  it('con 422 INVALID_DEPARTMENT muestra el error junto al formulario, conserva lo marcado y actualiza los activos (criterio 6)', async () => {
    const api = technicianApi({ technicians: [LUIS], departments: [AGUA, ALUMBRADO] })
    const user = await open()
    await user.click(screen.getByRole('button', { name: 'Cambiar departamentos de Luis Técnico' }))
    await user.click(screen.getByRole('checkbox', { name: 'Agua y saneamiento' }))
    await user.click(screen.getByRole('checkbox', { name: 'Alumbrado público' }))
    // Otro ADMIN da de baja Alumbrado público mientras tanto
    api.state.departments[1].active = false

    await user.click(screen.getByRole('button', { name: 'Guardar' }))

    const group = screen.getByRole('group', { name: 'Departamentos de Luis Técnico' })
    expect(await screen.findByText('Alguno de los departamentos ya no está activo.')).toBeInTheDocument()
    await waitFor(() => expect(within(group).queryByRole('checkbox', { name: 'Alumbrado público' })).not.toBeInTheDocument())
    expect(within(group).getByRole('checkbox', { name: 'Agua y saneamiento' })).toBeChecked()

    await user.click(screen.getByRole('button', { name: 'Guardar' }))

    expect(await screen.findByText('Departamentos de Luis Técnico guardados.')).toBeInTheDocument()
    expect(api.requests.filter(request => request.method === 'PUT').map(request => request.body))
      .toEqual([{ departmentIds: [1, 2] }, { departmentIds: [1] }])
  })

  it.each([
    ['404 USER_NOT_FOUND', 'Ese técnico ya no existe.', []],
    ['422 USER_NOT_TECHNICIAN', 'Esa persona ya no es técnica.', [ANA.id]],
  ])('con %s lo explica y vuelve a cargar la lista (criterio 6)', async (_, message, notTechnicians) => {
    const api = technicianApi({ technicians: [ANA, LUIS], departments: [AGUA, ALUMBRADO], notTechnicians })
    const user = await open()
    await user.click(screen.getByRole('button', { name: 'Cambiar departamentos de Ana Técnica' }))
    // Ana deja de estar en la lista: se ha borrado o ya no es técnica
    api.state.technicians = api.state.technicians.filter(technician => technician.id !== ANA.id)

    await user.click(screen.getByRole('button', { name: 'Guardar' }))

    expect(await screen.findByText(message)).toBeInTheDocument()
    await waitFor(() => expect(rows()).toHaveLength(1))
    expect(rowOf('Luis')).toBeDefined()
    expect(api.requests.filter(request => request.method === 'GET')).toHaveLength(2)
  })

  it.each([
    ['la lista', '*/api/v1/users'],
    ['los departamentos', '*/api/v1/departments'],
  ])('si %s no carga, muestra el error con "Reintentar" (criterio 7)', async (_, endpoint) => {
    technicianApi({ technicians: [ANA], departments: [AGUA, ALUMBRADO] })
    server.use(http.get(endpoint, () => HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR' }, { status: 500 }), { once: true }))
    renderApp('/admin/technicians', 'ADMIN')
    const user = userEvent.setup()

    expect(await screen.findByText('Ha fallado algo en el servidor.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Reintentar' }))

    expect(await screen.findByRole('list', { name: 'Técnicos' })).toBeInTheDocument()
    expect(screen.queryByText('Ha fallado algo en el servidor.')).not.toBeInTheDocument()
  })

  it('con un error de red al cargar también ofrece "Reintentar" (criterio 7)', async () => {
    technicianApi({ technicians: [ANA], departments: [AGUA] })
    server.use(http.get('*/api/v1/users', () => HttpResponse.error(), { once: true }))
    renderApp('/admin/technicians', 'ADMIN')

    expect(await screen.findByText('No hay conexión con el servidor.')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Reintentar' })).toBeInTheDocument()
  })
})
