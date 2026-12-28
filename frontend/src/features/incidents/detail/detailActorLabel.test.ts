import { describe, expect, it } from 'vitest'
import { detailActorLabel } from './detailActorLabel'

const ME = 2, ANA = 7001, LUIS = 7002, STAFF = 3
const all = { ids: [ANA, LUIS], complete: true }
const partial = { ids: [ANA], complete: false }

describe('detailActorLabel (spec frontend/023, criterio 6)', () => {
  it.each([
    ['tú', ME, all, 'Tú'],
    ['tú, aunque también la hayas reportado', ME, { ids: [ME], complete: true }, 'Tú'],
    ['quien la reportó', ANA, all, 'Persona que reportó'],
    ['otra persona que la reportó', LUIS, all, 'Persona que reportó'],
    ['el personal', STAFF, all, 'Personal'],
    ['el sistema', null, all, 'Sistema'],
    ['un reportante conocido con la lista a medias', ANA, partial, 'Persona que reportó'],
    ['un desconocido con la lista a medias', LUIS, partial, 'Personal o persona que reportó'],
    ['tú, con la lista a medias', ME, partial, 'Tú'],
    ['el sistema, con la lista a medias', null, partial, 'Sistema'],
  ])('%s', (_, actorId, reporters, label) => {
    expect(detailActorLabel(actorId, ME, reporters)).toBe(label)
  })
})
