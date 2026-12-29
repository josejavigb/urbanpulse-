import { fireEvent, screen, within } from '@testing-library/react'
import { useState } from 'react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { renderWithSession } from '../../test/renderWithSession'
import { server, startApiServer } from '../../test/server'
import type { LifecycleAction } from './lifecycleApi'
import { ReopenAction } from './ReopenAction'

startApiServer()

// Hace de detalle: tras responder, el servidor ya no devuelve ninguna acción
function Card({ onChanged, offered = ['REOPEN', 'CONFIRM'], disabled = false }: {
  onChanged: () => void; offered?: LifecycleAction[]; disabled?: boolean
}) {
  const [actions, setActions] = useState(offered)
  return <ReopenAction incidentId={42} actions={actions} disabled={disabled} onChanged={() => { setActions([]); onChanged() }} onRefresh={onChanged} />
}

type Reopen = { body: unknown; authorization: string | null }

// :reopen de la incidencia 42, con la respuesta que pida cada test
function reopenResponds(status: number, problem?: Record<string, unknown>): Reopen[] {
  const calls: Reopen[] = []
  server.use(http.post('*/api/v1/incidents/42:reopen', async ({ request }) => {
    calls.push({ body: await request.json(), authorization: request.headers.get('Authorization') })
    return problem
      ? HttpResponse.json({ status, requestId: 'req-test', ...problem }, { status })
      : HttpResponse.json({ id: 42, status: 'REOPENED' })
  }))
  return calls
}

async function openWithReason(reason: string) {
  const user = userEvent.setup()
  await user.click(screen.getByRole('button', { name: 'No, reabrir' }))
  if (reason) await user.type(screen.getByLabelText('Motivo'), reason)
  await user.click(screen.getByRole('button', { name: 'Reabrir incidencia' }))
  return user
}

describe('ReopenAction (spec frontend/002, criterio 7)', () => {
  it('con el motivo vacío no envía y pide el motivo', async () => {
    const calls = reopenResponds(200)
    renderWithSession(<Card onChanged={vi.fn()} />, 'CITIZEN')

    await openWithReason('')

    expect(await screen.findByText('Escribe el motivo.')).toBeInTheDocument()
    expect(screen.getByLabelText('Motivo')).toHaveAttribute('aria-invalid', 'true')
    expect(calls).toHaveLength(0)
  })

  it('el motivo lleva contador y se limita a 2000 caracteres', async () => {
    renderWithSession(<Card onChanged={vi.fn()} />, 'CITIZEN')
    expect(screen.getByRole('heading', { name: '¿Se ha arreglado?' })).toBeInTheDocument()
    await userEvent.setup().click(screen.getByRole('button', { name: 'No, reabrir' }))

    fireEvent.change(screen.getByLabelText('Motivo'), { target: { value: 'Sigue desbordado' } })

    expect(screen.getByText('16 / 2000')).toBeInTheDocument()
    // spec lifecycle/027, criterio 30
    expect(screen.getByLabelText('Motivo')).toHaveAccessibleDescription(expect.stringContaining('Lo verá el personal'))
    expect(screen.getByLabelText('Motivo')).toHaveAttribute('maxLength', '2000')
  })

  it('al reabrir bien manda el motivo con el token, llama a onChanged y lo confirma en una región aria-live', async () => {
    const calls = reopenResponds(200)
    const onChanged = vi.fn()
    renderWithSession(<Card onChanged={onChanged} />, 'CITIZEN')

    await openWithReason('  Sigue desbordado desde esta mañana  ')

    expect(await screen.findByRole('status')).toHaveTextContent('Incidencia reabierta.')
    expect(onChanged).toHaveBeenCalledTimes(1)
    expect(calls).toEqual([{ body: { reason: 'Sigue desbordado desde esta mañana' }, authorization: 'Bearer token-1' }])
    expect(screen.queryByRole('button', { name: 'No, reabrir' })).not.toBeInTheDocument()
  })

  it('Cancelar cierra el campo sin enviar', async () => {
    const calls = reopenResponds(200)
    renderWithSession(<Card onChanged={vi.fn()} />, 'CITIZEN')
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'No, reabrir' }))
    await user.click(screen.getByRole('button', { name: 'Cancelar' }))

    expect(screen.queryByLabelText('Motivo')).not.toBeInTheDocument()
    expect(calls).toHaveLength(0)
  })

  it.each([
    [404, 'INCIDENT_NOT_FOUND', 'No encontramos la incidencia.'],
    [409, 'INVALID_STATUS_TRANSITION', 'Otra persona ha cambiado la incidencia mientras tanto.'],
    [409, 'INCIDENT_LOCKED', 'Otra persona ha cambiado la incidencia mientras tanto.'],
    [500, 'ALGO_QUE_NO_CONOCEMOS', 'No se ha podido completar.'],
  ])('un %i %s muestra su texto por el code, sin llamar a onChanged', async (status, code, text) => {
    reopenResponds(status, { code, detail: 'texto del servidor que no se enseña' })
    const onChanged = vi.fn()
    renderWithSession(<Card onChanged={onChanged} />, 'CITIZEN')

    await openWithReason('Sigue igual')

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(screen.queryByText('texto del servidor que no se enseña')).not.toBeInTheDocument()
    expect(onChanged).not.toHaveBeenCalled()
  })

  it('un 422 pone el error del motivo debajo del campo', async () => {
    reopenResponds(422, { code: 'VALIDATION_ERROR', errors: [{ field: 'reason', message: 'El motivo no puede pasar de 2000 caracteres' }] })
    renderWithSession(<Card onChanged={vi.fn()} />, 'CITIZEN')

    await openWithReason('Sigue igual')

    expect(await screen.findByText('El motivo no puede pasar de 2000 caracteres')).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent('Revisa los campos marcados.')
  })
})

type Confirm = { body: string; authorization: string | null }

// :confirm de la incidencia 42, con la respuesta que pida cada test
function confirmResponds(status: number, problem?: Record<string, unknown>): Confirm[] {
  const calls: Confirm[] = []
  server.use(http.post('*/api/v1/incidents/42:confirm', async ({ request }) => {
    calls.push({ body: await request.text(), authorization: request.headers.get('Authorization') })
    return problem
      ? HttpResponse.json({ status, requestId: 'req-test', ...problem }, { status })
      : HttpResponse.json({ id: 42, status: 'CLOSED' })
  }))
  return calls
}

describe('ReopenAction: el ciudadano confirma la resolución (spec lifecycle/016)', () => {
  it('"Sí, está arreglada" avisa de que ya no podrá reabrirla y, al confirmar, llama a :confirm sin cuerpo, avisa y recarga (criterio 13)', async () => {
    const calls = confirmResponds(200)
    const onChanged = vi.fn()
    renderWithSession(<Card onChanged={onChanged} />, 'CITIZEN')
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'Sí, está arreglada' }))
    expect(screen.getByText('Se cerrará y ya no podrás reabrirla')).toBeInTheDocument()
    expect(calls).toHaveLength(0)
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByRole('status')).toHaveTextContent('Gracias, la incidencia queda cerrada.')
    expect(onChanged).toHaveBeenCalledTimes(1)
    expect(calls).toEqual([{ body: '', authorization: 'Bearer token-1' }])
    expect(screen.queryByRole('button', { name: 'Sí, está arreglada' })).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: 'No, reabrir' })).not.toBeInTheDocument()
  })

  it('Cancelar al confirmar no llama a la API y vuelve a los dos botones (criterio 13)', async () => {
    const calls = confirmResponds(200)
    renderWithSession(<Card onChanged={vi.fn()} />, 'CITIZEN')
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'Sí, está arreglada' }))
    await user.click(screen.getByRole('button', { name: 'Cancelar' }))

    expect(calls).toHaveLength(0)
    expect(screen.getByRole('button', { name: 'Sí, está arreglada' })).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'No, reabrir' })).toBeInTheDocument()
  })

  it('un 409 muestra el texto de INVALID_STATUS_TRANSITION y no el de éxito (criterio 14)', async () => {
    confirmResponds(409, { code: 'INVALID_STATUS_TRANSITION', detail: 'texto del servidor que no se enseña' })
    const onChanged = vi.fn()
    renderWithSession(<Card onChanged={onChanged} />, 'CITIZEN')
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'Sí, está arreglada' }))
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Otra persona ha cambiado la incidencia mientras tanto.')
    expect(screen.queryByText('Gracias, la incidencia queda cerrada.')).not.toBeInTheDocument()
    expect(onChanged).not.toHaveBeenCalled()
  })
})

describe('ReopenAction: solo lo que responde available-actions (spec lifecycle/023, criterio 20)', () => {
  it.each([
    ['REOPEN', 'No, reabrir', 'Sí, está arreglada'],
    ['CONFIRM', 'Sí, está arreglada', 'No, reabrir'],
  ] as const)('con solo %s ofrece "%s" y no "%s"', (action, shown, hidden) => {
    renderWithSession(<Card onChanged={vi.fn()} offered={[action]} />, 'CITIZEN')

    expect(screen.getByRole('button', { name: shown })).toBeEnabled()
    expect(screen.queryByRole('button', { name: hidden })).not.toBeInTheDocument()
  })

  it('mientras se recargan las acciones los botones están desactivados', () => {
    renderWithSession(<Card onChanged={vi.fn()} disabled />, 'CITIZEN')

    expect(screen.getByRole('button', { name: 'Sí, está arreglada' })).toBeDisabled()
    expect(screen.getByRole('button', { name: 'No, reabrir' })).toBeDisabled()
  })
})

describe('ReopenAction: otra persona ha cambiado la incidencia (spec lifecycle/023, criterio 26)', () => {
  // La recarga del detalle trae las acciones que diga el test
  function Refreshed({ after }: { after: LifecycleAction[] }) {
    const [actions, setActions] = useState<LifecycleAction[]>(['REOPEN', 'CONFIRM'])
    return <ReopenAction incidentId={42} actions={actions} disabled={false} onChanged={vi.fn()} onRefresh={() => setActions(after)} />
  }

  async function failAndRefresh(after: LifecycleAction[]) {
    reopenResponds(409, { code: 'INVALID_STATUS_TRANSITION' })
    renderWithSession(<Refreshed after={after} />, 'CITIZEN')
    const user = await openWithReason('Sigue igual')
    await user.click(within(await screen.findByRole('alert')).getByRole('button', { name: 'Actualizar incidencia' }))
  }

  it('regression: actualiza y, si aún se puede reabrir, conserva el formulario y el motivo', async () => {
    await failAndRefresh(['REOPEN'])

    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
    expect(screen.getByLabelText('Motivo')).toHaveValue('Sigue igual')
  })

  it('regression: si tras actualizar ya no se puede reabrir, cierra el formulario', async () => {
    await failAndRefresh(['CONFIRM'])

    expect(screen.queryByLabelText('Motivo')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Sí, está arreglada' })).toBeInTheDocument()
  })

  it('regression: al confirmar actualiza y, si ya no se puede confirmar, lo cierra', async () => {
    confirmResponds(409, { code: 'INCIDENT_LOCKED' })
    renderWithSession(<Refreshed after={['REOPEN']} />, 'CITIZEN')
    const user = userEvent.setup()
    await user.click(screen.getByRole('button', { name: 'Sí, está arreglada' }))
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await user.click(within(await screen.findByRole('alert')).getByRole('button', { name: 'Actualizar incidencia' }))

    expect(screen.queryByText('Se cerrará y ya no podrás reabrirla')).not.toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'No, reabrir' })).toBeInTheDocument()
  })
})
