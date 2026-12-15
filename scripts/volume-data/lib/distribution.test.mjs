import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { describe, it } from 'node:test'
import { DISTRIBUTION, SHARE_LISTS } from './distribution.mjs'

describe('reparto (decisión 4)', () => {
  it('el bloque entre las marcas es JSON estricto e igual al reparto, como lo lee VolumeDataIntegrationTest', () => {
    const source = readFileSync(new URL('./distribution.mjs', import.meta.url), 'utf8')
    const block = source.slice(source.indexOf('/* distribution:begin */'), source.indexOf('/* distribution:end */'))
    assert.deepEqual(JSON.parse(block.slice(block.indexOf('{'))), DISTRIBUTION)
  })

  it('cada número del bloque está escrito como JSON.stringify: jsonb conserva 0.10 frente a 0.1, y cambiaría la huella', () => {
    const source = readFileSync(new URL('./distribution.mjs', import.meta.url), 'utf8')
    const block = source.slice(source.indexOf('/* distribution:begin */'), source.indexOf('/* distribution:end */'))
    for (const number of block.match(/-?\d+(\.\d+)?([eE][+-]?\d+)?/g)) assert.equal(number, String(Number(number)))
  })

  for (const list of SHARE_LISTS) {
    it(`${list}: valores distintos y proporciones que suman 1`, () => {
      const entries = DISTRIBUTION[list]
      assert.equal(new Set(entries.map(([key]) => key)).size, entries.length)
      const total = entries.reduce((sum, [, share]) => sum + share, 0)
      assert.ok(Math.abs(total - 1) < 1e-9, `${list} suma ${total}`)
    })
  }

  it('la categoría más frecuente es el 30 % y la menos, el 3 %', () => {
    const shares = DISTRIBUTION.categories.map(([, share]) => share)
    assert.equal(Math.max(...shares), 0.30)
    assert.equal(Math.min(...shares), 0.03)
  })

  it('11 distritos con su centro en Málaga', () => {
    assert.equal(DISTRIBUTION.districts.length, 11)
    for (const [, , lat, lon] of DISTRIBUTION.districts) {
      assert.ok(lat > 36.6 && lat < 36.8 && lon > -4.6 && lon < -4.3, `${lat}, ${lon}`)
    }
  })

  it('no se puede cambiar en tiempo de ejecución', () => {
    assert.throws(() => { DISTRIBUTION.finalStatus[0][1] = 1 }, TypeError)
  })
})
