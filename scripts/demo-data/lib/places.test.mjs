import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { createRandom } from './random.mjs'
import { DISTRICTS, insideMalaga, locationSource, randomPlace } from './places.mjs'

describe('posiciones en Málaga (criterio 4)', () => {
  it('todas caen dentro del término municipal y en todos los distritos', () => {
    const random = createRandom(1)
    const places = Array.from({ length: 5000 }, () => randomPlace(random))
    for (const place of places) assert.ok(insideMalaga(place), JSON.stringify(place))
    assert.equal(new Set(places.map(place => place.district)).size, 11)
  })

  it('se reparten por todo el círculo del distrito, no se amontonan en el centro', () => {
    const random = createRandom(3)
    const distances = Array.from({ length: 5000 }, () => {
      const place = randomPlace(random)
      return distanceToCenter(place, DISTRICTS.find(district => district.name === place.district))
    }).sort((a, b) => a - b)
    // Repartidas por igual en un círculo de 700 m, la mitad queda a más de 495 m del centro
    const median = distances[distances.length / 2]
    assert.ok(median > 450 && median < 540, `mediana ${median}`)
    assert.ok(distances.at(-1) <= 701, `máxima ${distances.at(-1)}`)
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

// Distancia plana en metros al centro del distrito: vale para unos cientos de metros
function distanceToCenter(place, center) {
  const metersPerDegreeLongitude = 111_320 * Math.cos((center.latitude * Math.PI) / 180)
  return Math.hypot((place.latitude - center.latitude) * 111_320, (place.longitude - center.longitude) * metersPerDegreeLongitude)
}
