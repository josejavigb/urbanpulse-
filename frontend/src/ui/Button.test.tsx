import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { Button } from './Button'

describe('Button', () => {
  it('mientras envía, dice "Enviando…" y no se puede pulsar', () => {
    render(<Button loading>Entrar</Button>)
    const button = screen.getByRole('button', { name: 'Enviando…' })
    expect(button).toBeDisabled()
  })

  it('por defecto no envía formularios', () => {
    render(<Button>Cancelar</Button>)
    expect(screen.getByRole('button', { name: 'Cancelar' })).toHaveAttribute('type', 'button')
  })
})
