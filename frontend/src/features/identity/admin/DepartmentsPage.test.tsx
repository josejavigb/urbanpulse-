import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import { catalogApi } from './catalogTestApi'

startApiServer()

const AGUA = { id: 1, name: 'Agua y saneamiento', active: true }
const OBRAS = { id: 2, name: 'Obras', active: false }
const rows = () => within(screen.getByRole('list', { name: 'Departamentos' })).getAllByRole('listitem')
const rowOf = (name: string) => rows().find(row => row.textContent?.includes(name))!

async function open() {
  renderApp('/admin/departments', 'ADMIN')
  await screen.findByRole('list', { name: 'Departamentos' })
}

describe('Departamentos (spec frontend/008)', () => {
  it('lista también los inactivos, con su estado en texto (criterio 3)', async () => {
    catalogApi({ departments: [OBRAS, AGUA] })
    await open()

    expect(rows().map(row => row.querySelector('strong')?.textContent)).toEqual(['Agua y saneamiento', 'Obras'])
    expect(within(rowOf('Agua')).getByText('Activo')).toBeInTheDocument()
    expect(within(rowOf('Obras')).getByText('Inactivo')).toBeInTheDocument()
  })

  it('crea un departamento y avisa (criterio 4)', async () => {
    const api = catalogApi({ departments: [AGUA] })
    await open()
    const user = userEvent.setup()

    await user.type(screen.getByLabelText('Nombre'), '  Parques  ')
    await user.click(screen.getByRole('button', { name: 'Crear departamento' }))

    expect(await screen.findByText('«Parques» creado.')).toBeInTheDocument()
    expect(api.requests).toContainEqual({ method: 'POST', path: '/departments', body: { name: 'Parques' } })
    await waitFor(() => expect(rows()).toHaveLength(2))
    expect(screen.getByLabelText('Nombre')).toHaveValue('')
  })

  it('con un nombre repetido lo dice junto al campo y conserva lo escrito (criterio 4)', async () => {
    catalogApi({ departments: [AGUA] })
    await open()
    const user = userEvent.setup()

    await user.type(screen.getByLabelText('Nombre'), 'agua y saneamiento')
    await user.click(screen.getByRole('button', { name: 'Crear departamento' }))

    expect(await screen.findByText('Ya hay un departamento con ese nombre.')).toBeInTheDocument()
    expect(screen.getByLabelText('Nombre')).toHaveValue('agua y saneamiento')
    expect(screen.getByLabelText('Nombre')).toHaveAttribute('aria-invalid', 'true')
  })

  it('sin nombre no llama a la API', async () => {
    const api = catalogApi({ departments: [AGUA] })
    await open()

    await userEvent.setup().click(screen.getByRole('button', { name: 'Crear departamento' }))

    expect(await screen.findByText('Escribe un nombre.')).toBeInTheDocument()
    expect(api.requests).toHaveLength(0)
  })

  it('renombra un departamento (criterio 5)', async () => {
    const api = catalogApi({ departments: [AGUA] })
    await open()
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'Editar Agua y saneamiento' }))
    const field = within(rowOf('Agua')).getByLabelText('Nombre')
    await user.clear(field)
    await user.type(field, 'Aguas')
    await user.click(within(rowOf('Agua')).getByRole('button', { name: 'Guardar' }))

    expect(await screen.findByText('«Aguas» guardado.')).toBeInTheDocument()
    expect(api.requests).toContainEqual({ method: 'PATCH', path: '/departments/1', body: { name: 'Aguas' } })
    await waitFor(() => expect(rows()[0]).toHaveTextContent('Aguas'))
  })

  it('da de baja con confirmación y reactiva sin ella (criterio 6)', async () => {
    const api = catalogApi({ departments: [AGUA, OBRAS] })
    await open()
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'Dar de baja Agua y saneamiento' }))
    expect(api.requests).toHaveLength(0)
    await user.click(within(rowOf('Agua')).getByRole('button', { name: 'Sí, dar de baja' }))
    expect(await screen.findByText('«Agua y saneamiento» dado de baja.')).toBeInTheDocument()
    await waitFor(() => expect(within(rowOf('Agua')).getByText('Inactivo')).toBeInTheDocument())

    await user.click(screen.getByRole('button', { name: 'Reactivar Obras' }))
    expect(await screen.findByText('«Obras» reactivado.')).toBeInTheDocument()
    expect(api.requests.map(request => request.path)).toEqual(['/departments/1:deactivate', '/departments/2:activate'])
  })

  it('no da de baja un departamento con categorías activas (criterio 6)', async () => {
    catalogApi({ departments: [AGUA], categories: [{ id: 9, name: 'Fugas', departmentId: 1, active: true }] })
    await open()
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'Dar de baja Agua y saneamiento' }))
    await user.click(within(rowOf('Agua')).getByRole('button', { name: 'Sí, dar de baja' }))

    expect(await within(rowOf('Agua')).findByRole('alert')).toHaveTextContent('No se puede dar de baja: tiene categorías activas.')
    expect(within(rowOf('Agua')).getByText('Activo')).toBeInTheDocument()
  })

  it('si no carga, lo dice y deja reintentar (criterio 15)', async () => {
    let calls = 0
    server.use(http.get('*/api/v1/departments', () => {
      calls++
      return calls === 1 ? HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR' }, { status: 500 }) : HttpResponse.json([AGUA])
    }))
    renderApp('/admin/departments', 'ADMIN')

    expect(await screen.findByRole('alert')).toHaveTextContent('Ha fallado algo en el servidor.')
    await userEvent.setup().click(screen.getByRole('button', { name: 'Reintentar' }))
    expect(await screen.findByRole('list', { name: 'Departamentos' })).toBeInTheDocument()
  })
})
