import { describe, expect, it } from 'vitest'
import { messageFor } from './errors'

describe('messageFor', () => {
  it('elige el texto por el code', () => {
    expect(messageFor('INVALID_CREDENTIALS')).toEqual({ title: 'No hemos podido entrar.', detail: 'Revisa el correo y la contraseña.' })
  })

  it('un code desconocido da el texto genérico', () => {
    expect(messageFor('ALGO_NUEVO')).toEqual(messageFor('REQUEST_FAILED'))
  })

  it('cada pantalla puede dar el texto de sus propios codes', () => {
    expect(messageFor('PRIORITY_UNCHANGED', { PRIORITY_UNCHANGED: { title: 'Ya tiene esa prioridad.' } }))
      .toEqual({ title: 'Ya tiene esa prioridad.' })
  })
})
