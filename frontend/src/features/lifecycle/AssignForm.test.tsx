import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { renderWithSession } from '../../test/renderWithSession'
import { server, startApiServer } from '../../test/server'
import { AssignForm } from './AssignForm'

startApiServer()

const DEPARTMENTS = [{ id: 3, name: 'Alumbrado público', active: true }, { id: 4, name: 'Limpieza', active: true }]
const TECHNICIANS: Record<string, unknown[]> = {
  3: [{ id: 9, fullName: 'Ana Pérez' }, { id: 10, fullName: 'Luis Gómez' }],
  4: [{ id: 11, fullName: 'Marta Ruiz' }],
}
const TEAMS: Record<string, unknown[]> = {
  3: [{ id: 5, departmentId: 3, name: 'Cuadrilla norte', active: true, members: [{ id: 9, fullName: 'Ana Pérez' }] }],
  4: [],
}

type Call = { path: string; body: unknown }

// Técnicos y equipos de cada departamento, y las rutas que se piden
function directoryRespond(): string[] {
  const requested: string[] = []
  server.use(
    http.get('*/api/v1/departments', () => HttpResponse.json(DEPARTMENTS)),
    http.get('*/api/v1/departments/:id/technicians', ({ params, request }) => {
      requested.push(new URL(request.url).pathname + new URL(request.url).search)
      return HttpResponse.json(TECHNICIANS[String(params.id)] ?? [])
    }),
    http.get('*/api/v1/departments/:id/teams', ({ params, request }) => {
      requested.push(new URL(request.url).pathname + new URL(request.url).search)
      return HttpResponse.json(TEAMS[String(params.id)] ?? [])
    }),
  )
  return requested
}

function assignRespond(failing?: { status: number; code: string }): Call[] {
  const calls: Call[] = []
  server.use(http.post('*/api/v1/incidents/:action', async ({ request }) => {
    calls.push({ path: new URL(request.url).pathname, body: JSON.parse(await request.text()) })
    return failing
      ? HttpResponse.json({ status: failing.status, code: failing.code, requestId: 'req-test', errors: [] }, { status: failing.status })
      : HttpResponse.json({ id: 42, status: 'ASSIGNED' })
  }))
  return calls
}

function renderForm(inProgress = false) {
  const onDone = vi.fn()
  renderWithSession(<AssignForm title="Asignar" incidentId={42} inProgress={inProgress} onCancel={vi.fn()} onDone={onDone} />, 'OPERATOR')
  return onDone
}

function optionsOf(label: string): string[] {
  return within(screen.getByLabelText(label)).getAllByRole('option').map(option => option.textContent ?? '')
}

let requested: string[]
beforeEach(() => { requested = directoryRespond() })

describe('AssignForm: técnico o equipo del departamento (spec lifecycle/015)', () => {
  it('al elegir departamento pide sus técnicos y equipos, con "Cualquiera del departamento" por defecto (criterio 24)', async () => {
    renderForm()
    const user = userEvent.setup()

    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Alumbrado público')

    expect(await screen.findByLabelText('Técnico (opcional)')).toHaveValue('')
    expect(optionsOf('Técnico (opcional)')).toEqual(['Cualquiera del departamento', 'Ana Pérez', 'Luis Gómez'])
    expect(await screen.findByLabelText('Equipo (opcional)')).toHaveValue('')
    expect(optionsOf('Equipo (opcional)')).toEqual(['Cualquiera del departamento', 'Cuadrilla norte'])
    expect(requested).toEqual(expect.arrayContaining(['/api/v1/departments/3/technicians', '/api/v1/departments/3/teams']))
  })

  it('al cambiar de departamento borra la elección y carga la lista nueva (criterio 24)', async () => {
    renderForm()
    const user = userEvent.setup()
    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Alumbrado público')
    await user.selectOptions(await screen.findByLabelText('Técnico (opcional)'), 'Ana Pérez')

    await user.selectOptions(screen.getByLabelText('Departamento'), 'Limpieza')

    await waitFor(() => expect(optionsOf('Técnico (opcional)')).toEqual(['Cualquiera del departamento', 'Marta Ruiz']))
    expect(screen.getByLabelText('Técnico (opcional)')).toHaveValue('')
  })

  it('con técnico envía technicianId, y sin elegir no lo envía (criterio 25)', async () => {
    const calls = assignRespond()
    const onDone = renderForm()
    const user = userEvent.setup()
    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Alumbrado público')
    await user.selectOptions(await screen.findByLabelText('Técnico (opcional)'), 'Luis Gómez')
    await user.type(screen.getByLabelText('Motivo'), 'Es su zona')

    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onDone).toHaveBeenCalled())
    expect(calls).toEqual([{ path: '/api/v1/incidents/42:assign', body: { departmentId: 3, technicianId: 10, reason: 'Es su zona' } }])
  })

  it('con "Cualquiera del departamento" no envía technicianId ni teamId (criterio 25)', async () => {
    const calls = assignRespond()
    const onDone = renderForm()
    const user = userEvent.setup()
    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Alumbrado público')
    await screen.findByLabelText('Técnico (opcional)')
    await user.type(screen.getByLabelText('Motivo'), 'Es suya')

    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onDone).toHaveBeenCalled())
    expect(calls[0].body).toEqual({ departmentId: 3, reason: 'Es suya' })
  })

  it('con equipo envía teamId, y elegir uno vacía el otro (parte B)', async () => {
    const calls = assignRespond()
    const onDone = renderForm()
    const user = userEvent.setup()
    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Alumbrado público')
    await user.selectOptions(await screen.findByLabelText('Técnico (opcional)'), 'Ana Pérez')

    await user.selectOptions(await screen.findByLabelText('Equipo (opcional)'), 'Cuadrilla norte')
    expect(screen.getByLabelText('Técnico (opcional)')).toHaveValue('')
    await user.type(screen.getByLabelText('Motivo'), 'Para la cuadrilla')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onDone).toHaveBeenCalled())
    expect(calls[0].body).toEqual({ departmentId: 3, teamId: 5, reason: 'Para la cuadrilla' })
  })

  it('elegir técnico vacía el equipo (parte B)', async () => {
    renderForm()
    const user = userEvent.setup()
    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Alumbrado público')
    await user.selectOptions(await screen.findByLabelText('Equipo (opcional)'), 'Cuadrilla norte')

    await user.selectOptions(screen.getByLabelText('Técnico (opcional)'), 'Ana Pérez')

    expect(screen.getByLabelText('Equipo (opcional)')).toHaveValue('')
  })

  it.each([
    ['INVALID_TECHNICIAN', 'Técnico (opcional)', 'Ana Pérez', 'Ese técnico ya no es del departamento. Elige otro.'],
    ['INVALID_TEAM', 'Equipo (opcional)', 'Cuadrilla norte', 'Ese equipo ya no está disponible. Elige otro.'],
  ])('un 422 %s pone el error en su campo y el formulario sigue abierto (criterio 26)', async (code, label, option, text) => {
    assignRespond({ status: 422, code })
    const onDone = renderForm()
    const user = userEvent.setup()
    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Alumbrado público')
    await user.selectOptions(await screen.findByLabelText(label), option)
    await user.type(screen.getByLabelText('Motivo'), 'Motivo')

    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    // El campo vuelve con la lista recargada (spec lifecycle/023, criterio 27)
    await waitFor(() => expect(screen.getByLabelText(label)).toHaveAttribute('aria-invalid', 'true'))
    expect(screen.getByText(text)).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Confirmar' })).toBeInTheDocument()
    expect(onDone).not.toHaveBeenCalled()
  })

  it('si falla la carga de técnicos y equipos lo avisa y se puede asignar solo al departamento (criterio 27)', async () => {
    server.use(
      http.get('*/api/v1/departments/:id/technicians', () => HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR', requestId: 'r' }, { status: 500 })),
      http.get('*/api/v1/departments/:id/teams', () => HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR', requestId: 'r' }, { status: 500 })),
    )
    const calls = assignRespond()
    const onDone = renderForm()
    const user = userEvent.setup()
    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Alumbrado público')

    expect(await screen.findByText('No se han podido cargar los técnicos. Puedes asignarla al departamento.')).toBeInTheDocument()
    expect(await screen.findByText('No se han podido cargar los equipos. Puedes asignarla al departamento.')).toBeInTheDocument()
    await user.type(screen.getByLabelText('Motivo'), 'Motivo')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onDone).toHaveBeenCalled())
    expect(calls[0].body).toEqual({ departmentId: 3, reason: 'Motivo' })
  })

  it('un departamento sin técnicos ni equipos lo dice en el campo (criterio 27)', async () => {
    server.use(http.get('*/api/v1/departments/:id/technicians', () => HttpResponse.json([])))
    renderForm()
    const user = userEvent.setup()

    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Limpieza')

    expect(await screen.findByText('Este departamento no tiene técnicos.')).toBeInTheDocument()
    expect(await screen.findByText('Este departamento no tiene equipos activos.')).toBeInTheDocument()
    expect(screen.queryByLabelText('Técnico (opcional)')).not.toBeInTheDocument()
  })

  it('sin departamento elegido no pide técnicos ni equipos', async () => {
    renderForm()

    await screen.findByLabelText('Departamento')

    expect(screen.queryByLabelText('Técnico (opcional)')).not.toBeInTheDocument()
    expect(requested).toEqual([])
  })
})

describe('AssignForm: reasignar una incidencia en curso (spec lifecycle/018)', () => {
  const NOTICE = 'La incidencia está en curso. Al reasignarla vuelve a «asignada» y quien la había empezado deja de poder resolverla.'

  it('en curso avisa antes del botón de enviar, asociado al formulario, y el motivo sigue siendo obligatorio (criterio 22)', async () => {
    const calls = assignRespond()
    renderForm(true)
    const user = userEvent.setup()

    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Alumbrado público')
    const notice = screen.getByText(NOTICE)
    const form = notice.closest('form')
    expect(form).toHaveAttribute('aria-describedby', notice.id)
    expect(notice.compareDocumentPosition(screen.getByRole('button', { name: 'Confirmar' })) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()

    await user.click(screen.getByRole('button', { name: 'Confirmar' }))
    expect(screen.getByText('Escribe el motivo.')).toBeInTheDocument()
    expect(calls).toHaveLength(0)
  })

  it('fuera de curso no muestra el aviso', async () => {
    renderForm()

    await screen.findByLabelText('Departamento')
    expect(screen.queryByText(NOTICE)).not.toBeInTheDocument()
    expect(document.querySelector('form')).not.toHaveAttribute('aria-describedby')
  })
})

describe('AssignForm: el servidor rechaza lo elegido (spec lifecycle/023, criterio 27)', () => {
  type Answer = () => Response | Promise<Response>
  const problem = (status: number, code: string) => HttpResponse.json({ status, code, requestId: 'req-test' }, { status })

  // Rechaza el primer :assign con el code pedido y acepta los siguientes
  function rejectFirst(code: string, afterReject: () => void = () => {}): unknown[] {
    const bodies: unknown[] = []
    server.use(http.post('*/api/v1/incidents/:action', async ({ request }) => {
      bodies.push(await request.json())
      if (bodies.length > 1) return HttpResponse.json({ id: 42, status: 'ASSIGNED' })
      afterReject()
      return problem(422, code)
    }))
    return bodies
  }

  async function submitWith(label: string, option: string) {
    const user = userEvent.setup()
    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Alumbrado público')
    await user.selectOptions(await screen.findByLabelText(label), option)
    await user.type(screen.getByLabelText('Motivo'), 'Mi motivo')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))
    return user
  }

  it.each([
    ['INVALID_TECHNICIAN', 'Técnico (opcional)', 'Ana Pérez', 'Luis Gómez', { technicianId: 10 }, 'Ese técnico ya no es del departamento. Elige otro.'],
    ['INVALID_TEAM', 'Equipo (opcional)', 'Cuadrilla norte', 'Cuadrilla sur', { teamId: 6 }, 'Ese equipo ya no está disponible. Elige otro.'],
  ])('regression: con %s vacía la elección, pide las listas otra vez y conserva el motivo', async (code, label, option, fresh, designee, text) => {
    const bodies = rejectFirst(code, () => server.use(
      http.get('*/api/v1/departments/3/technicians', () => {
        requested.push('technicians otra vez')
        return HttpResponse.json([{ id: 10, fullName: 'Luis Gómez' }])
      }),
      http.get('*/api/v1/departments/3/teams', () => {
        requested.push('teams otra vez')
        return HttpResponse.json([{ id: 6, departmentId: 3, name: 'Cuadrilla sur', active: true, members: [] }])
      }),
    ))
    const onDone = renderForm()

    const user = await submitWith(label, option)

    await waitFor(() => expect(optionsOf(label)).toEqual(['Cualquiera del departamento', fresh]))
    expect(requested).toEqual(expect.arrayContaining(['technicians otra vez', 'teams otra vez']))
    expect(screen.getByLabelText(label)).toHaveValue('')
    expect(screen.getByText(text)).toBeInTheDocument()
    expect(screen.getByLabelText('Motivo')).toHaveValue('Mi motivo')

    await user.selectOptions(screen.getByLabelText(label), fresh)
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))
    await waitFor(() => expect(onDone).toHaveBeenCalled())
    expect(bodies[1]).toEqual({ departmentId: 3, ...designee, reason: 'Mi motivo' })
  })

  it.each<[string, Answer]>([
    ['llega vacía', () => HttpResponse.json([])],
    ['está cargando', () => new Promise<Response>(() => {})],
    ['falla', () => problem(500, 'INTERNAL_ERROR')],
  ])('regression: el error del técnico se sigue viendo si la lista nueva %s', async (_, answer) => {
    let repeated = false
    rejectFirst('INVALID_TECHNICIAN', () => server.use(http.get('*/api/v1/departments/3/technicians', () => {
      repeated = true
      return answer()
    })))
    renderForm()

    await submitWith('Técnico (opcional)', 'Ana Pérez')

    await waitFor(() => expect(repeated).toBe(true))
    await waitFor(() => expect(screen.getByText('Ese técnico ya no es del departamento. Elige otro.')).toBeInTheDocument())
    // El técnico rechazado no se puede volver a elegir mientras llega la lista nueva
    expect(screen.queryByRole('option', { name: 'Ana Pérez' })).not.toBeInTheDocument()
    expect(screen.getByLabelText('Motivo')).toHaveValue('Mi motivo')
  })

  it('regression: con INVALID_DEPARTMENT vacía la elección, pide los departamentos otra vez y lo dice en su campo', async () => {
    let release: () => void = () => {}
    const bodies = rejectFirst('INVALID_DEPARTMENT', () => server.use(http.get('*/api/v1/departments', async () => {
      await new Promise<void>(resolve => { release = resolve })
      return HttpResponse.json([DEPARTMENTS[1]])
    })))
    const onDone = renderForm()

    const user = await submitWith('Técnico (opcional)', 'Ana Pérez')

    expect(await screen.findByText('Ese departamento ya no está disponible. Elige otro.')).toBeInTheDocument()
    expect(screen.getByLabelText('Departamento')).toHaveValue('')
    expect(screen.getByLabelText('Departamento')).toHaveAttribute('aria-invalid', 'true')
    expect(screen.queryByLabelText('Técnico (opcional)')).not.toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    // Mientras llega la lista nueva sigue la antigua y el motivo no se pierde
    expect(screen.getByLabelText('Motivo')).toHaveValue('Mi motivo')
    await waitFor(() => { release(); expect(optionsOf('Departamento')).toEqual(['Elige un departamento', 'Limpieza']) })

    await user.selectOptions(screen.getByLabelText('Departamento'), 'Limpieza')
    await user.selectOptions(await screen.findByLabelText('Técnico (opcional)'), 'Marta Ruiz')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))
    await waitFor(() => expect(onDone).toHaveBeenCalled())
    expect(bodies[1]).toEqual({ departmentId: 4, technicianId: 11, reason: 'Mi motivo' })
  })

  it.each<[string, Answer, string]>([
    ['llega vacía', () => HttpResponse.json([]), 'No hay departamentos activos.'],
    ['falla', () => problem(500, 'INTERNAL_ERROR'), 'No se han podido actualizar los departamentos.'],
  ])('regression: si la recarga de departamentos %s, lo dice sin perder el motivo', async (_, answer, text) => {
    rejectFirst('INVALID_DEPARTMENT', () => server.use(http.get('*/api/v1/departments', answer)))
    renderForm()

    await submitWith('Técnico (opcional)', 'Ana Pérez')

    expect(await screen.findByText(text)).toBeInTheDocument()
    expect(screen.getByText('Ese departamento ya no está disponible. Elige otro.')).toBeInTheDocument()
    expect(screen.getByLabelText('Motivo')).toHaveValue('Mi motivo')
  })
})
