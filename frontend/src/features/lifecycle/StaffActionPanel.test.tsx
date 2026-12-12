import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { IncidentPriority, IncidentStatus, Role } from '../../lib/labels'
import { SessionProvider } from '../../session/SessionProvider'
import { useSession } from '../../session/context'
import { renderWithSession } from '../../test/renderWithSession'
import { server, startApiServer, users } from '../../test/server'
import { StaffActionPanel } from './StaffActionPanel'

startApiServer()

// "Cambiar prioridad" pide la sugerencia de la incidencia (spec lifecycle/012): por defecto, sin sugerencia
beforeEach(() => {
  server.use(http.get('*/api/v1/incidents/:id/priority-suggestion', () => HttpResponse.json({ incidentId: 42, categoryId: null, suggestedPriority: null })))
})

// Al elegir departamento en "Asignar" se piden sus técnicos y equipos (spec lifecycle/015): por defecto, ninguno
beforeEach(() => {
  server.use(
    http.get('*/api/v1/departments/:id/technicians', () => HttpResponse.json([])),
    http.get('*/api/v1/departments/:id/teams', () => HttpResponse.json([])),
  )
})

// La asignación activa de la incidencia 42 es del departamento 2, uno de los de la técnica de prueba: solo así ve
// "Empezar" (spec lifecycle/010, decisión P-2). Cada test que lo necesite la cambia con server.use.
beforeEach(() => assignmentsRespond([{ id: 8, departmentId: 2, technicianId: null, endedAt: null }]))

// Responde al historial de asignaciones de la incidencia 42 y cuenta cuántas veces se pide
function assignmentsRespond(items: unknown[] | 'error'): { count: number } {
  const calls = { count: 0 }
  server.use(http.get('*/api/v1/incidents/42/assignments', () => {
    calls.count++
    return items === 'error'
      ? HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR', requestId: 'req-test' }, { status: 500 })
      : HttpResponse.json({ items })
  }))
  return calls
}

type Call = { path: string; body: unknown }

// Responde a las acciones de la incidencia 42: bien, o con el ProblemDetail que se pida para una de ellas
function actionsRespond(failing?: { action: string; status: number; code: string; errors?: unknown[] }): Call[] {
  const calls: Call[] = []
  server.use(http.post('*/api/v1/incidents/:action', async ({ request }) => {
    const path = new URL(request.url).pathname
    const text = await request.text()
    calls.push({ path, body: text ? JSON.parse(text) : undefined })
    if (failing && path.endsWith(`:${failing.action}`)) {
      return HttpResponse.json({ status: failing.status, code: failing.code, requestId: 'req-test', errors: failing.errors ?? [] }, { status: failing.status })
    }
    return HttpResponse.json({ id: 42, status: 'VALIDATED' })
  }))
  return calls
}

function departmentsRespond(list: unknown[]) {
  server.use(http.get('*/api/v1/departments', () => HttpResponse.json(list)))
}

function renderPanel(role: Role, status: IncidentStatus, priority?: IncidentPriority) {
  const onChanged = vi.fn()
  renderWithSession(<StaffActionPanel incidentId={42} status={status} priority={priority} onChanged={onChanged} />, role)
  return onChanged
}

// Los botones de acción del panel, en orden (sin los de un formulario abierto), cuando ya se sabe si puede empezar
async function actionButtons(): Promise<string[]> {
  await screen.findByRole('heading', { name: 'Acciones del personal' })
  await waitFor(() => expect(screen.queryByText('Comprobando tu departamento…')).not.toBeInTheDocument())
  const list = screen.queryByText('No hay acciones para este estado.') ? null : document.querySelector('.up-lifecycle__actions')
  return list ? within(list as HTMLElement).getAllByRole('button').map(button => button.textContent ?? '') : []
}

describe('StaffActionPanel: acciones por estado y rol (criterio 1)', () => {
  it.each([
    ['OPERATOR', 'REPORTED', ['Validar', 'Rechazar', 'Pedir información', 'Cambiar prioridad']],
    ['OPERATOR', 'VALIDATED', ['Asignar a un departamento', 'Rechazar', 'Cambiar prioridad']],
    ['OPERATOR', 'ASSIGNED', ['Asignar a un departamento', 'Cambiar prioridad']],
    ['OPERATOR', 'IN_PROGRESS', ['Cambiar prioridad', 'Asignar a un departamento']],
    ['OPERATOR', 'RESOLVED', ['Cerrar', 'Reabrir', 'Cambiar prioridad']],
    ['OPERATOR', 'REOPENED', ['Asignar a un departamento', 'Cambiar prioridad']],
    ['OPERATOR', 'REJECTED', []],
    ['OPERATOR', 'CLOSED', []],
    ['TECHNICIAN', 'REPORTED', []],
    ['TECHNICIAN', 'VALIDATED', []],
    ['TECHNICIAN', 'ASSIGNED', ['Empezar']],
    ['TECHNICIAN', 'IN_PROGRESS', ['Resolver']],
    ['TECHNICIAN', 'RESOLVED', []],
    ['TECHNICIAN', 'REOPENED', []],
    ['TECHNICIAN', 'REJECTED', []],
    ['TECHNICIAN', 'CLOSED', []],
  ] as const)('%s en %s', async (role, status, expected) => {
    renderPanel(role, status)

    expect(await actionButtons()).toEqual(expected)
    if (expected.length === 0) expect(screen.getByText('No hay acciones para este estado.')).toBeInTheDocument()
  })

  it('muestra el rol con texto, sin una línea de ayuda que no aporta', async () => {
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await screen.findByText('Técnico')).toBeInTheDocument()
    expect(screen.queryByText('Solo aparece lo que puedes hacer con este estado.')).not.toBeInTheDocument()
  })

  it.each(['CITIZEN', 'ADMIN'] as const)('%s no ve el panel', async role => {
    // Una sonda en el mismo SessionProvider dice cuándo ya se ha recuperado la sesión
    function SessionReady() {
      return useSession().user ? <p>sesión lista</p> : null
    }
    renderWithSession(<><StaffActionPanel incidentId={42} status="RESOLVED" onChanged={vi.fn()} /><SessionReady /></>, role)

    expect(await screen.findByText('sesión lista')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Acciones del personal' })).not.toBeInTheDocument()
    expect(screen.queryAllByRole('button')).toHaveLength(0)
  })
})

describe('StaffActionPanel: "Empezar" solo en los departamentos del técnico (spec lifecycle/010, decisión P-2)', () => {
  it('un técnico de otro departamento no ve "Empezar" (criterio 19)', async () => {
    assignmentsRespond([{ id: 8, departmentId: 9, technicianId: null, endedAt: null }])
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await actionButtons()).toEqual([])
    expect(screen.getByText('No hay acciones para este estado.')).toBeInTheDocument()
  })

  it('un técnico del departamento ve "Empezar", también si es el segundo de los suyos (criterio 20)', async () => {
    assignmentsRespond([{ id: 8, departmentId: 1, technicianId: null, endedAt: null }])
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await actionButtons()).toEqual(['Empezar'])
  })

  it('un técnico sin departamentos no ve "Empezar" (criterio 21)', async () => {
    server.use(http.get('*/api/v1/users/me', () => HttpResponse.json({ ...users.TECHNICIAN, departments: [] })))
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await actionButtons()).toEqual([])
  })

  it('sin asignación activa no ve "Empezar"', async () => {
    assignmentsRespond([{ id: 8, departmentId: 2, technicianId: null, endedAt: '2026-12-01T10:00:00Z' }])
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await actionButtons()).toEqual([])
  })

  it('mientras carga el departamento no enseña "Empezar"', async () => {
    let release: () => void = () => {}
    const pending = new Promise<void>(resolve => { release = resolve })
    server.use(http.get('*/api/v1/incidents/42/assignments', async () => {
      await pending
      return HttpResponse.json({ items: [{ id: 8, departmentId: 2, technicianId: null, endedAt: null }] })
    }))
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await screen.findByText('Comprobando tu departamento…')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Empezar' })).not.toBeInTheDocument()
    release()
    expect(await screen.findByRole('button', { name: 'Empezar' })).toBeInTheDocument()
  })

  it('si falla la carga del departamento no enseña "Empezar" y el panel se pinta (criterio 22)', async () => {
    assignmentsRespond('error')
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await actionButtons()).toEqual([])
    expect(screen.getByText('Técnico')).toBeInTheDocument()
    expect(await screen.findByText('No se ha podido comprobar tu departamento.')).toBeInTheDocument()
    expect(screen.queryByText('No hay acciones para este estado.')).not.toBeInTheDocument()
  })

  it('tras un fallo al cargar el departamento, "Reintentar" lo vuelve a pedir', async () => {
    assignmentsRespond('error')
    renderPanel('TECHNICIAN', 'ASSIGNED')
    const user = userEvent.setup()
    await screen.findByText('No se ha podido comprobar tu departamento.')

    const assignments = assignmentsRespond([{ id: 8, departmentId: 2, technicianId: null, endedAt: null }])
    await user.click(screen.getByRole('button', { name: 'Reintentar' }))

    expect(await screen.findByRole('button', { name: 'Empezar' })).toBeInTheDocument()
    expect(assignments.count).toBe(1)
    expect(screen.queryByText('No se ha podido comprobar tu departamento.')).not.toBeInTheDocument()
  })

  it('si falla /users/me no pinta nada y no rompe (criterio 22)', async () => {
    server.use(http.get('*/api/v1/users/me', () =>
      HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR', requestId: 'req-test' }, { status: 500 })))
    const assignments = assignmentsRespond([{ id: 8, departmentId: 2, technicianId: null, endedAt: null }])
    function SessionSettled() {
      return useSession().status === 'loading' ? null : <p>sesión resuelta</p>
    }
    renderWithSession(<><StaffActionPanel incidentId={42} status="ASSIGNED" onChanged={vi.fn()} /><SessionSettled /></>, 'TECHNICIAN')

    expect(await screen.findByText('sesión resuelta')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Acciones del personal' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Empezar' })).not.toBeInTheDocument()
    expect(assignments.count).toBe(0)
  })

  it('el operador en ASSIGNED ve sus acciones sin pedir la asignación', async () => {
    const assignments = assignmentsRespond([{ id: 8, departmentId: 9, technicianId: null, endedAt: null }])
    renderPanel('OPERATOR', 'ASSIGNED')

    expect(await actionButtons()).toEqual(['Asignar a un departamento', 'Cambiar prioridad'])
    expect(assignments.count).toBe(0)
  })

  it('el técnico en otro estado no pide la asignación', async () => {
    const assignments = assignmentsRespond([{ id: 8, departmentId: 9, technicianId: 3, endedAt: null }])
    renderPanel('TECHNICIAN', 'IN_PROGRESS')

    expect(await actionButtons()).toEqual(['Resolver'])
    expect(assignments.count).toBe(0)
  })
})

describe('StaffActionPanel: "Empezar" con técnico o equipo designado (spec lifecycle/015, criterio 28 y Q-5)', () => {
  // La técnica de prueba tiene id 3 y los departamentos 2 y 1
  function meRespond(teamIds: number[]) {
    server.use(http.get('*/api/v1/users/me', () => HttpResponse.json({ ...users.TECHNICIAN, teamIds })))
  }

  it('con otro técnico designado no ve "Empezar", aunque sea del departamento', async () => {
    assignmentsRespond([{ id: 8, departmentId: 2, technicianId: null, endedAt: null, designatedTechnicianId: 99, designatedTeamId: null }])
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await actionButtons()).toEqual([])
  })

  it('si el designado es ella y es del departamento, ve "Empezar"', async () => {
    assignmentsRespond([{ id: 8, departmentId: 2, technicianId: null, endedAt: null, designatedTechnicianId: 3, designatedTeamId: null }])
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await actionButtons()).toEqual(['Empezar'])
  })

  it('si es la designada pero ya no es del departamento, no ve "Empezar"', async () => {
    assignmentsRespond([{ id: 8, departmentId: 9, technicianId: null, endedAt: null, designatedTechnicianId: 3, designatedTeamId: null }])
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await actionButtons()).toEqual([])
  })

  it('con un equipo designado lo ve si el equipo está en sus teamIds', async () => {
    meRespond([7, 5])
    assignmentsRespond([{ id: 8, departmentId: 2, technicianId: null, endedAt: null, designatedTechnicianId: null, designatedTeamId: 5 }])
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await actionButtons()).toEqual(['Empezar'])
  })

  it.each([[[]], [[7]]])('con un equipo designado no lo ve un técnico del departamento con teamIds %j', async teamIds => {
    meRespond(teamIds)
    assignmentsRespond([{ id: 8, departmentId: 2, technicianId: null, endedAt: null, designatedTechnicianId: null, designatedTeamId: 5 }])
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await actionButtons()).toEqual([])
  })

  it('si /users/me llega sin teamIds, con un equipo designado no lo ve', async () => {
    server.use(http.get('*/api/v1/users/me', () => HttpResponse.json({ ...users.TECHNICIAN, teamIds: undefined })))
    assignmentsRespond([{ id: 8, departmentId: 2, technicianId: null, endedAt: null, designatedTechnicianId: null, designatedTeamId: 5 }])
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await actionButtons()).toEqual([])
  })

  it('un 403 al empezar muestra el error y no rompe la pantalla (el servidor sigue decidiendo)', async () => {
    assignmentsRespond([{ id: 8, departmentId: 2, technicianId: null, endedAt: null, designatedTechnicianId: 3, designatedTeamId: null }])
    actionsRespond({ action: 'start', status: 403, code: 'FORBIDDEN' })
    renderPanel('TECHNICIAN', 'ASSIGNED')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Empezar' }))
    await user.click(await screen.findByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Acciones del personal' })).toBeInTheDocument()
  })
})

describe('StaffActionPanel: acciones con motivo (criterios 2, 3 y 4)', () => {
  it.each([
    ['OPERATOR', 'REPORTED', 'Validar', 'validate'],
    ['OPERATOR', 'REPORTED', 'Rechazar', 'reject'],
    ['OPERATOR', 'REPORTED', 'Pedir información', 'request-info'],
    ['TECHNICIAN', 'IN_PROGRESS', 'Resolver', 'resolve'],
    ['OPERATOR', 'RESOLVED', 'Reabrir', 'reopen'],
  ] as const)('%s en %s: "%s" no envía sin motivo y con motivo llama a :%s', async (role, status, label, action) => {
    const calls = actionsRespond()
    const onChanged = renderPanel(role, status)
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: label }))
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))
    expect(screen.getByText('Escribe el motivo.')).toBeInTheDocument()
    expect(calls).toHaveLength(0)

    await user.type(screen.getByLabelText('Motivo'), 'Datos completos')
    expect(screen.getByText('15 / 2000')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1))
    expect(calls).toEqual([{ path: `/api/v1/incidents/42:${action}`, body: { reason: 'Datos completos' } }])
    expect(screen.getByRole('status')).toBeInTheDocument()
    expect(screen.queryByLabelText('Motivo')).not.toBeInTheDocument()
  })

  it('al validar bien lo confirma en una región aria-live', async () => {
    actionsRespond()
    renderPanel('OPERATOR', 'REPORTED')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Validar' }))
    await user.type(screen.getByLabelText('Motivo'), 'Datos completos')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByRole('status')).toHaveTextContent('Incidencia validada.')
  })

  it('Cancelar cierra el formulario sin enviar', async () => {
    const calls = actionsRespond()
    renderPanel('OPERATOR', 'REPORTED')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Rechazar' }))
    await user.click(screen.getByRole('button', { name: 'Cancelar' }))

    expect(screen.queryByLabelText('Motivo')).not.toBeInTheDocument()
    expect(calls).toHaveLength(0)
  })

  it.each([
    ['validate', 409, 'INVALID_STATUS_TRANSITION', 'OPERATOR', 'REPORTED', 'Validar', 'Recarga y vuelve a intentarlo.'],
    ['validate', 409, 'INCIDENT_LOCKED', 'OPERATOR', 'REPORTED', 'Validar', 'Recarga y vuelve a intentarlo.'],
    ['validate', 404, 'INCIDENT_NOT_FOUND', 'OPERATOR', 'REPORTED', 'Validar', 'No encontramos la incidencia.'],
    ['resolve', 403, 'FORBIDDEN', 'TECHNICIAN', 'IN_PROGRESS', 'Resolver', 'Solo el técnico que la empezó puede resolverla.'],
    ['reject', 403, 'FORBIDDEN', 'OPERATOR', 'REPORTED', 'Rechazar', 'No tienes permiso.'],
    ['validate', 500, 'ALGO_QUE_NO_CONOCEMOS', 'OPERATOR', 'REPORTED', 'Validar', 'No se ha podido completar.'],
  ] as const)(':%s con %i %s muestra su texto por el code', async (action, status, code, role, incidentStatus, label, text) => {
    actionsRespond({ action, status, code })
    const onChanged = renderPanel(role, incidentStatus)
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: label }))
    await user.type(screen.getByLabelText('Motivo'), 'Motivo')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(onChanged).not.toHaveBeenCalled()
  })

  it('un 422 pone el error del motivo debajo de su campo', async () => {
    actionsRespond({ action: 'validate', status: 422, code: 'VALIDATION_ERROR', errors: [{ field: 'reason', message: 'Demasiado largo' }] })
    renderPanel('OPERATOR', 'REPORTED')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Validar' }))
    await user.type(screen.getByLabelText('Motivo'), 'Motivo')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByText('Demasiado largo')).toBeInTheDocument()
    expect(screen.getByLabelText('Motivo')).toHaveAttribute('aria-invalid', 'true')
  })
})

describe('StaffActionPanel: errores sin campo y cambios de estado', () => {
  it('un 422 con un error que no es de ningún campo lo enseña en el aviso', async () => {
    actionsRespond({ action: 'validate', status: 422, code: 'VALIDATION_ERROR', errors: [{ field: null, message: 'La petición no es válida' }] })
    renderPanel('OPERATOR', 'REPORTED')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Validar' }))
    await user.type(screen.getByLabelText('Motivo'), 'Motivo')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Revisa los campos marcados. La petición no es válida')
  })

  it('una acción abierta se cierra si cambia el estado, y no vuelve sola al regresar', async () => {
    const onChanged = vi.fn()
    const panel = (status: IncidentStatus) => <SessionProvider><StaffActionPanel incidentId={42} status={status} onChanged={onChanged} /></SessionProvider>
    const { rerender } = renderWithSession(<StaffActionPanel incidentId={42} status="REPORTED" onChanged={onChanged} />, 'OPERATOR')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Rechazar' }))
    expect(screen.getByLabelText('Motivo')).toBeInTheDocument()

    rerender(panel('ASSIGNED'))
    expect(await screen.findByRole('button', { name: 'Asignar a un departamento' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Motivo')).not.toBeInTheDocument()

    rerender(panel('REPORTED'))
    expect(await screen.findByRole('button', { name: 'Rechazar' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Motivo')).not.toBeInTheDocument()
  })
})

describe('StaffActionPanel: "Empezar" y "Cerrar" piden confirmación (decisión 5)', () => {
  it.each([
    ['TECHNICIAN', 'ASSIGNED', 'Empezar', 'start'],
    ['OPERATOR', 'RESOLVED', 'Cerrar', 'close'],
  ] as const)('%s en %s: "%s" no llama a la API sin confirmar; al confirmar llama a :%s sin cuerpo', async (role, status, label, action) => {
    const calls = actionsRespond()
    const onChanged = renderPanel(role, status)
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: label }))
    expect(screen.getByText('¿Seguro?')).toBeInTheDocument()
    expect(calls).toHaveLength(0)

    await user.click(screen.getByRole('button', { name: 'Cancelar' }))
    expect(screen.queryByText('¿Seguro?')).not.toBeInTheDocument()
    expect(calls).toHaveLength(0)

    await user.click(screen.getByRole('button', { name: label }))
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1))
    expect(calls).toEqual([{ path: `/api/v1/incidents/42:${action}`, body: undefined }])
  })

  it('un 409 al confirmar muestra el texto de recargar', async () => {
    actionsRespond({ action: 'start', status: 409, code: 'INVALID_STATUS_TRANSITION' })
    const onChanged = renderPanel('TECHNICIAN', 'ASSIGNED')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Empezar' }))
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Recarga y vuelve a intentarlo.')
    expect(onChanged).not.toHaveBeenCalled()
  })
})

describe('StaffActionPanel: asignar a un departamento', () => {
  const DEPARTMENTS = [{ id: 3, name: 'Alumbrado público', active: true }, { id: 4, name: 'Limpieza', active: true }]

  it('lista los departamentos, exige uno y manda departmentId y reason', async () => {
    departmentsRespond(DEPARTMENTS)
    const calls = actionsRespond()
    const onChanged = renderPanel('OPERATOR', 'VALIDATED')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Asignar a un departamento' }))
    const select = await screen.findByLabelText('Departamento')
    expect(within(select).getAllByRole('option').map(option => option.textContent)).toEqual(['Elige un departamento', 'Alumbrado público', 'Limpieza'])

    await user.type(screen.getByLabelText('Motivo'), 'Corresponde al equipo de alumbrado.')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))
    expect(screen.getByText('Elige un departamento.')).toBeInTheDocument()
    expect(calls).toHaveLength(0)

    await user.selectOptions(select, 'Alumbrado público')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1))
    expect(calls).toEqual([{ path: '/api/v1/incidents/42:assign', body: { departmentId: 3, reason: 'Corresponde al equipo de alumbrado.' } }])
    expect(screen.getByRole('status')).toHaveTextContent('Incidencia asignada.')
  })

  it.each([
    [422, 'INVALID_DEPARTMENT', 'Ese departamento ya no está disponible.'],
    [409, 'ASSIGNMENT_CONFLICT', 'No se ha podido asignar.'],
  ] as const)('un %i %s muestra su texto', async (status, code, text) => {
    departmentsRespond(DEPARTMENTS)
    actionsRespond({ action: 'assign', status, code })
    renderPanel('OPERATOR', 'ASSIGNED')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Asignar a un departamento' }))
    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Limpieza')
    await user.type(screen.getByLabelText('Motivo'), 'Motivo')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
  })

  it('en curso reasigna con el aviso, confirma "Incidencia asignada." y recarga el detalle (spec lifecycle/018, criterio 23)', async () => {
    departmentsRespond(DEPARTMENTS)
    const calls = actionsRespond()
    const onChanged = renderPanel('OPERATOR', 'IN_PROGRESS')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Asignar a un departamento' }))
    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Limpieza')
    expect(screen.getByText(/La incidencia está en curso/)).toBeInTheDocument()
    await user.type(screen.getByLabelText('Motivo'), 'El técnico está de baja.')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1))
    expect(calls).toEqual([{ path: '/api/v1/incidents/42:assign', body: { departmentId: 4, reason: 'El técnico está de baja.' } }])
    expect(screen.getByRole('status')).toHaveTextContent('Incidencia asignada.')
  })

  it('en curso, un 409 porque ya la resolvieron muestra el error y deja el formulario abierto (spec lifecycle/018, criterio 23)', async () => {
    departmentsRespond(DEPARTMENTS)
    actionsRespond({ action: 'assign', status: 409, code: 'INVALID_STATUS_TRANSITION' })
    const onChanged = renderPanel('OPERATOR', 'IN_PROGRESS')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Asignar a un departamento' }))
    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Limpieza')
    await user.type(screen.getByLabelText('Motivo'), 'Motivo')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Confirmar' })).toBeEnabled()
    expect(screen.getByLabelText('Departamento')).toHaveValue('4')
    expect(onChanged).not.toHaveBeenCalled()
  })

  it('un 422 con errors[departmentId] pone el error debajo del departamento', async () => {
    departmentsRespond(DEPARTMENTS)
    actionsRespond({ action: 'assign', status: 422, code: 'VALIDATION_ERROR', errors: [{ field: 'departmentId', message: 'El departamento es obligatorio' }] })
    renderPanel('OPERATOR', 'VALIDATED')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Asignar a un departamento' }))
    await user.selectOptions(await screen.findByLabelText('Departamento'), 'Limpieza')
    await user.type(screen.getByLabelText('Motivo'), 'Motivo')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByText('El departamento es obligatorio')).toBeInTheDocument()
    expect(screen.getByLabelText('Departamento')).toHaveAttribute('aria-invalid', 'true')
  })

  it('mientras cargan los departamentos se puede cancelar', async () => {
    server.use(http.get('*/api/v1/departments', () => new Promise(() => {})))
    renderPanel('OPERATOR', 'VALIDATED')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Asignar a un departamento' }))
    expect(await screen.findByText('Cargando departamentos…')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Cancelar' }))

    expect(screen.queryByText('Cargando departamentos…')).not.toBeInTheDocument()
  })

  it('sin departamentos activos lo dice y no deja enviar', async () => {
    departmentsRespond([])
    renderPanel('OPERATOR', 'VALIDATED')

    await userEvent.setup().click(await screen.findByRole('button', { name: 'Asignar a un departamento' }))

    expect(await screen.findByText('No hay departamentos activos.')).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Confirmar' })).not.toBeInTheDocument()
  })

  it('si no se pueden cargar los departamentos, muestra el error por su code', async () => {
    server.use(http.get('*/api/v1/departments', () => HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR' }, { status: 500 })))
    renderPanel('OPERATOR', 'VALIDATED')

    await userEvent.setup().click(await screen.findByRole('button', { name: 'Asignar a un departamento' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Ha fallado algo en el servidor.')
  })
})

describe('StaffActionPanel: cambiar la prioridad', () => {
  it('muestra la actual con texto, exige una y manda priority y reason', async () => {
    const calls = actionsRespond()
    const onChanged = renderPanel('OPERATOR', 'VALIDATED', 'MEDIUM')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Cambiar prioridad' }))
    expect(screen.getByText(/^Prioridad actual:/)).toHaveTextContent('Prioridad actual: Media')

    await user.type(screen.getByLabelText('Motivo'), 'Peligro en la vía')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))
    expect(screen.getByText('Elige la prioridad.')).toBeInTheDocument()
    expect(calls).toHaveLength(0)

    await user.selectOptions(screen.getByLabelText('Prioridad'), 'Urgente')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1))
    expect(calls).toEqual([{ path: '/api/v1/incidents/42:set-priority', body: { priority: 'URGENT', reason: 'Peligro en la vía' } }])
  })

  it('sin prioridad lo dice con texto', async () => {
    renderPanel('OPERATOR', 'REPORTED')

    await userEvent.setup().click(await screen.findByRole('button', { name: 'Cambiar prioridad' }))

    expect(screen.getByText(/^Prioridad actual:/)).toHaveTextContent('Prioridad actual: Sin prioridad')
  })

  it('un 422 con errors[priority] pone el error debajo de la prioridad', async () => {
    actionsRespond({ action: 'set-priority', status: 422, code: 'VALIDATION_ERROR', errors: [{ field: 'priority', message: 'La prioridad es obligatoria' }] })
    renderPanel('OPERATOR', 'REPORTED')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Cambiar prioridad' }))
    await user.selectOptions(screen.getByLabelText('Prioridad'), 'Baja')
    await user.type(screen.getByLabelText('Motivo'), 'Motivo')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByText('La prioridad es obligatoria')).toBeInTheDocument()
    expect(screen.getByLabelText('Prioridad')).toHaveAttribute('aria-invalid', 'true')
  })

  it.each([
    ['PRIORITY_UNCHANGED', 'La incidencia ya tiene esa prioridad.'],
    ['INCIDENT_NOT_ACCEPTING_PRIORITY', 'Esta incidencia ya no admite cambios de prioridad.'],
  ] as const)('un 409 %s muestra su texto', async (code, text) => {
    actionsRespond({ action: 'set-priority', status: 409, code })
    renderPanel('OPERATOR', 'ASSIGNED', 'HIGH')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Cambiar prioridad' }))
    await user.selectOptions(screen.getByLabelText('Prioridad'), 'Alta')
    await user.type(screen.getByLabelText('Motivo'), 'Motivo')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
  })
})
