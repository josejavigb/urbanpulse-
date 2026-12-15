import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { batchesRead } from './map-scope-cost.mjs'

// Lotes de 3 ids: 1-3, 4-6, 7-9 y 10
const BATCHES = [{ ids: [1, 2, 3] }, { ids: [4, 5, 6] }, { ids: [7, 8, 9] }, { ids: [10] }]

describe('lotes que lee el mapa del técnico (spec incidents/011, criterio 5)', () => {
  it('sin visibles, o con limit o menos, los recorre todos', () => {
    assert.equal(batchesRead(BATCHES, new Set(), 2), 4)
    assert.equal(batchesRead(BATCHES, new Set([2, 9]), 2), 4)
  })

  it('para en el lote de la visible limit + 1', () => {
    assert.equal(batchesRead(BATCHES, new Set([1, 2, 3]), 2), 1)
    assert.equal(batchesRead(BATCHES, new Set([2, 5, 7]), 2), 3)
    assert.equal(batchesRead(BATCHES, new Set([2, 5, 10]), 2), 4)
  })
})
