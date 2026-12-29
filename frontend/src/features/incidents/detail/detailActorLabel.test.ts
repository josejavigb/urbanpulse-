import { describe, expect, it } from 'vitest'
import { detailActorLabel } from './detailActorLabel'

const ME = 2, ANA = 7001, LUIS = 7002, STAFF = 3
const all = { ids: [ANA, LUIS] }

describe('detailActorLabel (spec frontend/004)', () => {
  it.each([
    ['tú', ME, all, 'Tú'],
    ['tú, aunque también la hayas reportado', ME, { ids: [ME] }, 'Tú'],
    ['un reportante', ANA, all, 'Persona que reportó'],
    ['otro reportante', LUIS, all, 'Persona que reportó'],
    ['el personal', STAFF, all, 'Personal'],
    ['el sistema', null, all, 'Sistema'],
  ])('%s', (_, actorId, reporters, label) => {
    expect(detailActorLabel(actorId, ME, reporters)).toBe(label)
  })
})
