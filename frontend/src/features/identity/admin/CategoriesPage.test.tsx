import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import { catalogApi } from './catalogTestApi'

startApiServer()

const AGUA = { id: 1, name: 'Agua', active: true }
const LUZ = { id: 2, name: 'Alumbrado', active: true }
const OBRAS = { id: 3, name: 'Obras', active: false }
const FUGAS = { id: 10, name: 'Fugas', departmentId: 1, active: true }
const FAROLAS = { id: 11, name: 'Farolas', departmentId: 2, active: false }
const rows = () => within(screen.getByRole('list', { name: 'Categorías' })).getAllByRole('listitem')
const rowOf = (name: string) => rows().find(row => row.querySelector('strong')?.textContent === name)!
const optionsOf = (select: HTMLElement) => within(select).getAllByRole('option').map(option => option.textContent)

async function open() {
  renderApp('/admin/categories', 'ADMIN')
  await screen.findByRole('list', { name: 'Categorías' })
}

describe('Categorías (spec frontend/008)', () => {
  it('lista también las inactivas, con el nombre de su departamento (criterio 7)', async () => {
    catalogApi({ departments: [AGUA, LUZ, OBRAS], categories: [FUGAS, FAROLAS] })
    await open()

    expect(rows().map(row => row.querySelector('strong')?.textContent)).toEqual(['Farolas', 'Fugas'])
    expect(within(rowOf('Fugas')).getByText('Agua')).toBeInTheDocument()
    expect(within(rowOf('Fugas')).getByText('Activa')).toBeInTheDocument()
    expect(within(rowOf('Farolas')).getByText('Alumbrado')).toBeInTheDocument()
    expect(within(rowOf('Farolas')).getByText('Inactiva')).toBeInTheDocument()
  })

  it('crea una categoría eligiendo solo entre departamentos activos (criterio 8)', async () => {
    const api = catalogApi({ departments: [AGUA, LUZ, OBRAS], categories: [FUGAS] })
    await open()
    const user = userEvent.setup()

    expect(optionsOf(screen.getByLabelText('Departamento'))).toEqual(['Elige un departamento', 'Agua', 'Alumbrado'])
    await user.type(screen.getByLabelText('Nombre'), 'Baches')
    await user.selectOptions(screen.getByLabelText('Departamento'), 'Alumbrado')
    await user.click(screen.getByRole('button', { name: 'Crear categoría' }))

    expect(await screen.findByText('«Baches» creada.')).toBeInTheDocument()
    expect(api.requests).toContainEqual({ method: 'POST', path: '/categories', body: { name: 'Baches', departmentId: 2 } })
    await waitFor(() => expect(rows()).toHaveLength(2))
  })

  it('sin departamento no llama a la API', async () => {
    const api = catalogApi({ departments: [AGUA] })
    await open()
    const user = userEvent.setup()

    await user.type(screen.getByLabelText('Nombre'), 'Baches')
    await user.click(screen.getByRole('button', { name: 'Crear categoría' }))

    expect(await screen.findByText('Elige un departamento.')).toBeInTheDocument()
    expect(api.requests).toHaveLength(0)
  })

  it('avisa del nombre repetido y del departamento que ya no está activo (criterio 8)', async () => {
    const api = catalogApi({ departments: [AGUA, LUZ], categories: [FUGAS] })
    await open()
    const user = userEvent.setup()

    await user.type(screen.getByLabelText('Nombre'), 'fugas')
    await user.selectOptions(screen.getByLabelText('Departamento'), 'Agua')
    await user.click(screen.getByRole('button', { name: 'Crear categoría' }))
    expect(await screen.findByText('Ya hay una categoría con ese nombre.')).toBeInTheDocument()

    api.state.departments[1].active = false
    await user.clear(screen.getByLabelText('Nombre'))
    await user.type(screen.getByLabelText('Nombre'), 'Farolas')
    await user.selectOptions(screen.getByLabelText('Departamento'), 'Alumbrado')
    await user.click(screen.getByRole('button', { name: 'Crear categoría' }))
    expect(await screen.findByText('Elige un departamento activo.')).toBeInTheDocument()
    expect(screen.getByLabelText('Nombre')).toHaveValue('Farolas')
  })

  it('cambia el departamento enviando solo lo que cambia (criterio 9)', async () => {
    const api = catalogApi({ departments: [AGUA, LUZ], categories: [FUGAS] })
    await open()
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'Editar Fugas' }))
    await user.selectOptions(within(rowOf('Fugas')).getByLabelText('Departamento'), 'Alumbrado')
    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Guardar' }))

    expect(await screen.findByText('«Fugas» guardada.')).toBeInTheDocument()
    expect(api.requests).toEqual([{ method: 'PATCH', path: '/categories/10', body: { departmentId: 2 } }])
    await waitFor(() => expect(within(rowOf('Fugas')).getByText('Alumbrado')).toBeInTheDocument())
  })

  it('al editar, ofrece también su departamento actual aunque esté inactivo', async () => {
    catalogApi({ departments: [AGUA, OBRAS], categories: [{ ...FUGAS, departmentId: 3 }] })
    await open()

    await userEvent.setup().click(screen.getByRole('button', { name: 'Editar Fugas' }))

    const select = within(rowOf('Fugas')).getByLabelText('Departamento')
    expect(optionsOf(select)).toEqual(['Elige un departamento', 'Agua', 'Obras (inactivo)'])
    expect(select).toHaveValue('3')
  })

  it('da de baja con confirmación y reactiva sin ella (criterio 9)', async () => {
    const api = catalogApi({ departments: [AGUA, LUZ], categories: [FUGAS, FAROLAS] })
    await open()
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'Dar de baja Fugas' }))
    await user.click(within(rowOf('Fugas')).getByRole('button', { name: 'Sí, dar de baja' }))
    expect(await screen.findByText('«Fugas» dada de baja.')).toBeInTheDocument()

    await user.click(screen.getByRole('button', { name: 'Reactivar Farolas' }))
    expect(await screen.findByText('«Farolas» reactivada.')).toBeInTheDocument()
    expect(api.requests.map(request => request.path)).toEqual(['/categories/10:deactivate', '/categories/11:activate'])
  })

  it('si no carga, lo dice y deja reintentar (criterio 15)', async () => {
    catalogApi({ departments: [AGUA], categories: [FUGAS] })
    let failed = false
    server.use(http.get('*/api/v1/categories', () => {
      if (failed) return HttpResponse.json([FUGAS])
      failed = true
      return HttpResponse.error()
    }))
    renderApp('/admin/categories', 'ADMIN')

    expect(await screen.findByRole('alert')).toHaveTextContent('No hay conexión con el servidor.')
    await userEvent.setup().click(screen.getByRole('button', { name: 'Reintentar' }))
    expect(await screen.findByRole('list', { name: 'Categorías' })).toBeInTheDocument()
  })
})
