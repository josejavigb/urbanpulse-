import { describe, expect, it } from 'vitest'
import { ApiError } from '../api/client'
import { messageFor, messageForError } from './errors'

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

describe('messageForError', () => {
  it('un ApiError con un code conocido da su texto', () => {
    expect(messageForError(new ApiError(409, 'INVALID_STATUS_TRANSITION'))).toEqual(messageFor('INVALID_STATUS_TRANSITION'))
  })

  it('usa el texto propio de la pantalla si lo hay', () => {
    const own = { ASSIGNMENT_CONFLICT: { title: 'No se ha podido asignar.' } }
    expect(messageForError(new ApiError(409, 'ASSIGNMENT_CONFLICT'), own)).toEqual({ title: 'No se ha podido asignar.' })
  })

  it('un ApiError con un code desconocido da el texto genérico', () => {
    expect(messageForError(new ApiError(418, 'ALGO_NUEVO'))).toEqual(messageFor('REQUEST_FAILED'))
  })

  it('un error que no es ApiError da el texto genérico, aunque la pantalla tenga los suyos', () => {
    expect(messageForError(new Error('fallo inesperado'), { ALGO: { title: 'Otro' } })).toEqual(messageFor('REQUEST_FAILED'))
    expect(messageForError('no es un error')).toEqual(messageFor('REQUEST_FAILED'))
  })
})
