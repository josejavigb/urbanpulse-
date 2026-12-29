import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import { ApiError } from '../../api/client'
import { ReasonForm } from './ReasonForm'

function renderForm(props: Partial<Parameters<typeof ReasonForm>[0]> = {}) {
  const onRefresh = vi.fn()
  render(<ReasonForm hint="Ayuda" onSubmit={() => Promise.resolve()} onCancel={() => {}} onDone={() => {}} onRefresh={onRefresh} {...props} />)
  return onRefresh
}

describe('ReasonForm (spec frontend/023)', () => {
  it('criterio 8: admite 2000 caracteres por defecto, o los que se le digan', async () => {
    renderForm()
    expect(screen.getByText('0 / 2000')).toBeInTheDocument()
    renderForm({ reasonLabel: 'Motivo corto', maxLength: 500 })
    await userEvent.click(screen.getByLabelText('Motivo corto'))
    await userEvent.paste('a'.repeat(501))
    expect(screen.getByLabelText('Motivo corto')).toHaveValue('a'.repeat(500))
    expect(screen.getByText('500 / 500')).toBeInTheDocument()
  })

  it.each([
    ['INCIDENT_NOT_SPLITTABLE', 409, true], ['REPORT_NOT_FOUND', 404, true], ['IDEMPOTENCY_KEY_REUSED', 409, true],
    ['IDEMPOTENCY_KEY_IN_PROGRESS', 409, false],
  ] as const)('criterio 10: con %s, el motivo sigue escrito y se ofrece actualizar solo si sirve', async (code, status, refreshes) => {
    const onRefresh = renderForm({ onSubmit: () => Promise.reject(new ApiError(status, code)) })
    await userEvent.type(screen.getByLabelText('Motivo'), 'Es otra farola')
    await userEvent.click(screen.getByRole('button', { name: 'Confirmar' }))

    expect(await screen.findByRole('alert')).toBeInTheDocument()
    const refresh = screen.queryByRole('button', { name: 'Actualizar incidencia' })
    if (refreshes) await userEvent.click(refresh!)
    else expect(refresh).not.toBeInTheDocument()
    expect(onRefresh).toHaveBeenCalledTimes(refreshes ? 1 : 0)
    expect(screen.getByLabelText('Motivo')).toHaveValue('Es otra farola')
  })
})
