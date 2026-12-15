import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it } from 'vitest'
import { renderApp } from '../../../test/renderApp'
import { server, startApiServer } from '../../../test/server'
import { staffApi } from './staffTestApi'

startApiServer()

const AGUA = { id: 1, name: 'Agua y saneamiento', active: true }
const ALUMBRADO = { id: 2, name: 'Alumbrado público', active: true }
const OBRAS = { id: 3, name: 'Obras', active: false }
const ANA = { id: 10, fullName: 'Ana Técnica', email: 'ana@urbanpulse.dev', role: 'TECHNICIAN' as const, departmentIds: [2, 1] }
const LUIS = { id: 11, fullName: 'Luis Técnico', email: 'luis@urbanpulse.dev', role: 'TECHNICIAN' as const, departmentIds: [] }
const OLGA = { id: 12, fullName: 'Olga Operadora', email: 'olga@urbanpulse.dev', role: 'OPERATOR' as const, departmentIds: [] }
const ADA = { id: 13, fullName: 'Ada Administradora', email: 'ada@urbanpulse.dev', role: 'ADMIN' as const, departmentIds: [] }

const rows = () => within(screen.getByRole('list', { name: 'Personal' })).getAllByRole('listitem')
const rowOf = (name: string) => rows().find(row => row.textContent?.includes(name))!

async function open() {
  renderApp('/admin/staff', 'ADMIN')
  await screen.findByRole('list', { name: 'Personal' })
  return userEvent.setup()
}

async function fill(user: ReturnType<typeof userEvent.setup>, values: { fullName?: string; email?: string; password?: string; role?: string }) {
  if (values.fullName) await user.type(screen.getByLabelText('Nombre'), values.fullName)
  if (values.email) await user.type(screen.getByLabelText('Correo electrónico'), values.email)
  if (values.password) await user.type(screen.getByLabelText('Contraseña inicial'), values.password)
  if (values.role) await user.selectOptions(screen.getByLabelText('Rol'), values.role)
}

describe('Cuentas de personal (spec frontend/017)', () => {
  it('lista el personal con su nombre, correo y rol, y los departamentos solo en los técnicos (criterio 1)', async () => {
    staffApi({ staff: [ANA, LUIS, OLGA, ADA], departments: [AGUA, ALUMBRADO] })
    await open()

    expect(rows()).toHaveLength(4)
    expect(within(rowOf('Ana')).getByText('ana@urbanpulse.dev')).toBeInTheDocument()
    expect(within(rowOf('Ana')).getByText('Técnico')).toBeInTheDocument()
    expect(within(rowOf('Ana')).getByText('Agua y saneamiento, Alumbrado público')).toBeInTheDocument()
    expect(within(rowOf('Luis')).getByText('Sin departamento')).toBeInTheDocument()
    expect(within(rowOf('Olga')).getByText('Operador')).toBeInTheDocument()
    expect(within(rowOf('Olga')).queryByText('Sin departamento')).not.toBeInTheDocument()
    expect(within(rowOf('Ada')).getByText('Administrador')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Cargar más' })).not.toBeInTheDocument()
  })

  it('"Cargar más" añade la página siguiente con pageToken (criterio 1)', async () => {
    const api = staffApi({ staff: [ANA, LUIS, OLGA], departments: [AGUA], pageSize: 2 })
    const user = await open()

    await user.click(screen.getByRole('button', { name: 'Cargar más' }))

    await waitFor(() => expect(rows()).toHaveLength(3))
    expect(api.requests.filter(request => request.method === 'GET').map(request => request.path))
      .toEqual(['/users?pageSize=20', '/users?pageSize=20&pageToken=2'])
  })

  it.each([
    ['la lista', '*/api/v1/users'],
    ['los departamentos', '*/api/v1/departments'],
  ])('si %s no carga, muestra el error con "Reintentar" (criterio 2)', async (_, endpoint) => {
    staffApi({ staff: [ANA], departments: [AGUA] })
    server.use(http.get(endpoint, () => HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR' }, { status: 500 }), { once: true }))
    renderApp('/admin/staff', 'ADMIN')
    const user = userEvent.setup()

    expect(await screen.findByText('Ha fallado algo en el servidor.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Reintentar' }))

    expect(await screen.findByRole('list', { name: 'Personal' })).toBeInTheDocument()
  })

  it('las casillas de departamentos activos solo salen con Técnico, sin marcar, y la contraseña va oculta (criterios 3 y 10)', async () => {
    staffApi({ departments: [AGUA, ALUMBRADO, OBRAS] })
    const user = await open()
    expect(screen.queryByRole('group', { name: 'Departamentos' })).not.toBeInTheDocument()

    // La contraseña no se ve en pantalla y el navegador no la autocompleta con la del ADMIN (criterio 10)
    expect(screen.getByLabelText('Contraseña inicial')).toHaveAttribute('type', 'password')
    expect(screen.getByLabelText('Contraseña inicial')).toHaveAttribute('autocomplete', 'new-password')

    await user.selectOptions(screen.getByLabelText('Rol'), 'TECHNICIAN')

    const group = screen.getByRole('group', { name: 'Departamentos' })
    expect(within(group).getAllByRole('checkbox').map(box => box.closest('label')?.textContent)).toEqual(['Agua y saneamiento', 'Alumbrado público'])
    expect(within(group).getAllByRole('checkbox').every(box => !(box as HTMLInputElement).checked)).toBe(true)

    await user.selectOptions(screen.getByLabelText('Rol'), 'OPERATOR')
    expect(screen.queryByRole('group', { name: 'Departamentos' })).not.toBeInTheDocument()
  })

  it('crea un técnico con departamentos: envía el alta, avisa, vacía el formulario y lo pone el primero (criterio 4)', async () => {
    const api = staffApi({ staff: [OLGA], departments: [AGUA, ALUMBRADO] })
    const user = await open()

    await fill(user, { fullName: '  Rosa Técnica ', email: 'rosa@urbanpulse.dev', password: 'contrasena-inicial', role: 'TECHNICIAN' })
    await user.click(screen.getByRole('checkbox', { name: 'Alumbrado público' }))
    await user.click(screen.getByRole('button', { name: 'Crear cuenta' }))

    expect(await screen.findByText('Cuenta de Rosa Técnica creada.')).toBeInTheDocument()
    expect(api.requests).toContainEqual({
      method: 'POST', path: '/users',
      body: { fullName: 'Rosa Técnica', email: 'rosa@urbanpulse.dev', password: 'contrasena-inicial', role: 'TECHNICIAN', departmentIds: [2] },
    })
    await waitFor(() => expect(rows()).toHaveLength(2))
    expect(rows()[0]).toHaveTextContent('Rosa Técnica')
    expect(within(rows()[0]).getByText('Alumbrado público')).toBeInTheDocument()
    expect(screen.getByLabelText('Nombre')).toHaveValue('')
    expect(screen.getByLabelText('Contraseña inicial')).toHaveValue('')
    expect(screen.getByLabelText('Rol')).toHaveValue('')
  })

  it('con Operador no envía los departamentos marcados antes (criterio 3)', async () => {
    const api = staffApi({ departments: [AGUA] })
    const user = await open()

    await fill(user, { fullName: 'Pepe', email: 'pepe@urbanpulse.dev', password: 'contrasena-inicial', role: 'TECHNICIAN' })
    await user.click(screen.getByRole('checkbox', { name: 'Agua y saneamiento' }))
    await user.selectOptions(screen.getByLabelText('Rol'), 'OPERATOR')
    await user.click(screen.getByRole('button', { name: 'Crear cuenta' }))

    expect(await screen.findByText('Cuenta de Pepe creada.')).toBeInTheDocument()
    expect(api.requests.find(request => request.method === 'POST')?.body).toMatchObject({ role: 'OPERATOR', departmentIds: [] })
  })

  it('crea un auditor sin departamentos y lo lista con su rol en texto (spec frontend/019, criterio 11)', async () => {
    const api = staffApi({ staff: [OLGA], departments: [AGUA] })
    const user = await open()

    await fill(user, { fullName: 'Lucía', email: 'lucia@urbanpulse.dev', password: 'contrasena-inicial', role: 'AUDITOR' })
    expect(screen.queryByRole('checkbox', { name: 'Agua y saneamiento' })).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Crear cuenta' }))

    expect(await screen.findByText('Cuenta de Lucía creada.')).toBeInTheDocument()
    expect(api.requests.find(request => request.method === 'POST')?.body).toMatchObject({ role: 'AUDITOR', departmentIds: [] })
    await waitFor(() => expect(rows()).toHaveLength(2))
    expect(rowOf('Lucía')).toHaveTextContent('Auditor')
  })

  it('los campos vacíos o no válidos se marcan junto a su campo y no llaman a la API (criterio 5)', async () => {
    const api = staffApi({ departments: [AGUA] })
    const user = await open()

    await fill(user, { email: 'no-es-correo', password: 'corta' })
    await user.click(screen.getByRole('button', { name: 'Crear cuenta' }))

    for (const [label, message] of [
      ['Nombre', 'Escribe el nombre (hasta 100 caracteres).'],
      ['Correo electrónico', 'Escribe un correo válido.'],
      ['Contraseña inicial', 'La contraseña necesita entre 8 y 72 caracteres (las tildes y la ñ cuentan doble).'],
      ['Rol', 'Elige un rol.'],
    ]) {
      const field = screen.getByLabelText(label)
      expect(field).toHaveAttribute('aria-invalid', 'true')
      expect(document.getElementById(field.getAttribute('aria-describedby')!)).toHaveTextContent(message)
    }
    expect(api.requests.some(request => request.method === 'POST')).toBe(false)
  })

  it('con un correo que ya tiene cuenta lo dice junto al correo y conserva lo escrito (criterio 6)', async () => {
    staffApi({ staff: [OLGA], departments: [AGUA] })
    const user = await open()

    await fill(user, { fullName: 'Otra Olga', email: 'OLGA@urbanpulse.dev', password: 'contrasena-inicial', role: 'OPERATOR' })
    await user.click(screen.getByRole('button', { name: 'Crear cuenta' }))

    const email = screen.getByLabelText('Correo electrónico')
    await waitFor(() => expect(email).toHaveAttribute('aria-invalid', 'true'))
    expect(document.getElementById(email.getAttribute('aria-describedby')!)).toHaveTextContent('Ya hay una cuenta con este correo.')
    expect(email).toHaveValue('OLGA@urbanpulse.dev')
    expect(screen.getByLabelText('Nombre')).toHaveValue('Otra Olga')
  })

  it('reparte un 422 VALIDATION_ERROR por sus campos con nuestros textos (criterio 6)', async () => {
    staffApi({ departments: [AGUA] })
    server.use(http.post('*/api/v1/users', () => HttpResponse.json({
      status: 422, code: 'VALIDATION_ERROR', errors: [{ field: 'password', message: 'texto del servidor' }, { field: 'departmentIds[0]', message: 'otro' }],
    }, { status: 422 })))
    const user = await open()

    await fill(user, { fullName: 'Rosa', email: 'rosa@urbanpulse.dev', password: 'contrasena-inicial', role: 'TECHNICIAN' })
    await user.click(screen.getByRole('button', { name: 'Crear cuenta' }))

    const password = screen.getByLabelText('Contraseña inicial')
    await waitFor(() => expect(password).toHaveAttribute('aria-invalid', 'true'))
    expect(screen.getByText('Revisa los departamentos marcados.')).toBeInTheDocument()
    expect(screen.queryByText('texto del servidor')).not.toBeInTheDocument()
    expect(password).toHaveValue('contrasena-inicial')
  })

  it('con un departamento dado de baja lo dice junto a las casillas, actualiza los activos y no lo vuelve a enviar (criterio 7)', async () => {
    const api = staffApi({ departments: [AGUA, ALUMBRADO] })
    const user = await open()
    await fill(user, { fullName: 'Rosa', email: 'rosa@urbanpulse.dev', password: 'contrasena-inicial', role: 'TECHNICIAN' })
    await user.click(screen.getByRole('checkbox', { name: 'Agua y saneamiento' }))
    await user.click(screen.getByRole('checkbox', { name: 'Alumbrado público' }))
    // Otro ADMIN da de baja Alumbrado público mientras tanto
    api.state.departments[1].active = false

    await user.click(screen.getByRole('button', { name: 'Crear cuenta' }))

    const group = screen.getByRole('group', { name: 'Departamentos' })
    expect(await within(group).findByText(/Alguno de los departamentos ya no está activo/)).toBeInTheDocument()
    await waitFor(() => expect(within(group).queryByRole('checkbox', { name: 'Alumbrado público' })).not.toBeInTheDocument())
    expect(within(group).getByRole('checkbox', { name: 'Agua y saneamiento' })).toBeChecked()
    expect(screen.getByLabelText('Nombre')).toHaveValue('Rosa')

    await user.click(screen.getByRole('button', { name: 'Crear cuenta' }))

    expect(await screen.findByText('Cuenta de Rosa creada.')).toBeInTheDocument()
    expect(api.requests.filter(request => request.method === 'POST').map(request => (request.body as { departmentIds: number[] }).departmentIds))
      .toEqual([[1, 2], [1]])
  })

  it('con un error de red o 5xx al crear lo dice junto al formulario y conserva lo escrito (criterio 8)', async () => {
    staffApi({ departments: [AGUA] })
    server.use(http.post('*/api/v1/users', () => HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR' }, { status: 500 })))
    const user = await open()

    await fill(user, { fullName: 'Rosa', email: 'rosa@urbanpulse.dev', password: 'contrasena-inicial', role: 'OPERATOR' })
    await user.click(screen.getByRole('button', { name: 'Crear cuenta' }))

    expect(await screen.findByText('Ha fallado algo en el servidor.')).toBeInTheDocument()
    expect(screen.getByLabelText('Correo electrónico')).toHaveValue('rosa@urbanpulse.dev')
    expect(screen.getByLabelText('Rol')).toHaveValue('OPERATOR')
  })
})
