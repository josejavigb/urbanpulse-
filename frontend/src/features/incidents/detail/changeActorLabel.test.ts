import { describe, expect, it } from 'vitest'
import { changeActorLabel } from './changeActorLabel'
import type { ChangeActor } from './detailApi'

describe('changeActorLabel', () => {
  it.each<[ChangeActor, string]>([
    [{ type: 'SELF' }, 'Tú'],
    [{ type: 'REPORTER' }, 'Persona que reportó'],
    [{ type: 'SYSTEM' }, 'El sistema'],
    [{ type: 'STAFF', name: 'Ana López', role: 'OPERATOR' }, 'Ana López · Operador'],
    [{ type: 'STAFF', name: 'Ana López', role: null }, 'Ana López'],
    [{ type: 'STAFF', name: 'Ana López' }, 'Ana López'],
    [{ type: 'STAFF', name: null, role: null }, 'El personal'],
    [{ type: 'STAFF', role: 'OPERATOR' }, 'El personal'],
    [{ type: 'STAFF' }, 'El personal'],
  ])('%j → %s', (actor, expected) => {
    expect(changeActorLabel(actor)).toBe(expected)
  })
})
