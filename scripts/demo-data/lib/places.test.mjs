import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { createRandom } from './random.mjs'
import { insideMalaga, locationSource, randomPlace } from './places.mjs'

describe('posiciones en Málaga (criterio 4)', () => {
  it('todas caen dentro del término municipal y en todos los distritos', () => {
    const random = createRandom(1)
    const places = Array.from({ length: 5000 }, () => randomPlace(random))
    for (const place of places) assert.ok(insideMalaga(place), JSON.stringify(place))
    assert.equal(new Set(places.map(place => place.district)).size, 11)
  })

  it('accuracyMeters solo va con GPS', () => {
    const random = createRandom(2)
    for (let i = 0; i < 1000; i++) {
      const source = locationSource(random)
      assert.ok(['GPS', 'MAP'].includes(source.locationSource))
      assert.equal('accuracyMeters' in source, source.locationSource === 'GPS')
    }
  })
})
