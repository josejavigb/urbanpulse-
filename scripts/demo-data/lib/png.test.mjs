import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { inflateSync } from 'node:zlib'
import { photoPng } from './png.mjs'

describe('foto PNG de la demo', () => {
  it('es un PNG válido: firma, IHDR de 64 × 48, IDAT que se descomprime e IEND', () => {
    const png = photoPng([70, 110, 160])
    assert.deepEqual([...png.subarray(0, 8)], [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a])
    assert.equal(png.toString('ascii', 12, 16), 'IHDR')
    assert.equal(png.readUInt32BE(16), 64)
    assert.equal(png.readUInt32BE(20), 48)
    const idatLength = png.readUInt32BE(33)
    assert.equal(png.toString('ascii', 37, 41), 'IDAT')
    assert.equal(inflateSync(png.subarray(41, 41 + idatLength)).length, 48 * (1 + 64 * 3))
    assert.equal(png.toString('ascii', png.length - 8, png.length - 4), 'IEND')
  })
})
