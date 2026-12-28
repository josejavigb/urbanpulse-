import { screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import type { IncidentPriority, IncidentStatus } from '../../lib/labels'
import { SessionProvider } from '../../session/SessionProvider'
import { useSession } from '../../session/context'
import { renderWithSession } from '../../test/renderWithSession'
import { server, startApiServer } from '../../test/server'
import type { LifecycleAction } from './lifecycleApi'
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

type StaffRole = 'OPERATOR' | 'TECHNICIAN'

// Lo que responde el servidor simulado en available-actions, a propósito en otro orden que el del panel
const ANSWERS: Record<StaffRole, Partial<Record<IncidentStatus, LifecycleAction[]>>> = {
  OPERATOR: {
    REPORTED: ['SET_PRIORITY', 'REQUEST_INFO', 'REJECT', 'VALIDATE'],
    VALIDATED: ['REJECT', 'ASSIGN', 'SET_PRIORITY'],
    ASSIGNED: ['SET_PRIORITY', 'ASSIGN'],
    IN_PROGRESS: ['ASSIGN', 'SET_PRIORITY'],
    RESOLVED: ['SET_PRIORITY', 'REOPEN', 'CLOSE'],
    REOPENED: ['SET_PRIORITY', 'ASSIGN'],
  },
  TECHNICIAN: { ASSIGNED: ['START'], IN_PROGRESS: ['RESOLVE'] },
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

function renderPanel(role: StaffRole, status: IncidentStatus, priority?: IncidentPriority, actions = ANSWERS[role][status] ?? []) {
  const onChanged = vi.fn()
  renderWithSession(<StaffActionPanel incidentId={42} status={status} priority={priority} actions={actions} disabled={false} onChanged={onChanged} />, role)
  return onChanged
}

// Los botones de acción del panel, en orden (sin los de un formulario abierto)
async function actionButtons(): Promise<string[]> {
  await screen.findByRole('heading', { name: 'Acciones del personal' })
  const list = screen.queryByText('No tienes acciones en esta incidencia.') ? null : document.querySelector('.up-lifecycle__actions')
  return list ? within(list as HTMLElement).getAllByRole('button').map(button => button.textContent ?? '') : []
}

describe('StaffActionPanel: pinta las acciones del servidor, en su orden (criterio 1)', () => {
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
    ['TECHNICIAN', 'RESOLVED', []],
    ['TECHNICIAN', 'REOPENED', []],
    ['TECHNICIAN', 'REJECTED', []],
    ['TECHNICIAN', 'CLOSED', []],
  ] as const)('%s en %s', async (role, status, expected) => {
    renderPanel(role, status)

    expect(await actionButtons()).toEqual(expected)
    if (expected.length === 0) expect(screen.getByText('No tienes acciones en esta incidencia.')).toBeInTheDocument()
  })

  it('muestra el rol con texto, sin una línea de ayuda que no aporta', async () => {
    renderPanel('TECHNICIAN', 'ASSIGNED')

    expect(await screen.findByText('Técnico')).toBeInTheDocument()
    expect(screen.queryByText('Solo aparece lo que puedes hacer con este estado.')).not.toBeInTheDocument()
  })

  it('pinta solo lo que recibe, aunque no sea lo habitual en el estado (spec lifecycle/023, criterio 20)', async () => {
    renderPanel('OPERATOR', 'CLOSED', undefined, ['START', 'VALIDATE'])

    expect(await actionButtons()).toEqual(['Validar', 'Empezar'])
  })

  it('al técnico que abre una incidencia empezada por otra persona le dice que no tiene acciones en ella', async () => {
    renderPanel('TECHNICIAN', 'IN_PROGRESS', undefined, [])

    expect(await screen.findByText('No tienes acciones en esta incidencia.')).toBeInTheDocument()
  })

  it('con solo RESOLVE no se pinta: resolver va por la ficha de intervención', async () => {
    function SessionReady() {
      return useSession().user ? <p>sesión lista</p> : null
    }
    renderWithSession(<><StaffActionPanel incidentId={42} status="IN_PROGRESS" actions={['RESOLVE']} disabled={false} onChanged={vi.fn()} />
      <SessionReady /></>, 'TECHNICIAN')

    expect(await screen.findByText('sesión lista')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Acciones del personal' })).not.toBeInTheDocument()
  })

  it('mientras se recargan las acciones los botones están desactivados', async () => {
    renderWithSession(<StaffActionPanel incidentId={42} status="RESOLVED" actions={['CLOSE', 'REOPEN']} disabled onChanged={vi.fn()} />, 'OPERATOR')

    expect(await screen.findByRole('button', { name: 'Cerrar' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'Reabrir' })).toBeDisabled()
  })

  it('si falla /users/me no pinta nada y no rompe (criterio 22)', async () => {
    server.use(http.get('*/api/v1/users/me', () =>
      HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR', requestId: 'req-test' }, { status: 500 })))
    function SessionSettled() {
      return useSession().status === 'loading' ? null : <p>sesión resuelta</p>
    }
    renderWithSession(<><StaffActionPanel incidentId={42} status="ASSIGNED" actions={['START']} disabled={false} onChanged={vi.fn()} />
      <SessionSettled /></>, 'TECHNICIAN')

    expect(await screen.findByText('sesión resuelta')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { name: 'Acciones del personal' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'Empezar' })).not.toBeInTheDocument()
  })

  it('un 403 al empezar muestra el error y no rompe la pantalla (el servidor sigue decidiendo)', async () => {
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

  it.each([
    ['REPORTED', 'Validar', 'Motivo', 'Solo lo ve el personal'],
    ['VALIDATED', 'Asignar a un departamento', 'Motivo', 'Solo lo ve el personal'],
    ['REPORTED', 'Cambiar prioridad', 'Motivo', 'Solo lo ve el personal'],
    ['REPORTED', 'Pedir información', 'Motivo', 'Lo verán todas las personas que la hayan reportado'],
    ['VALIDATED', 'Rechazar', 'Motivo', 'Lo verán todas las personas que la hayan reportado'],
    ['RESOLVED', 'Cerrar', 'Qué has comprobado', 'Lo verán todas las personas que la hayan reportado'],
    ['RESOLVED', 'Reabrir', 'Motivo', 'Lo verán todas las personas que la hayan reportado'],
  ] as const)('en %s, "%s" dice quién leerá lo escrito (spec lifecycle/027, criterio 30)', async (status, label, field, text) => {
    departmentsRespond([{ id: 4, name: 'Limpieza', active: true }])
    renderPanel('OPERATOR', status)

    await userEvent.setup().click(await screen.findByRole('button', { name: label }))

    expect(await screen.findByLabelText(field)).toHaveAccessibleDescription(expect.stringContaining(text))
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
    const panel = (status: IncidentStatus) =>
      <SessionProvider><StaffActionPanel incidentId={42} status={status} actions={ANSWERS.OPERATOR[status]!} disabled={false} onChanged={onChanged} /></SessionProvider>
    const { rerender } = renderWithSession(
      <StaffActionPanel incidentId={42} status="REPORTED" actions={ANSWERS.OPERATOR.REPORTED!} disabled={false} onChanged={onChanged} />, 'OPERATOR')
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

  it('una acción abierta se cierra si deja de venir en la lista, y no vuelve sola al regresar', async () => {
    const panel = (actions: LifecycleAction[]) =>
      <SessionProvider><StaffActionPanel incidentId={42} status="REPORTED" actions={actions} disabled={false} onChanged={vi.fn()} /></SessionProvider>
    const { rerender } = renderWithSession(
      <StaffActionPanel incidentId={42} status="REPORTED" actions={['VALIDATE', 'REJECT']} disabled={false} onChanged={vi.fn()} />, 'OPERATOR')

    await userEvent.setup().click(await screen.findByRole('button', { name: 'Rechazar' }))
    rerender(panel(['VALIDATE']))
    expect(await screen.findByRole('button', { name: 'Validar' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Motivo')).not.toBeInTheDocument()
    rerender(panel(['VALIDATE', 'REJECT']))
    expect(await screen.findByRole('button', { name: 'Rechazar' })).toBeInTheDocument()
    expect(screen.queryByLabelText('Motivo')).not.toBeInTheDocument()
  })
})

describe('StaffActionPanel: "Cerrar" pide qué se ha comprobado (spec lifecycle/027, criterio 27)', () => {
  it('avisa de que no se podrá reabrir, no envía vacío y con texto llama a :close', async () => {
    const calls = actionsRespond()
    const onChanged = renderPanel('OPERATOR', 'RESOLVED')
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Cerrar' }))
    expect(screen.getByText('Al cerrarla ya no se podrá reabrir.')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))
    expect(screen.getByLabelText('Qué has comprobado')).toHaveAttribute('aria-invalid', 'true')
    expect(calls).toHaveLength(0)

    await user.type(screen.getByLabelText('Qué has comprobado'), 'Funciona de noche')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onChanged).toHaveBeenCalledTimes(1))
    expect(calls).toEqual([{ path: '/api/v1/incidents/42:close', body: { reason: 'Funciona de noche' } }])
    expect(screen.getByText('Incidencia cerrada.')).toBeInTheDocument()
  })
})

describe('StaffActionPanel: "Empezar" pide confirmación (decisión 5)', () => {
  it.each([
    ['TECHNICIAN', 'ASSIGNED', 'Empezar', 'start'],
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
    [422, 'INVALID_DEPARTMENT', 'Ese departamento ya no está disponible. Elige otro.'],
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

    // El del departamento se pinta en su campo y el otro en el aviso
    expect(await screen.findByText(text)).toBeInTheDocument()
    if (code === 'INVALID_DEPARTMENT') expect(screen.getByLabelText('Departamento')).toHaveAttribute('aria-invalid', 'true')
    else expect(screen.getByRole('alert')).toHaveTextContent(text)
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

describe('StaffActionPanel: durante un envío (spec lifecycle/023, criterio 25)', () => {
  // La acción queda pendiente hasta que el test la contesta
  function pendingAction(): (status: number) => void {
    let respond: (status: number) => void = () => {}
    server.use(http.post('*/api/v1/incidents/:action', async () => {
      const status = await new Promise<number>(resolve => { respond = resolve })
      return status === 200
        ? HttpResponse.json({ id: 42, status: 'VALIDATED' })
        : HttpResponse.json({ status, code: 'INTERNAL_ERROR', requestId: 'req-test' }, { status })
    }))
    return status => respond(status)
  }

  it.each([
    ['con motivo', 'OPERATOR', 'REPORTED', 'Validar', 'Rechazar', true],
    ['con "¿Seguro?"', 'OPERATOR', 'ASSIGNED', 'Empezar', 'Rechazar', false, ['START', 'REJECT']],
    ['al cerrar', 'OPERATOR', 'RESOLVED', 'Cerrar', 'Reabrir', true],
    ['al cambiar la prioridad', 'OPERATOR', 'REPORTED', 'Cambiar prioridad', 'Rechazar', true],
    ['al asignar', 'OPERATOR', 'VALIDATED', 'Asignar a un departamento', 'Rechazar', true],
  ] as [string, StaffRole, IncidentStatus, string, string, boolean, LifecycleAction[]?][])('regression: %s, los otros botones se desactivan mientras se envía y vuelven si falla', async (_, role, status, label, other, withReason, actions?: LifecycleAction[]) => {
    const reasonLabel = label === 'Cerrar' ? 'Qué has comprobado' : 'Motivo'
    departmentsRespond([{ id: 4, name: 'Limpieza', active: true }])
    const respond = pendingAction()
    renderPanel(role, status, undefined, actions)
    const user = userEvent.setup()
    await user.click(await screen.findByRole('button', { name: label }))
    if (label === 'Cambiar prioridad') await user.selectOptions(screen.getByLabelText('Prioridad'), 'Alta')
    if (label === 'Asignar a un departamento') await user.selectOptions(await screen.findByLabelText('Departamento'), 'Limpieza')
    if (withReason) await user.type(screen.getByLabelText(reasonLabel), 'Mi motivo')

    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(screen.getByRole('button', { name: other })).toBeDisabled()
    expect(screen.getByRole('button', { name: label })).toBeDisabled()
    respond(500)
    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: other })).toBeEnabled()
    if (withReason) expect(screen.getByLabelText(reasonLabel)).toHaveValue('Mi motivo')
  })

  it('regression: si el formulario se cierra por un cambio de estado durante el envío, el panel se desbloquea al responder', async () => {
    const respond = pendingAction()
    const panel = (status: IncidentStatus) =>
      <SessionProvider><StaffActionPanel incidentId={42} status={status} actions={ANSWERS.OPERATOR[status]!} disabled={false} onChanged={vi.fn()} /></SessionProvider>
    const { rerender } = renderWithSession(
      <StaffActionPanel incidentId={42} status="REPORTED" actions={ANSWERS.OPERATOR.REPORTED!} disabled={false} onChanged={vi.fn()} />, 'OPERATOR')
    const user = userEvent.setup()
    await user.click(await screen.findByRole('button', { name: 'Validar' }))
    await user.type(screen.getByLabelText('Motivo'), 'Motivo')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    rerender(panel('VALIDATED'))
    expect(await screen.findByRole('button', { name: 'Rechazar' })).toBeDisabled()
    respond(500)

    await waitFor(() => expect(screen.getByRole('button', { name: 'Rechazar' })).toBeEnabled())
  })
})

describe('StaffActionPanel: otra persona ha cambiado la incidencia (spec lifecycle/023, criterio 26)', () => {
  it.each(['INVALID_STATUS_TRANSITION', 'INCIDENT_LOCKED', 'ASSIGNMENT_CONFLICT', 'INCIDENT_NOT_ACCEPTING_PRIORITY'])(
    'regression: un 409 %s ofrece "Actualizar incidencia", que recarga el detalle y conserva el motivo', async code => {
      actionsRespond({ action: 'validate', status: 409, code })
      const onChanged = renderPanel('OPERATOR', 'REPORTED')
      const user = userEvent.setup()
      await user.click(await screen.findByRole('button', { name: 'Validar' }))
      await user.type(screen.getByLabelText('Motivo'), 'Mi motivo')
      await user.click(screen.getByRole('button', { name: 'Confirmar' }))

      await user.click(within(await screen.findByRole('alert')).getByRole('button', { name: 'Actualizar incidencia' }))

      expect(onChanged).toHaveBeenCalledTimes(1)
      expect(screen.queryByRole('alert')).not.toBeInTheDocument()
      expect(screen.getByLabelText('Motivo')).toHaveValue('Mi motivo')
    })

  it('regression: en el "¿Seguro?" también se puede actualizar', async () => {
    actionsRespond({ action: 'start', status: 409, code: 'INVALID_STATUS_TRANSITION' })
    const onChanged = renderPanel('TECHNICIAN', 'ASSIGNED')
    const user = userEvent.setup()
    await user.click(await screen.findByRole('button', { name: 'Empezar' }))
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await user.click(within(await screen.findByRole('alert')).getByRole('button', { name: 'Actualizar incidencia' }))

    expect(onChanged).toHaveBeenCalledTimes(1)
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(screen.getByText('¿Seguro?')).toBeInTheDocument()
  })

  it('un 409 PRIORITY_UNCHANGED no ofrece actualizar: la incidencia no ha cambiado', async () => {
    actionsRespond({ action: 'validate', status: 409, code: 'PRIORITY_UNCHANGED' })
    renderPanel('OPERATOR', 'REPORTED')
    const user = userEvent.setup()
    await user.click(await screen.findByRole('button', { name: 'Validar' }))
    await user.type(screen.getByLabelText('Motivo'), 'Motivo')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(within(await screen.findByRole('alert')).queryByRole('button')).not.toBeInTheDocument()
  })
})
