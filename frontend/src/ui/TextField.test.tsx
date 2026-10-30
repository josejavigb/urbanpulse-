import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { useState } from 'react'
import { describe, expect, it } from 'vitest'
import { TextField } from './TextField'

function Reason({ error }: { error?: string }) {
  const [value, setValue] = useState('')
  return <TextField label="Motivo" value={value} onChange={setValue} maxLength={2000} showCounter multiline error={error} />
}

describe('TextField', () => {
  it('cuenta los caracteres sobre el máximo', async () => {
    render(<Reason />)
    await userEvent.type(screen.getByLabelText('Motivo'), 'Falta una foto')
    expect(screen.getByText('14 / 2000')).toBeInTheDocument()
  })

  it('enlaza el error con el campo', () => {
    render(<Reason error="Escribe un motivo." />)
    const field = screen.getByLabelText('Motivo')
    expect(field).toHaveAttribute('aria-invalid', 'true')
    expect(field).toHaveAccessibleDescription(expect.stringContaining('Escribe un motivo.'))
  })
})
