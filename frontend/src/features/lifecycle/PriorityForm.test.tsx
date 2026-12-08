import { screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { http, HttpResponse } from 'msw'
import { describe, expect, it, vi } from 'vitest'
import type { IncidentPriority } from '../../lib/labels'
import { renderWithSession } from '../../test/renderWithSession'
import { server, startApiServer } from '../../test/server'
import { PriorityForm } from './PriorityForm'

startApiServer()

type Call = { path: string; body: unknown }

// La sugerencia de la incidencia 42: una prioridad, ninguna (null) o un fallo del servidor
function suggestionResponds(suggested: IncidentPriority | null | 'error') {
  server.use(http.get('*/api/v1/incidents/42/priority-suggestion', () => suggested === 'error'
    ? HttpResponse.json({ status: 500, code: 'INTERNAL_ERROR', requestId: 'req-test' }, { status: 500 })
    : HttpResponse.json({ incidentId: 42, categoryId: suggested ? 3 : null, suggestedPriority: suggested })))
}

// :set-priority de la incidencia 42: bien, o con el ProblemDetail que se pida
function setPriorityResponds(failing?: { status: number; code: string }): Call[] {
  const calls: Call[] = []
  server.use(http.post('*/api/v1/incidents/:action', async ({ request }) => {
    calls.push({ path: new URL(request.url).pathname, body: await request.json() })
    if (failing) return HttpResponse.json({ ...failing, requestId: 'req-test' }, { status: failing.status })
    return HttpResponse.json({ id: 42, status: 'VALIDATED', priority: 'HIGH' })
  }))
  return calls
}

function renderForm() {
  const onDone = vi.fn()
  renderWithSession(<PriorityForm title="Cambiar prioridad" incidentId={42} priority="MEDIUM" onCancel={vi.fn()} onDone={onDone} />, 'OPERATOR')
  return onDone
}

describe('PriorityForm: usar la prioridad sugerida (spec lifecycle/012)', () => {
  it('muestra la sugerida y, al usarla, la elige y la envía como aceptada (criterio 19)', async () => {
    suggestionResponds('HIGH')
    const calls = setPriorityResponds()
    const onDone = renderForm()
    const user = userEvent.setup()

    expect(await screen.findByText('Sugerida: Alta')).toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Usar la sugerida' }))
    expect(screen.getByLabelText('Prioridad')).toHaveValue('HIGH')

    await user.type(screen.getByLabelText('Motivo'), 'Lo que se suele hacer')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onDone).toHaveBeenCalledTimes(1))
    expect(calls).toEqual([{ path: '/api/v1/incidents/42:set-priority', body: { priority: 'HIGH', reason: 'Lo que se suele hacer', acceptedSuggestion: true } }])
  })

  it('si después cambia el selector, la envía como manual (criterio 20)', async () => {
    suggestionResponds('HIGH')
    const calls = setPriorityResponds()
    const onDone = renderForm()
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Usar la sugerida' }))
    await user.selectOptions(screen.getByLabelText('Prioridad'), 'Urgente')
    await user.type(screen.getByLabelText('Motivo'), 'Hay peligro')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onDone).toHaveBeenCalledTimes(1))
    expect(calls).toEqual([{ path: '/api/v1/incidents/42:set-priority', body: { priority: 'URGENT', reason: 'Hay peligro', acceptedSuggestion: false } }])
  })

  it.each([
    ['sin sugerencia', null],
    ['con un fallo al pedirla', 'error'],
  ] as const)('%s no aparece el botón y se cambia como ahora (criterio 21)', async (_case, suggested) => {
    suggestionResponds(suggested)
    // Va antes que el de suggestionResponds (server.use antepone) y le pasa la petición
    let asked = false
    server.use(http.get('*/api/v1/incidents/42/priority-suggestion', () => { asked = true }))
    const calls = setPriorityResponds()
    const onDone = renderForm()
    const user = userEvent.setup()

    await waitFor(() => expect(asked).toBe(true))
    expect(screen.queryByRole('button', { name: 'Usar la sugerida' })).not.toBeInTheDocument()
    expect(screen.queryByText(/^Sugerida:/)).not.toBeInTheDocument()

    await user.selectOptions(screen.getByLabelText('Prioridad'), 'Baja')
    await user.type(screen.getByLabelText('Motivo'), 'Puede esperar')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    await waitFor(() => expect(onDone).toHaveBeenCalledTimes(1))
    expect(calls).toEqual([{ path: '/api/v1/incidents/42:set-priority', body: { priority: 'LOW', reason: 'Puede esperar' } }])
    // Para entonces la respuesta de la sugerencia ya ha llegado, y el botón sigue sin estar
    expect(screen.queryByRole('button', { name: 'Usar la sugerida' })).not.toBeInTheDocument()
  })

  it.each(['PRIORITY_SUGGESTION_MISMATCH', 'PRIORITY_SUGGESTION_UNAVAILABLE'])('un 422 %s lo explica y deja el formulario abierto (criterio 22)', async code => {
    suggestionResponds('HIGH')
    setPriorityResponds({ status: 422, code })
    const onDone = renderForm()
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Usar la sugerida' }))
    await user.type(screen.getByLabelText('Motivo'), 'Lo que se suele hacer')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByRole('alert')).toHaveTextContent('La sugerencia ha cambiado. Vuelve a abrir el formulario para ver la actual.')
    expect(onDone).not.toHaveBeenCalled()
    expect(screen.getByRole('button', { name: 'Confirmar' })).toBeInTheDocument()
  })

  it.each(['PRIORITY_SUGGESTION_MISMATCH', 'PRIORITY_SUGGESTION_UNAVAILABLE'])('después de un 422 %s ya no ofrece la sugerencia antigua ni la envía como aceptada (criterio 22)', async code => {
    suggestionResponds('HIGH')
    const calls = setPriorityResponds({ status: 422, code })
    renderForm()
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Usar la sugerida' }))
    await user.type(screen.getByLabelText('Motivo'), 'Lo que se suele hacer')
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))
    await screen.findByRole('alert')

    expect(screen.queryByRole('button', { name: 'Usar la sugerida' })).not.toBeInTheDocument()
    expect(screen.queryByText('Sugerida: Alta')).not.toBeInTheDocument()
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))
    await waitFor(() => expect(calls).toHaveLength(2))
    expect(calls[1].body).not.toHaveProperty('acceptedSuggestion')
  })

  it('sin motivo no envía nada aunque use la sugerida, y pide el motivo (criterio 23)', async () => {
    suggestionResponds('HIGH')
    const calls = setPriorityResponds()
    renderForm()
    const user = userEvent.setup()

    await user.click(await screen.findByRole('button', { name: 'Usar la sugerida' }))
    await user.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(screen.getByText('Escribe el motivo.')).toBeInTheDocument()
    expect(calls).toHaveLength(0)
  })
})
