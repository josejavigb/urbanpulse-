import { describe, expect, it } from 'vitest'
import { actorLabel } from './actor'

describe('actorLabel', () => {
  it('un actor nulo es el sistema (cierre automático por plazo)', () => {
    expect(actorLabel(null, 7)).toBe('Sistema')
    expect(actorLabel(undefined, 7)).toBe('Sistema')
  })

  it('el usuario actual es "Tú" y cualquier otro, "Personal"', () => {
    expect(actorLabel(7, 7)).toBe('Tú')
    expect(actorLabel(3, 7)).toBe('Personal')
  })
})
