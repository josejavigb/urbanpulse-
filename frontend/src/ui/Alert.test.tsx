import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { Alert } from './Alert'

describe('Alert', () => {
  it('anuncia un error en una región aria-live', () => {
    render(<Alert message={{ title: 'No hemos podido entrar.', detail: 'Revisa el correo y la contraseña.' }} />)
    expect(screen.getByRole('alert')).toHaveTextContent('No hemos podido entrar. Revisa el correo y la contraseña.')
  })

  it('anuncia un resultado como estado', () => {
    render(<Alert tone="info" message={{ title: 'Tu sesión ha caducado.', detail: 'Vuelve a entrar.' }} />)
    expect(screen.getByRole('status')).toHaveTextContent('Tu sesión ha caducado. Vuelve a entrar.')
  })
})
