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

    expect(await screen.findByText(text)).toBeInTheDocument()
    expect(screen.getByLabelText(label)).toHaveAttribute('aria-invalid', 'true')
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
