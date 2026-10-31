import { fireEvent, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import { renderWithSession } from '../../test/renderWithSession'
import { server, startApiServer } from '../../test/server'
import { ReopenAction } from './ReopenAction'

startApiServer()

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
  await user.click(screen.getByRole('button', { name: 'Reabrir incidencia' }))
  if (reason) await user.type(screen.getByLabelText('Motivo'), reason)
  await user.click(screen.getByRole('button', { name: 'Reabrir incidencia' }))
  return user
}

describe('ReopenAction (spec frontend/002, criterio 7)', () => {
  it('con el motivo vacío no envía y pide el motivo', async () => {
    const calls = reopenResponds(200)
    renderWithSession(<ReopenAction incidentId={42} onChanged={vi.fn()} />, 'CITIZEN')

    await openWithReason('')

    expect(await screen.findByText('Escribe el motivo.')).toBeInTheDocument()
    expect(screen.getByLabelText('Motivo')).toHaveAttribute('aria-invalid', 'true')
    expect(calls).toHaveLength(0)
  })

  it('el motivo lleva contador y se limita a 2000 caracteres', async () => {
    renderWithSession(<ReopenAction incidentId={42} onChanged={vi.fn()} />, 'CITIZEN')
    await userEvent.setup().click(screen.getByRole('button', { name: 'Reabrir incidencia' }))

    fireEvent.change(screen.getByLabelText('Motivo'), { target: { value: 'Sigue desbordado' } })

    expect(screen.getByText('16 / 2000')).toBeInTheDocument()
    expect(screen.getByLabelText('Motivo')).toHaveAttribute('maxLength', '2000')
  })

  it('al reabrir bien manda el motivo con el token, llama a onChanged y lo confirma en una región aria-live', async () => {
    const calls = reopenResponds(200)
    const onChanged = vi.fn()
    renderWithSession(<ReopenAction incidentId={42} onChanged={onChanged} />, 'CITIZEN')

    await openWithReason('  Sigue desbordado desde esta mañana  ')

    expect(await screen.findByRole('status')).toHaveTextContent('Incidencia reabierta.')
    expect(onChanged).toHaveBeenCalledTimes(1)
    expect(calls).toEqual([{ body: { reason: 'Sigue desbordado desde esta mañana' }, authorization: 'Bearer token-1' }])
    expect(screen.queryByRole('button', { name: 'Reabrir incidencia' })).not.toBeInTheDocument()
  })

  it('Cancelar cierra el campo sin enviar', async () => {
    const calls = reopenResponds(200)
    renderWithSession(<ReopenAction incidentId={42} onChanged={vi.fn()} />, 'CITIZEN')
    const user = userEvent.setup()

    await user.click(screen.getByRole('button', { name: 'Reabrir incidencia' }))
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
    renderWithSession(<ReopenAction incidentId={42} onChanged={onChanged} />, 'CITIZEN')

    await openWithReason('Sigue igual')

    expect(await screen.findByRole('alert')).toHaveTextContent(text)
    expect(screen.queryByText('texto del servidor que no se enseña')).not.toBeInTheDocument()
    expect(onChanged).not.toHaveBeenCalled()
  })

  it('un 422 pone el error del motivo debajo del campo', async () => {
    reopenResponds(422, { code: 'VALIDATION_ERROR', errors: [{ field: 'reason', message: 'El motivo no puede pasar de 2000 caracteres' }] })
    renderWithSession(<ReopenAction incidentId={42} onChanged={vi.fn()} />, 'CITIZEN')

    await openWithReason('Sigue igual')

    expect(await screen.findByText('El motivo no puede pasar de 2000 caracteres')).toBeInTheDocument()
    expect(screen.getByRole('alert')).toHaveTextContent('Revisa los campos marcados.')
  })
})
